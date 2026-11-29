package com.tacz.legacy.client.particle

import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.event.FirstPersonRenderGunEvent
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import com.tacz.legacy.client.resource.pojo.display.gun.MuzzleFlash
import com.tacz.legacy.client.resource.pojo.display.gun.SmokeDirectionData
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.foundation.LegacyGunClock
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZGunPropertyResolver
import com.google.gson.JsonElement
import net.minecraft.client.Minecraft
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumParticleTypes
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.Vec3d
import net.minecraft.world.EnumSkyBlock
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import java.util.Random
import org.joml.Matrix4f
import org.joml.Vector3f

/** RENEW built-in flash is rendered at the muzzle bone; smoke is queued until a
 * current FP/TP bone anchor is available, then detached into world space.
 * Arbitrary Snowstorm/Molang definitions are not interpreted by this subset.
 */
@SideOnly(Side.CLIENT)
public object LegacyMuzzleParticles {
    private const val FLASH_LIGHT_TIME_MS = 50L
    private const val BUILTIN_SMOKE_PARTICLE_COUNT = 15f
    private const val MAX_SMOKE_PARTICLES = 64
    private const val MUZZLE_FORWARD_OFFSET = 0.9

    /** 与上游一致：renew 烟雾粒子的内置默认初速度（世界单位/tick 量级）。 */
    private const val BUILTIN_SMOKE_SPEED = 6.0

    /** 手部照亮状态（上游 lightDisplay/lightShootTime/flashLightLevel 三件套）。 */
    @Volatile
    private var lightDisplay: GunDisplay? = null
    @Volatile
    private var lightShootTime = -1L
    @Volatile
    private var flashLightLevel = 0

    private val random = Random()

    /** 枪口配件对一次开火的最终影响（上游 MuzzleAttachmentEffect 等价）。 */
    private data class MuzzleAttachmentEffect(
        val offsetBb: Float,
        val flashScale: Float,
        val smokeScale: Float,
        val smokeSpeedScale: Float,
        val smokeCountScale: Float,
        val smokeDirection: SmokeDirectionData.Config?,
        val silenced: Boolean,
        val hasFlashHider: Boolean,
    ) {
        companion object {
            val NONE = MuzzleAttachmentEffect(0f, 1f, 1f, 1f, 1f, null, silenced = false, hasFlashHider = false)
        }
    }

    /** 开火时由射击协调器调用：按枪械 stack 解析 display 后进入 renew 检查（非 renew 类型直接返回）。 */
    public fun onShoot(player: EntityLivingBase, stack: ItemStack) {
        val iGun = stack.item as? IGun ?: return
        val displayId = LegacyRuntimeTooltipSupport.resolveGunDisplayId(stack, iGun) ?: return
        val display = TACZClientAssetManager.getGunDisplay(displayId) ?: return
        onShootWithDisplay(player, stack, display, resolveAttachmentEffect(stack, iGun))
    }

    private fun onShootWithDisplay(
        player: EntityLivingBase,
        stack: ItemStack,
        display: GunDisplay,
        effect: MuzzleAttachmentEffect,
    ) {
        val muzzle = display.muzzleFlash ?: return
        if (!muzzle.isRenew) {
            return
        }
        // 未配置 flash_hider 的消音器：隐藏枪焰，保留枪烟（上游 L89-93）。
        val effectFlashScale = if (effect.silenced && !effect.hasFlashHider) 0f else effect.flashScale
        val flashScale = muzzle.scale * effectFlashScale
        val flashVisible = muzzle.firstPersonFlashId != null && flashScale > 0f
        // 手部照亮状态（供第一人称渲染 pass 查询）；火光被配件压掉时不照亮。
        lightDisplay = display
        lightShootTime = LegacyGunClock.clientNowMillis()
        flashLightLevel = if (flashVisible) {
            MathHelper.ceil(muzzle.flashLightLevel * effect.flashScale).coerceIn(0, 15)
        } else {
            0
        }

        val world = player.entityWorld
        if (!world.isRemote) {
            return
        }
        if (LegacyConfigManager.client.renderMuzzleSmoke) {
            val now = LegacyGunClock.clientNowMillis()
            // The local fire event may arrive twice in the same client tick.
            val token = Pair(LegacyGunClock.currentEpoch(), now)
            if (lastSmokeToken[player] != token) {
                lastSmokeToken[player] = token
                pendingSmoke[player] = PendingSmoke(stack, iGunId(stack), muzzle, effect, now, LegacyGunClock.currentEpoch())
            }
        }
    }

    private data class PendingSmoke(val stack: ItemStack, val gun: ResourceLocation?, val muzzle: MuzzleFlash,
        val effect: MuzzleAttachmentEffect, val time: Long, val epoch: Long)
    private val pendingSmoke = java.util.WeakHashMap<EntityLivingBase, PendingSmoke>()
    private val lastSmokeToken = java.util.WeakHashMap<EntityLivingBase, Pair<Long, Long>>()
    private fun iGunId(stack: ItemStack) = (stack.item as? IGun)?.getGunId(stack)

    /** Cheap gate: never query matrices without a currently consumable shot. */
    @JvmStatic public fun hasPendingSmoke(player: EntityLivingBase): Boolean = hasPendingSmoke(player, true)
    @JvmStatic public fun hasPendingFirstPersonSmoke(player: EntityLivingBase): Boolean = hasPendingSmoke(player, false)
    private fun hasPendingSmoke(player: EntityLivingBase, third: Boolean): Boolean {
        val shot = pendingSmoke[player] ?: return false
        val age = LegacyGunClock.clientNowMillis() - shot.time
        if (shot.epoch != LegacyGunClock.currentEpoch() || age !in 0..(if (third) 150 else 200) ||
            player.heldItemMainhand !== shot.stack || iGunId(player.heldItemMainhand) != shot.gun) {
            pendingSmoke.remove(player)
            return false
        }
        val id = if (third) shot.muzzle.thirdPersonSmokeId else shot.muzzle.firstPersonSmokeId
        return !Minecraft.getMinecraft().isGamePaused && LegacyConfigManager.client.renderMuzzleSmoke &&
            RenewMuzzleSemantics.smokeEnabled(shot.muzzle.scale, shot.effect.smokeScale) && id == RenewSmokeParticle.DEFINITION
    }

    /** RENEW uses a same-frame absolute world matrix, never the tracer depth-compressed cache. */
    public fun consumeFirstPersonSmoke(stack: ItemStack, worldMuzzle: org.joml.Matrix4f, worldParticleScale: Float) {
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        if (mc.gameSettings.thirdPersonView != 0) return
        consumeSmoke(player, stack, false, worldMuzzle, worldParticleScale)
    }

    @JvmStatic public fun consumeSmoke(player: EntityLivingBase, stack: ItemStack, third: Boolean,
        worldMuzzle: org.joml.Matrix4f, worldParticleScale: Float) {
        if (com.tacz.legacy.client.render.ShadowPassGuard.isShadowPass() || Minecraft.getMinecraft().isGamePaused) return
        val shot = pendingSmoke[player] ?: return
        val age = LegacyGunClock.clientNowMillis() - shot.time
        if (shot.epoch != LegacyGunClock.currentEpoch() || age !in 0..(if (third) 150 else 200) || iGunId(stack) != shot.gun ||
            stack !== shot.stack || player.heldItemMainhand !== shot.stack || iGunId(player.heldItemMainhand) != shot.gun) {
            pendingSmoke.remove(player); return
        }
        val id = if (third) shot.muzzle.thirdPersonSmokeId else shot.muzzle.firstPersonSmokeId
        pendingSmoke.remove(player)
        if (RenewSmokeParticle.DEFINITION != id || !LegacyConfigManager.client.renderMuzzleSmoke ||
            !RenewMuzzleSemantics.smokeEnabled(shot.muzzle.scale, shot.effect.smokeScale)) return
        if (!RenewMuzzleTransform.usable(worldMuzzle) || !worldParticleScale.isFinite() || worldParticleScale <= 0f) return
        val emitter = org.joml.Matrix4f(worldMuzzle).translate(0f, 0f, -shot.effect.offsetBb / 16f)
        spawnSmoke(player.entityWorld, shot.muzzle, shot.effect, emitter, worldParticleScale, if (third) 0f else RenewSmokeFov.currentScale())
    }
    /**
     * 枪口世界坐标：优先上一帧第一人称枪口节点缓存（同枪才用），否则 eye+look 近似；
     * 最后按配件 muzzle_flash_offset（1/16 块）沿枪口方向前移。
     */
    /**
     * CL06/A03：动画 particle_effects 关键帧触发时由渲染端调用——按枪口位置生成世界粒子。
     * 1.12 无 SBM snowstorm 粒子系统，按 A03 白名单桥接（不冒充通用定义兼容）：
     * - `tacz:muzzle_flash_smoke` → SMOKE_NORMAL×3（内置枪烟的 1.12 视觉等价）；
     * - `tacz:muzzle_flash` → 跳过（枪焰面由 RenewFlashRenderer 主链渲染，动画通道不重复生成）；
     * - 其他 effect id → 一次性 log warn 报告不支持，跳过不生成。
     * locator 非空时使用上一渲染帧缓存的骨骼位置；缓存缺失/过期/换枪时回退枪口。
     */
    @JvmStatic
    internal fun spawnAnimationEffect(player: EntityLivingBase, stack: ItemStack, effect: String, locator: String?) {
        val world = player.entityWorld
        if (!world.isRemote) {
            return
        }
        val effectId = normalizeAnimationEffectId(effect)
        if (effectId == RENEW_FLASH_EFFECT_ID) {
            // 枪焰由 RenewFlashRenderer 主链负责，动画通道不重复生成
            return
        }
        if (effectId != RenewSmokeParticle.DEFINITION.toString()) {
            warnUnsupportedAnimationEffect(effect)
            return
        }
        val gunId = (stack.item as? IGun)?.getGunId(stack)
        // CL06：locator 骨骼定位优先使用上一渲染帧缓存；缺失/过期时回退枪口。
        val locatorOffset = locator?.takeIf { it.isNotBlank() }?.let {
            FirstPersonRenderGunEvent.getCachedParticleLocatorOffset(gunId, it)
        }
        val pos = if (locatorOffset != null) {
            viewOffsetToWorld(player, locatorOffset)
        } else {
            resolveMuzzleWorldPosition(player, stack, 0f)
        }
        val look = player.getLook(1.0f)
        for (i in 0 until 3) {
            world.spawnParticle(
                net.minecraft.util.EnumParticleTypes.SMOKE_NORMAL,
                pos.x + (Math.random() - 0.5) * 0.08,
                pos.y + (Math.random() - 0.5) * 0.08,
                pos.z + (Math.random() - 0.5) * 0.08,
                look.x * 0.15, look.y * 0.15 + 0.01, look.z * 0.15,
            )
        }
    }

    /** 内置 RENEW 枪焰定义 id（RenewFlashAssets.DEFINITION）。 */
    private val RENEW_FLASH_EFFECT_ID = "tacz:muzzle_flash"

    /** 动画 effect 字符串规范 id：去空白、小写、缺 namespace 时补 tacz:。 */
    internal fun normalizeAnimationEffectId(effect: String): String {
        val trimmed = effect.trim().lowercase()
        if (trimmed.isEmpty()) {
            return trimmed
        }
        return if (trimmed.contains(':')) trimmed else "tacz:$trimmed"
    }

    /** 不支持的动画粒子定义：一次性 warn（按 id 去重，避免每帧刷屏），明确报告不冒充。 */
    private val reportedUnsupportedEffects = java.util.Collections.synchronizedSet(HashSet<String>())
    private val logger = org.apache.logging.log4j.LogManager.getLogger("TACZLegacy.MuzzleParticles")
    private fun warnUnsupportedAnimationEffect(effect: String) {
        if (reportedUnsupportedEffects.add(effect)) {
            logger.warn(
                "Animation particle effect '{}' has no 1.12 bridge (only built-in '{}' / '{}' are supported), skipped",
                effect, RenewSmokeParticle.DEFINITION, RENEW_FLASH_EFFECT_ID,
            )
        }
    }

    /** 视空间偏移（x 右 / y 上 / -z 前）→ 世界坐标。 */
    private fun viewOffsetToWorld(player: EntityLivingBase, offset: org.joml.Vector3f): Vec3d {
        val eye = player.getPositionEyes(1.0f)
        val look = player.getLook(1.0f)
        val rightRaw = Vec3d(-look.z, 0.0, look.x)
        val right = if (rightRaw.length() > 1.0e-6) rightRaw.normalize() else Vec3d(1.0, 0.0, 0.0)
        val up = right.crossProduct(look).normalize()
        return eye.add(right.scale(offset.x.toDouble()))
            .add(up.scale(offset.y.toDouble()))
            .add(look.scale(-offset.z.toDouble()))
    }

    private fun resolveMuzzleWorldPosition(player: EntityLivingBase, stack: ItemStack, offsetBb: Float): Vec3d {
        val eye = player.getPositionEyes(1.0f)
        val look = player.getLook(1.0f)
        val gunId = (stack.item as? IGun)?.getGunId(stack)
        val cached = if (gunId != null && FirstPersonRenderGunEvent.getCachedMuzzleGunId() == gunId) {
            FirstPersonRenderGunEvent.getCachedMuzzleRenderOffset()
        } else {
            null
        }
        val base = if (cached == null) {
            eye.add(look.scale(MUZZLE_FORWARD_OFFSET))
        } else {
            viewOffsetToWorld(player, cached)
        }
        val forward = offsetBb / 16.0
        return if (forward != 0.0) base.add(look.scale(forward)) else base
    }

    private fun spawnSmoke(
        world: net.minecraft.world.World,
        muzzle: MuzzleFlash,
        effect: MuzzleAttachmentEffect,
        emitter: Matrix4f,
        particleScale: Float,
        birthFovScale: Float,
    ) {
        val countBase = RenewMuzzleSemantics.smokeCount(muzzle.smokeParticleCount, effect.smokeCountScale)
        val count = MathHelper.ceil(countBase * (.25f + random.nextFloat() * .75f)).coerceIn(0, MAX_SMOKE_PARTICLES)
        val speed = RenewMuzzleSemantics.smokeSpeed(muzzle.initialSpeedScale, effect.smokeSpeedScale)
        val config = effect.smokeDirection ?: muzzle.smokeDirectionConfig
        val sizeValue = if (effect.smokeScale == 1f) muzzle.smokeScale else (if (muzzle.smokeScale > 0f) muzzle.smokeScale else 1f) * effect.smokeScale
        val scale = (if (sizeValue == 0f) 1f else sizeValue) * particleScale
        if (!speed.isFinite() || !scale.isFinite() || scale <= 0f) return
        val forward = Vec3d(0.0, 0.0, -1.0)
        repeat(count) {
            var dir = smokeDirection(config, forward)
            if (dir.lengthSquared() <= 1.0e-8) dir = smokeDirection(null, forward)
            // SBM normalizes locally, then preserves the full world linear transform.
            val velocity = Vector3f((-dir.x * speed).toFloat(), (-dir.y * speed).toFloat(), (dir.z * speed).toFloat())
            emitter.transformDirection(velocity)
            val radial = smokeDirection(null, forward).scale(.12 * Math.cbrt(random.nextDouble()))
            val pos = Vector3f(radial.x.toFloat(), radial.y.toFloat(), (.12 + radial.z).toFloat())
            emitter.transformPosition(pos)
            Minecraft.getMinecraft().effectRenderer.addEffect(RenewSmokeParticle(world,
                pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble(),
                velocity.x.toDouble(), velocity.y.toDouble(), velocity.z.toDouble(), scale, birthFovScale))
        }
    }
    /** 烟雾方向：方向配置映射到世界（[0,0,-1]=枪口正前），未配置时均匀四散。 */
    internal fun smokeDirection(config: SmokeDirectionData.Config?, look: Vec3d): Vec3d {
        if (config == null || config.directions.isEmpty()) {
            // 均匀四散：随机单位向量
            val theta = random.nextDouble() * Math.PI * 2
            val phi = Math.acos(2 * random.nextDouble() - 1)
            val sinPhi = Math.sin(phi)
            return Vec3d(
                sinPhi * Math.cos(theta),
                Math.cos(phi),
                sinPhi * Math.sin(theta),
            )
        }
        val dirs = config.directions
        val configured = dirs[random.nextInt(dirs.size)]
        val spread = config.spread
        val base = if (!config.angleMode && spread > 0f) floatArrayOf(
            (configured[0] + RenewMuzzleSemantics.vectorJitter(spread.toDouble(), random.nextDouble())).toFloat(),
            (configured[1] + RenewMuzzleSemantics.vectorJitter(spread.toDouble(), random.nextDouble())).toFloat(),
            (configured[2] + RenewMuzzleSemantics.vectorJitter(spread.toDouble(), random.nextDouble())).toFloat(),
        ) else configured
        // 模型空间 → 世界空间：x=右、y=上、z 负=前
        val rightRaw = Vec3d(-look.z, 0.0, look.x)
        val right = if (rightRaw.length() > 1.0e-6) rightRaw.normalize() else Vec3d(1.0, 0.0, 0.0)
        val up = right.crossProduct(look).normalize()
        var world = Vec3d(
            right.x * base[0] + up.x * base[1] - look.x * base[2],
            right.y * base[0] + up.y * base[1] - look.y * base[2],
            right.z * base[0] + up.z * base[1] - look.z * base[2],
        ).normalize()
        if (config.angleMode && spread > 0f) {
            world = sampleCone(world, spread)
        }
        return world
    }

    /** 在以 axis 为轴、半角为 halfAngleDegrees 的圆锥内均匀采样一个单位方向。 */
    private fun sampleCone(axis: Vec3d, halfAngleDegrees: Float): Vec3d {
        val cosine = RenewMuzzleSemantics.coneCosine(halfAngleDegrees.toDouble(), random.nextDouble())
        val theta = Math.acos(cosine)
        val phi = random.nextDouble() * Math.PI * 2
        // 与上游写 molang 变量同一套正交基推导：u = (-y, x, 0)/hypot(x,y)，v = axis × u。
        val lateral = Math.hypot(axis.x, axis.y)
        val u = if (lateral > 1.0e-6) {
            Vec3d(-axis.y / lateral, axis.x / lateral, 0.0)
        } else {
            Vec3d(1.0, 0.0, 0.0)
        }
        val v = axis.crossProduct(u).normalize()
        val sinTheta = Math.sin(theta)
        return axis.scale(Math.cos(theta))
            .add(u.scale(Math.cos(phi) * sinTheta))
            .add(v.scale(Math.sin(phi) * sinTheta))
            .normalize()
    }

    /** 解析枪口配件（已装优先，其次内置）对火光/烟/照亮的影响（上游 resolveAttachmentEffect 等价）。 */
    private fun resolveAttachmentEffect(stack: ItemStack, iGun: IGun): MuzzleAttachmentEffect {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val exclusive = snapshot.guns[iGun.getGunId(stack)]?.data?.exclusiveAttachments ?: emptyMap()
        var attachmentId = iGun.getAttachmentId(stack, AttachmentType.MUZZLE)
        if (attachmentId == DefaultAssets.EMPTY_ATTACHMENT_ID) {
            attachmentId = iGun.getBuiltInAttachmentId(stack, AttachmentType.MUZZLE)
        }
        if (attachmentId == DefaultAssets.EMPTY_ATTACHMENT_ID) {
            return MuzzleAttachmentEffect.NONE
        }
        val data = TACZGunPropertyResolver.attachmentDataFor(snapshot, attachmentId, exclusive)
            ?: return MuzzleAttachmentEffect.NONE
        val raw = data.raw
        val flashHider = readNonNegative(raw.get("flash_hider"))
        val smokeHider = readNonNegative(raw.get("smoke_hider"))
        val smokeSpeedScale = readNonNegative(raw.get("smoke_speed_scale"))
        val smokeCountScale = readNonNegative(raw.get("smoke_count_scale"))
        val direction = SmokeDirectionData.parse(
            raw.get("smoke_directions"),
            readNonNegative(raw.get("smoke_spread_angle")),
            raw.get("smoke_direction"),
            readNonNegative(raw.get("smoke_spread")),
        )
        val offset = TACZClientAssetManager.getAttachmentIndex(attachmentId)?.muzzleFlashOffset ?: 0f
        return MuzzleAttachmentEffect(
            offsetBb = offset,
            flashScale = flashHider ?: 1f,
            smokeScale = smokeHider ?: 1f,
            smokeSpeedScale = smokeSpeedScale ?: 1f,
            smokeCountScale = smokeCountScale ?: 1f,
            smokeDirection = direction,
            silenced = RenewMuzzleSemantics.isSilenced(data.modifiers["silence"]?.getValue()),
            hasFlashHider = flashHider != null,
        )
    }

    /** Built-in RENEW renderer attachment contract: scale multiplier and forward offset in blocks. */
    @JvmStatic
    public fun renewFlashSettings(stack: ItemStack): FloatArray {
        val gun = stack.item as? IGun ?: return floatArrayOf(0f, 0f)
        val effect = resolveAttachmentEffect(stack, gun)
        val scale = if (effect.silenced && !effect.hasFlashHider) 0f else effect.flashScale
        return floatArrayOf(scale, effect.offsetBb / 16f)
    }

    private fun readNonNegative(element: JsonElement?): Float? {
        if (element == null || element.isJsonNull || !element.isJsonPrimitive || !element.asJsonPrimitive.isNumber) {
            return null
        }
        val value = element.asFloat
        return if (value.isFinite() && value >= 0f) value else null
    }

    /**
     * 渲染第一人称枪体前调用（上游 getFirstPersonModelLight 等价）：
     * renew 开火后 50ms 窗口内，按 flash_light_level 提升 lightmap 的方块光分量。
     *
     * @return 需要在渲染后恢复的原 lightmap 坐标；null 表示不干预
     */
    public fun beginFirstPersonMuzzleLight(player: EntityLivingBase, display: GunDisplay?): DoubleArray? {
        if (flashLightLevel <= 0 || display == null || display !== lightDisplay) {
            return null
        }
        if (LegacyGunClock.clientNowMillis() - lightShootTime >= FLASH_LIGHT_TIME_MS) {
            return null
        }
        val world = player.entityWorld
        val pos = player.position
        val envBlock = world.getLightFor(EnumSkyBlock.BLOCK, pos)
        val envSky = world.getLightFor(EnumSkyBlock.SKY, pos)
        if (envBlock >= 12) {
            return null
        }
        // 暗处最多提高十级，火光提亮上限为十二级；保留更亮的环境光
        val flashLightLimit = Math.min(12, envBlock + 10)
        val blockLight = Math.max(envBlock, Math.min(flashLightLevel, flashLightLimit))
        val previous = doubleArrayOf(
            lastBrightnessX.toDouble(),
            lastBrightnessY.toDouble(),
        )
        setLightmapTextureCoords((blockLight * 16).toDouble(), (envSky * 16).toDouble())
        return previous
    }

    /** 渲染第一人称枪体后调用：恢复 lightmap 原坐标。 */
    public fun endFirstPersonMuzzleLight(saved: DoubleArray?) {
        if (saved != null) {
            setLightmapTextureCoords(saved[0], saved[1])
        }
    }

    private val lastBrightnessX: Float
        get() = net.minecraft.client.renderer.OpenGlHelper.lastBrightnessX

    private val lastBrightnessY: Float
        get() = net.minecraft.client.renderer.OpenGlHelper.lastBrightnessY

    private fun setLightmapTextureCoords(x: Double, y: Double) {
        net.minecraft.client.renderer.OpenGlHelper.setLightmapTextureCoords(
            net.minecraft.client.renderer.OpenGlHelper.lightmapTexUnit,
            x.toFloat(),
            y.toFloat(),
        )
    }
}

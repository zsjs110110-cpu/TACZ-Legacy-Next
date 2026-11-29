package com.tacz.legacy.client.particle

import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoDisplay
import com.tacz.legacy.client.resource.pojo.display.ammo.HitSurfaceParticle
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.util.ColorHex
import net.minecraft.block.Block
import net.minecraft.client.Minecraft
import net.minecraft.client.particle.Particle
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumParticleTypes
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import java.util.Random
import javax.annotation.Nullable

/**
 * 命中方块的粒子表现（上游 HitSurfaceParticleSpawner 的 1.12.2 等价，S4.5）：
 * - 弹孔：enable_bullet_hole 三级门禁（gun display 的 gun_ammo 覆盖 > ammo display > 默认 true）
 * - 方块碎屑：hit_block_particle_count 配置化（默认 3、clamp 32），incendiary 用 LAVA
 * - display 配置粒子：hit_surface_particles（gun display 的 gun_ammo 优先覆盖 ammo display）
 *
 * A02（B3）：display 粒子改走 ParticleManager.spawnEffectParticle（返回粒子引用），
 * 按 pojo 语义消费 life_time（setMaxAge）、color（setRBGColorF）、alpha（setAlphaF、clamp 0..1）、
 * scale（multipleParticleScaleBy，dust 系除外——上游 usesScaleInParticleOptions 同款例外，
 * 且 1.12 ParticleRedstone.renderParticle 每帧用 reddustParticleScale 重置 particleScale，
 * 构造后缩放对 REDSTONE 无效）。dust/dust_color_transition 颜色经 REDSTONE 速度参数传达。
 *
 * 1.12.2 等价差异（A 类，登记 UPSTREAM-DIFF）：
 * - dust_color_transition 双色渐变 1.12 不支持（单色，取 from 色）。
 * - 上游带空格参数形式（ParticleArgument 语法）桥接 dust 系：`minecraft:dust r g b [size]`、
 *   `minecraft:dust_color_transition fr fg fb tr tg tb [size]`（size 无通道，忽略）；其他带参形式跳过。
 * - minecraft:item 粒子与上游一致不支持。
 */
@SideOnly(Side.CLIENT)
internal object LegacyHitSurfaceParticles {
    private const val DEFAULT_BLOCK_PARTICLE_COUNT = 3
    private const val MAX_BLOCK_PARTICLE_COUNT = 32
    private const val DEFAULT_SURFACE_OFFSET = 0.03f
    private const val DEFAULT_RANDOM_OFFSET = 0.01f
    private const val DEFAULT_BLOCK_NORMAL_SPEED = 0.14f
    private const val DEFAULT_BLOCK_RANDOM_SPEED = 0.015f
    private const val DEFAULT_BLOCK_SPREAD_ANGLE = 30.0f
    private const val MAX_DISPLAY_PARTICLE_COUNT_PER_HIT = 64

    /** dust 系默认色（对齐上游 1.0f, 0.35f, 0.1f） */
    internal val DEFAULT_DUST_COLOR = floatArrayOf(1.0f, 0.35f, 0.1f)

    /**
     * 1.20 粒子注册名 -> 1.12 EnumParticleTypes 等价（A 类差异：名称不同、外观近似）。
     * 仅映射语义明确且内置换弹实际会用到的项；无等价物的（mycelium 等）不映射。
     */
    internal val PARTICLE_ALIASES: Map<String, EnumParticleTypes> = mapOf(
        "minecraft:smoke" to EnumParticleTypes.SMOKE_NORMAL,
        "minecraft:large_smoke" to EnumParticleTypes.SMOKE_LARGE,
        "minecraft:poof" to EnumParticleTypes.EXPLOSION_NORMAL,
        "minecraft:bubble" to EnumParticleTypes.WATER_BUBBLE,
        "minecraft:splash" to EnumParticleTypes.WATER_SPLASH,
        "minecraft:enchanted_hit" to EnumParticleTypes.CRIT_MAGIC,
        "minecraft:campfire_signal_smoke" to EnumParticleTypes.SMOKE_LARGE,
        "minecraft:campfire_cosy_smoke" to EnumParticleTypes.SMOKE_NORMAL,
        "minecraft:entity_effect" to EnumParticleTypes.SPELL_MOB,
        "minecraft:effect" to EnumParticleTypes.SPELL_MOB,
        "minecraft:dripping_water" to EnumParticleTypes.DRIP_WATER,
        "minecraft:dripping_lava" to EnumParticleTypes.DRIP_LAVA,
    )

    /**
     * 命中方块的客户端表现入口：弹孔 + 方块碎屑 + display 配置粒子。
     * 距离门与总开关与上游一致：HIT_PARTICLE_ENABLE 管（弹孔+碎屑），
     * HIT_EXTRA_PARTICLE_ENABLE 管 display 配置粒子。
     */
    internal fun onBulletHitBlock(
        world: World,
        blockPos: BlockPos,
        face: EnumFacing,
        hitX: Double,
        hitY: Double,
        hitZ: Double,
        ammoId: ResourceLocation?,
        gunDisplayId: ResourceLocation?,
        incendiary: Boolean,
    ) {
        if (!LegacyConfigManager.client.hitParticleEnable) {
            return
        }
        if (!isCloseEnough(hitX, hitY, hitZ)) {
            return
        }
        val state = world.getBlockState(blockPos)
        val stateId = Block.getStateId(state)
        // ammoId 是数据 id（如 tacz:12g），display 索引键是 displayId（如 tacz:12g_display）——
        // 先经 resolveAmmoDisplayId 解析（buildAmmoShellRenderAsset 同模式），不能拿 ammoId 直查
        val ammoDisplayId = ammoId?.let {
            TACZGunPackPresentation.resolveAmmoDisplayId(TACZGunPackRuntimeRegistry.getSnapshot(), it)
        }
        val ammoDisplay = ammoDisplayId?.let(TACZClientAssetManager::getAmmoDisplay)
        val gunDisplay = gunDisplayId?.let(TACZClientAssetManager::getGunDisplay)
        val random = world.rand

        // 弹孔（enable_bullet_hole 三级门禁）
        if (resolveBulletHoleEnabled(gunDisplay, ammoDisplay)) {
            Minecraft.getMinecraft().effectRenderer.spawnEffectParticle(
                LegacyParticleFactoryRegistry.BULLET_HOLE_ID,
                hitX, hitY, hitZ,
                0.0, 0.0, 0.0,
                stateId, face.index, blockPos.x, blockPos.y, blockPos.z,
                resolveBulletHoleColor(gunDisplay, ammoDisplay),
            )
        }

        // 方块碎屑（incendiary -> LAVA）
        val debrisCount = resolveHitBlockParticleCount(ammoDisplay)
        for (i in 0 until debrisCount) {
            val type = if (incendiary) EnumParticleTypes.LAVA else EnumParticleTypes.BLOCK_CRACK
            val pos = randomPosition(random, hitX, hitY, hitZ, face, DEFAULT_SURFACE_OFFSET.toDouble(), DEFAULT_RANDOM_OFFSET.toDouble())
            val speed = randomVelocity(random, face, DEFAULT_BLOCK_NORMAL_SPEED.toDouble(), DEFAULT_BLOCK_RANDOM_SPEED.toDouble(), DEFAULT_BLOCK_SPREAD_ANGLE.toDouble())
            world.spawnParticle(type, pos.x, pos.y, pos.z, speed.x, speed.y, speed.z, stateId)
        }

        // display 配置粒子
        if (!LegacyConfigManager.client.hitExtraParticleEnable) {
            return
        }
        val particles = resolveHitSurfaceParticles(gunDisplay, ammoDisplay) ?: return
        var remainingCount = MAX_DISPLAY_PARTICLE_COUNT_PER_HIT
        for (particle in particles) {
            remainingCount -= spawnDisplayParticle(world, random, stateId, hitX, hitY, hitZ, face, particle, remainingCount)
            if (remainingCount <= 0) {
                return
            }
        }
    }

    /** 距离门：HIT_PARTICLE_MAX_DISTANCE，0 = 始终生成（对齐上游 isCloseEnough）。 */
    private fun isCloseEnough(hitX: Double, hitY: Double, hitZ: Double): Boolean {
        val maxDistance = LegacyConfigManager.client.hitParticleMaxDistance
        if (maxDistance <= 0) {
            return true
        }
        val player = Minecraft.getMinecraft().player ?: return false
        val dx = player.posX - hitX
        val dy = player.posY + player.eyeHeight - hitY
        val dz = player.posZ - hitZ
        return dx * dx + dy * dy + dz * dz <= maxDistance.toLong() * maxDistance.toLong()
    }

    /** 弹孔门禁三级优先级：gun display gun_ammo 覆盖 > ammo display > 默认 true（对齐上游）。 */
    internal fun resolveBulletHoleEnabled(@Nullable gunDisplay: GunDisplay?, @Nullable ammoDisplay: AmmoDisplay?): Boolean {
        return gunDisplay?.gunAmmo?.bulletHoleEnabled
            ?: ammoDisplay?.bulletHoleEnabled
            ?: true
    }

    /**
     * CL14：弹孔基色 = gun display 的 tracer_color，缺省回退弹药 tracer_color，再缺省白色
     * （上游 BulletHoleParticle L60-75）。支持 `#RRGGBB` / `0xRRGGBB` / 裸六位。
     */
    internal fun resolveBulletHoleColor(@Nullable gunDisplay: GunDisplay?, @Nullable ammoDisplay: AmmoDisplay?): Int {
        val text = gunDisplay?.gunAmmo?.tracerColor ?: ammoDisplay?.tracerColor ?: "#FFFFFF"
        val normalized = when {
            text.startsWith("0x", ignoreCase = true) -> "#" + text.substring(2)
            text.startsWith("#") -> text
            else -> "#$text"
        }
        val rgb = com.tacz.legacy.util.ColorHex.colorTextToRgbFloatArray(normalized) ?: return 0xFFFFFF
        val red = Math.round(rgb[0] * 255f).coerceIn(0, 255)
        val green = Math.round(rgb[1] * 255f).coerceIn(0, 255)
        val blue = Math.round(rgb[2] * 255f).coerceIn(0, 255)
        return (red shl 16) or (green shl 8) or blue
    }

    /** 方块碎屑数量：hit_block_particle_count ?? 默认 3，clamp ≤32（对齐上游）。 */
    internal fun resolveHitBlockParticleCount(@Nullable ammoDisplay: AmmoDisplay?): Int {
        val configured = ammoDisplay?.hitBlockParticleCount
        val count = configured ?: DEFAULT_BLOCK_PARTICLE_COUNT
        return count.coerceIn(0, MAX_BLOCK_PARTICLE_COUNT)
    }

    /** display 配置粒子：gun display 的 gun_ammo 优先覆盖 ammo display（对齐上游 getDisplayParticles）。 */
    @Nullable
    internal fun resolveHitSurfaceParticles(@Nullable gunDisplay: GunDisplay?, @Nullable ammoDisplay: AmmoDisplay?): List<HitSurfaceParticle>? {
        val gunOverride = gunDisplay?.gunAmmo?.hitSurfaceParticles
        if (gunOverride != null) {
            return gunOverride
        }
        return ammoDisplay?.hitSurfaceParticles
    }

    /** 单条 display 粒子：返回实际生成数量（对齐上游 spawnDisplayParticle）。 */
    private fun spawnDisplayParticle(
        world: World,
        random: Random,
        stateId: Int,
        hitX: Double, hitY: Double, hitZ: Double,
        face: EnumFacing,
        particle: HitSurfaceParticle,
        maxCount: Int,
    ): Int {
        val resolved = resolveParticle(particle, stateId) ?: return 0
        if (maxCount <= 0) {
            return 0
        }
        val count = randomCount(random, particle).coerceAtMost(maxCount)
        val manager = Minecraft.getMinecraft().effectRenderer
        var spawned = 0
        for (i in 0 until count) {
            val pos = randomPosition(random, hitX, hitY, hitZ, face, particle.surfaceOffset.toDouble(), particle.randomOffset.toDouble())
            val result: Particle? = when (resolved) {
                is ResolvedParticle.StateParam -> {
                    val speed = randomVelocity(random, face, particle.normalSpeed.toDouble(), particle.randomSpeed.toDouble(), particle.spreadAngle.toDouble())
                    manager.spawnEffectParticle(resolved.type.particleID, pos.x, pos.y, pos.z, speed.x, speed.y, speed.z, resolved.stateId)
                }
                is ResolvedParticle.RedstoneColor -> {
                    // 1.12 REDSTONE 颜色占用速度参数位（A 类差异：锥体速度让位颜色）
                    manager.spawnEffectParticle(EnumParticleTypes.REDSTONE.particleID, pos.x, pos.y, pos.z, resolved.r.toDouble(), resolved.g.toDouble(), resolved.b.toDouble())
                }
                is ResolvedParticle.Simple -> {
                    val speed = randomVelocity(random, face, particle.normalSpeed.toDouble(), particle.randomSpeed.toDouble(), particle.spreadAngle.toDouble())
                    manager.spawnEffectParticle(resolved.type.particleID, pos.x, pos.y, pos.z, speed.x, speed.y, speed.z)
                }
            }
            if (result != null) {
                applyParticleOverrides(result, particle, resolved is ResolvedParticle.RedstoneColor)
                spawned++
            }
        }
        return spawned
    }

    /**
     * A02：粒子引用上的 pojo 覆盖（上游 applyParticleOverrides 的 1.12.2 等价）：
     * - life_time -> setMaxAge（上游 setLifetime）
     * - color -> setRBGColorF（上游 setColor；dust 系同覆盖，与上游一致）
     * - alpha -> setAlphaF（clamp 0..1；上游 pojo 有字段、spawn 侧不消费，本侧按 A02 补消费）
     * - scale -> multipleParticleScaleBy（上游 usesScaleInParticleOptions 例外：dust 系不调用；
     *   1.12 ParticleRedstone.renderParticle 每帧重置 particleScale，构造后缩放对 REDSTONE 无效）
     */
    internal fun applyParticleOverrides(result: Particle, particle: HitSurfaceParticle, isDust: Boolean) {
        result.setMaxAge(particle.lifeTime)
        val color = particle.color
        if (!color.isNullOrBlank()) {
            val rgb = ColorHex.colorTextToRgbFloatArray(color)
            if (rgb != null) {
                result.setRBGColorF(rgb[0], rgb[1], rgb[2])
            }
        }
        val alpha = particle.alpha
        if (alpha != null) {
            result.setAlphaF(alpha.coerceIn(0.0f, 1.0f))
        }
        val scale = particle.scale
        if (scale != null && scale > 0.0f && !isDust) {
            result.multipleParticleScaleBy(scale)
        }
    }

    /** 1.12 粒子等价解析结果。 */
    internal sealed class ResolvedParticle {
        data class StateParam(val type: EnumParticleTypes, val stateId: Int) : ResolvedParticle()
        data class RedstoneColor(val r: Float, val g: Float, val b: Float) : ResolvedParticle()
        data class Simple(val type: EnumParticleTypes) : ResolvedParticle()
    }

    /**
     * 粒子名到 1.12 EnumParticleTypes 的等价解析（对齐上游 parseParticle）：
     * minecraft:block -> BLOCK_CRACK(stateId)；minecraft:falling_dust -> FALLING_DUST(stateId)；
     * dust / dust_color_transition -> REDSTONE（颜色参数）；minecraft:item -> 不支持；
     * 带空格参数形式 -> 仅 dust 系桥接（parseDustArgumentForm），其他不支持；
     * 其他 -> EnumParticleTypes.getByName（去 namespace）。
     */
    @Nullable
    internal fun resolveParticle(particle: HitSurfaceParticle, blockStateId: Int): ResolvedParticle? {
        return resolveParticleName(particle.name, particle.color, blockStateId)
    }

    /**
     * CL16：按粒子名解析（命中粒子与飞行弹药尾迹共用同一套 1.12 等价映射）。
     * `color` 仅对 dust 系有效；飞行尾迹没有 color 字段时给 null（走默认色）。
     */
    @Nullable
    internal fun resolveParticleName(@Nullable name: String?, @Nullable color: String?, blockStateId: Int): ResolvedParticle? {
        val trimmed = name?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
        if (trimmed.contains(' ')) {
            // 上游走 ParticleArgument 解析；A02 桥接 dust 系参数形式，其他跳过（A 类差异）
            return parseDustArgumentForm(trimmed)
        }
        return when (normalizeParticleId(trimmed)) {
            "minecraft:block" -> ResolvedParticle.StateParam(EnumParticleTypes.BLOCK_CRACK, blockStateId)
            "minecraft:falling_dust" -> ResolvedParticle.StateParam(EnumParticleTypes.FALLING_DUST, blockStateId)
            "minecraft:dust", "minecraft:dust_color_transition" -> {
                val rgb = colorOrDefault(color)
                ResolvedParticle.RedstoneColor(rgb[0], rgb[1], rgb[2])
            }
            "minecraft:item" -> null
            else -> {
                // 1.20 粒子名 -> 1.12 等价（CL16：内置换弹/枪包用的是上游命名，1.12 枚举名不同）
                val alias = PARTICLE_ALIASES[trimmed]
                if (alias != null) {
                    return ResolvedParticle.Simple(alias)
                }
                val stripped = trimmed.substringAfter(':')
                val type = EnumParticleTypes.getByName(stripped) ?: EnumParticleTypes.getByName(trimmed)
                if (type == null) null else ResolvedParticle.Simple(type)
            }
        }
    }

    /**
     * A02：上游 ParticleArgument 带参形式的 dust 系桥接。
     * `minecraft:dust r g b [size]` 与 `minecraft:dust_color_transition fr fg fb tr tg tb [size]`
     * （r,g,b ∈ [0,1]）。1.12 REDSTONE 速度位承载颜色（取 from 色），size 无通道忽略；
     * to 色渐变 1.12 不支持（单色，A 类登记）。参数不足/超界/非数字/其他粒子名 → null。
     */
    @Nullable
    internal fun parseDustArgumentForm(trimmed: String): ResolvedParticle? {
        val tokens = trimmed.split(Regex("\\s+"))
        val id = normalizeParticleId(tokens[0])
        // 总 token 数（含 id）：dust = id+3 色(+size 可选)；dust_color_transition = id+6 色(+size 可选)
        val minTokens = when (id) {
            "minecraft:dust" -> 4
            "minecraft:dust_color_transition" -> 7
            else -> return null
        }
        if (tokens.size < minTokens || tokens.size > minTokens + 1) {
            return null
        }
        val r = tokens[1].toFloatOrNull() ?: return null
        val g = tokens[2].toFloatOrNull() ?: return null
        val b = tokens[3].toFloatOrNull() ?: return null
        if (r < 0.0f || r > 1.0f || g < 0.0f || g > 1.0f || b < 0.0f || b > 1.0f) {
            return null
        }
        return ResolvedParticle.RedstoneColor(r, g, b)
    }

    /** normalizeParticleId 等价：取首 token，已是规范 id 形态（本方法仅做小写化兼容）。 */
    private fun normalizeParticleId(name: String): String {
        return name.lowercase()
    }

    /** 颜色解析：#RRGGBB -> [r,g,b]；空/非法 -> 上游默认色（对齐 colorOrDefault）。 */
    internal fun colorOrDefault(@Nullable colorText: String?): FloatArray {
        if (colorText.isNullOrBlank()) {
            return DEFAULT_DUST_COLOR.copyOf()
        }
        return ColorHex.colorTextToRgbFloatArray(colorText) ?: DEFAULT_DUST_COLOR.copyOf()
    }

    /** count_min/count_max/count_range 语义（对齐上游 randomCount）。 */
    internal fun randomCount(random: Random, particle: HitSurfaceParticle): Int {
        var min = particle.countMin
        var max = particle.countMax
        if (max < min) {
            val swap = min
            min = max
            max = swap
        }
        if (max == min) {
            return min
        }
        return min + random.nextInt(max - min + 1)
    }

    /** 命中点沿法向偏移 + 高斯随机偏移（对齐上游 randomPosition）。 */
    private fun randomPosition(random: Random, hitX: Double, hitY: Double, hitZ: Double, face: EnumFacing, surfaceOffset: Double, randomOffset: Double): Vec3d {
        val offsetX = if (randomOffset == 0.0) 0.0 else random.nextGaussian() * randomOffset
        val offsetY = if (randomOffset == 0.0) 0.0 else random.nextGaussian() * randomOffset
        val offsetZ = if (randomOffset == 0.0) 0.0 else random.nextGaussian() * randomOffset
        return Vec3d(
            hitX + face.xOffset * surfaceOffset + offsetX,
            hitY + face.yOffset * surfaceOffset + offsetY,
            hitZ + face.zOffset * surfaceOffset + offsetZ,
        )
    }

    /** 法向锥体速度 + 高斯随机速度（对齐上游 randomVelocity）。 */
    private fun randomVelocity(random: Random, face: EnumFacing, normalSpeed: Double, randomSpeed: Double, spreadAngle: Double): Vec3d {
        val rawNormal = Vec3d(face.xOffset.toDouble(), face.yOffset.toDouble(), face.zOffset.toDouble())
        val normalLength = Math.sqrt(rawNormal.x * rawNormal.x + rawNormal.y * rawNormal.y + rawNormal.z * rawNormal.z)
        val normal = if (normalLength > 1.0E-12) rawNormal.scale(1.0 / normalLength) else rawNormal
        val tangent: Vec3d = if (Math.abs(normal.y) > 0.9) {
            Vec3d(1.0, 0.0, 0.0)
        } else {
            normal.crossProduct(Vec3d(0.0, 1.0, 0.0)).normalize()
        }
        val bitangent = normal.crossProduct(tangent).normalize()
        val spread = Math.tan(Math.toRadians(spreadAngle))
        val cone = normal
            .add(tangent.scale(random.nextGaussian() * spread))
            .add(bitangent.scale(random.nextGaussian() * spread))
            .normalize()
            .scale(normalSpeed)
        val randomVector = Vec3d(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).scale(randomSpeed)
        return cone.add(randomVector)
    }
}

package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.event.GunFireEvent
import com.tacz.legacy.api.event.GunFirePostEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.api.modifier.Modifier
import com.tacz.legacy.api.util.LuaEntityAccessor
import com.tacz.legacy.api.util.LuaNbtAccessor
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.EntityKineticBullet
import com.tacz.legacy.common.foundation.LegacyGunClock
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.item.ModernKineticGunItem
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageGunFire
import com.tacz.legacy.common.network.message.event.ServerMessageGunFirePost
import com.tacz.legacy.common.resource.*
import com.tacz.legacy.sound.SoundManager
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.items.CapabilityItemHandler
import org.luaj.vm2.LuaFunction
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import java.util.function.BooleanSupplier
import java.util.function.Supplier
import com.tacz.legacy.common.resource.LuaSafeCoerce

/**
 * 枪械数据脚本 API。与上游 TACZ ModernKineticGunScriptAPI 行为 1:1 对齐。
 * 脚本通过本 API 执行射击、弹药操作、换弹、拉栓、过热等全部逻辑。
 *
 * 所有公共方法都直接暴露给 Lua 脚本，不允许吞异常。
 */
@Suppress("unused") // Lua scripts call these methods via reflection
internal class TACZGunScriptAPI {
    // 与上游 ModernKineticGunScriptAPI 对齐：状态字段一律 private，
    // 脚本只能调 public **方法**。若把这些字段暴露成 internal/public，
    // luaj 的 JavaInstance 反射会允许脚本直接读写（例如把 shooter 换成别的实体），
    // 上游没有这个能力面。
    private lateinit var shooter: EntityLivingBase
    private lateinit var dataHolder: ShooterDataHolder
    private lateinit var itemStack: ItemStack
    private var pitchSupplier: Supplier<Float>? = null
    private var yawSupplier: Supplier<Float>? = null

    private var iGun: IGun? = null
    private var gunData: GunCombatData? = null
    private var scriptParamTable: LuaTable? = null

    // API-04：脚本侧 NBT / 实体包装的惰性缓存（与上游 getNbt/getEntityUtil 一致）
    private var nbtUtil: LuaNbtAccessor? = null
    private var nbtUtilSourceTag: NBTTagCompound? = null
    private var entityAccessor: LuaEntityAccessor? = null
    private var entityAccessorShooter: EntityLivingBase? = null

    /**
     * 脚本可调用的单发伤害倍率。对齐上游 ModernKineticGunScriptAPI#setShotDamageMultiplier：
     * 脚本在 shootOnce 之前设置，本次射击生成的所有子弹都套用该值；默认 1，不设置时与基线完全一致。
     */
    private var shotDamageScale: Float = 1.0f
    private var projectileSpeedScale: Float = 1.0f

    fun initGunItem() {
        val item = itemStack.item
        if (item is IGun) {
            iGun = item
            val id = item.getGunId(itemStack)
            gunData = GunDataAccessor.getGunData(id)
            val params = gunData?.scriptParams
            if (params != null) {
                val t = LuaTable()
                for ((k, v) in params) {
                    t.set(k, LuaSafeCoerce.coerce(v))
                }
                scriptParamTable = t
            }
        } else {
            iGun = null
            gunData = null
            scriptParamTable = null
        }
    }

    // =====================================================================
    // 射击
    // =====================================================================

    fun shootOnce(consumeAmmo: Boolean) {
        val gun = iGun ?: return
        val data = gunData ?: return

        val fireMode = gun.getFireMode(itemStack)
        val cycles = if (fireMode == FireMode.BURST) data.burstCount.coerceAtLeast(1) else 1
        val period = if (fireMode == FireMode.BURST) data.getBurstShootIntervalMs() else 1L
        val shotDamage = shotDamageScale
        val shotSpeed = projectileSpeedScale

        BurstFireTaskScheduler.addCycleTask(BooleanSupplier {
            performSingleFire(consumeAmmo, shotDamage, shotSpeed)
        }, period, cycles)
    }

    /**
     * 脚本入口：设置本次射击的伤害倍率（上游 ModernKineticGunScriptAPI#setShotDamageMultiplier）。
     * 下次 shootOnce 生成的所有子弹（含霰弹/连发）都会使用同一倍率。
     */
    fun setShotDamageMultiplier(value: Float) {
        shotDamageScale = clampShotMultiplier(value)
    }

    fun getShotDamageMultiplier(): Float = shotDamageScale

    fun setProjectileSpeedMultiplier(value: Float) {
        projectileSpeedScale = clampShotMultiplier(value)
    }

    fun getProjectileSpeedMultiplier(): Float = projectileSpeedScale

    private fun clampShotMultiplier(value: Float): Float =
        if (value.isNaN()) 1f else value.coerceIn(0f, 256f)

    private fun performSingleFire(consumeAmmo: Boolean, shotDamage: Float, shotSpeed: Float): Boolean {
        if (shooter.isDead || shooter.heldItemMainhand !== itemStack || shooter.heldItemMainhand.isEmpty) {
            return false
        }
        val gun = iGun ?: return false
        val data = gunData ?: return false

        // 连发排队期间可能进入换弹/拉栓；这里重新检查互斥状态，避免脚本路径继续消耗弹药并生成实体
        if (dataHolder.reloadStateType.isReloading() || dataHolder.isBolting) {
            return false
        }

        val logicalSide = if (shooter.world.isRemote) Side.CLIENT else Side.SERVER
        val fireEvent = GunFireEvent(shooter, itemStack, logicalSide)
        if (MinecraftForge.EVENT_BUS.post(fireEvent)) return true

        if (!shooter.world.isRemote) {
            TACZNetworkHandler.sendToTrackingEntity(ServerMessageGunFire(shooter.entityId, itemStack), shooter)
        }

        if (consumeAmmo) {
            if (!reduceAmmoOnce()) {
                return false
            }
        }

        // 过热处理：检查脚本是否定义了 handle_shoot_heat
        if (data.hasHeatData) {
            val heatFunc = GunScriptHooks.find(data, "handle_shoot_heat")
            if (heatFunc != null) {
                GunScriptHooks.run(data, "handle_shoot_heat", { handleShootHeat() }) {
                    heatFunc.call(LuaSafeCoerce.coerce(this))
                }
            } else {
                handleShootHeat()
            }
        }

        // 生成子弹
        if (!shooter.world.isRemote) {
            val bulletData = data.bulletData
            val gunId = gun.getGunId(itemStack)
            // API-07：子弹/音效携带的 display 与渲染同源（物品级覆盖优先，缺省回退枪械默认）。
            val gunDisplayId = LegacyRuntimeTooltipSupport.resolveGunDisplayId(itemStack, gun)
                ?: DefaultAssets.DEFAULT_GUN_DISPLAY_ID
            val nearbySoundProfile = TACZGunSoundRouting.resolveNearbyFireSoundProfile(itemStack)
            val ammoId = data.ammoId ?: DefaultAssets.EMPTY_AMMO_ID

            if (nearbySoundProfile.soundDistance > 0) {
                val soundKey = if (nearbySoundProfile.useSilenceSound) {
                    SoundManager.SILENCE_3P_SOUND
                } else {
                    SoundManager.SHOOT_3P_SOUND
                }
                SoundManager.sendSoundToNearby(
                    shooter, nearbySoundProfile.soundDistance, gunId, gunDisplayId, soundKey,
                    0.8f, 0.9f + shooter.world.rand.nextFloat() * 0.125f,
                )
            }

            val fireMode = gun.getFireMode(itemStack)
            // 对齐 LivingEntityShoot.performSingleFire：脚本枪同样应用 fire_mode_adjust 全部 5 项调整
            val fireModeAdjust = data.fireModeAdjusts[fireMode]
            // DATA-03：对齐上游 AmmoSpeedModifier.initCache + ModernKineticGunScriptAPI:149-151。
            // 聚合必须在 m/s 量纲上完成（基础 speed + fire_mode 差值 → 配件 eval），
            // 最后才 ×全局倍率并 /20 转 tick 速度。
            val ammoSpeedBase = bulletData.speed + (fireModeAdjust?.ammoSpeed ?: 0f)
            // 兼容层 ③ C1-2/C1-5：配件 modifier 一次收集，ammo_speed 先 eval 出初速，
            // damage/战斗属性在子弹循环内覆盖（必须早于 applySpread）
            val attachmentModifiers = com.tacz.legacy.common.resource.TACZGunPropertyResolver.collectAttachmentModifiers(itemStack, gun)
            val modifiedSpeedPerSecond = if (attachmentModifiers != null && attachmentModifiers.ammoSpeed.isNotEmpty()) {
                com.tacz.legacy.common.resource.TACZAttachmentModifierRegistry
                    .evalNumeric(attachmentModifiers.ammoSpeed, ammoSpeedBase.toDouble()).toFloat()
            } else {
                ammoSpeedBase
            }
            val processedSpeed = BulletCombatData.toProcessedSpeed(
                modifyCachedProperty(data, LegacyGunPropertyModification.AMMO_SPEED, modifiedSpeedPerSecond).toFloat(),
                LegacyConfigManager.common.globalBulletSpeedModifier.toFloat(),
            ).let { speed -> (speed * shotSpeed).coerceIn(0f, Float.MAX_VALUE) }
            val bulletAmount = TACZBulletSpreadResolver.resolveBulletAmount(itemStack, gun, data)
            val pitchVal = pitchSupplier?.get() ?: shooter.rotationPitch
            val yawVal = yawSupplier?.get() ?: shooter.rotationYaw
            // 配件 ignite 合并（循环外算一次）
            val attachmentIgnite = com.tacz.legacy.common.resource.TACZGunPropertyResolver.resolveIgnite(itemStack, gun, data)

            // 施工图 S2.3：脚本路径同样应用后坐力推进
            TACZRecoilPush.apply(shooter, itemStack, gun, data, bulletAmount, pitchVal, yawVal)

            for (i in 0 until bulletAmount) {
                val isTracer = bulletData.hasTracerAmmo() && nextBulletIsTracer(bulletData.tracerCountInterval)
                val bullet = EntityKineticBullet(
                    shooter.world, shooter, bulletData, gunId, gunDisplayId, ammoId, isTracer,
                )
                bullet.applyShotgunDamageSpread(bulletAmount)
                // 脚本单发伤害倍率：每次射击把当前值同步到每颗子弹（默认 1，不影响未调用脚本的路径）
                bullet.setShotDamageMultiplier(shotDamage)
                fireModeAdjust?.let {
                    bullet.applyFireModeDamageAdjust(it.damage)
                    bullet.applyFireModeExtraAdjust(it.armorIgnore, it.headShot, it.knockback)
                }
                // 兼容层 ③：配件 modifier 接入子弹属性（与 LivingEntityShoot 路径一致）
                // 兼容层 ③ C1-2：damage 逐距离段 eval 覆盖基础伤害与距离衰减曲线
                attachmentModifiers?.let {
                    bullet.applyAttachmentModifiers(it)
                    bullet.applyAttachmentDamageModifier(it.damage)
                    // 兼容层 ③ C2-ext：effective_range 修正距离衰减曲线第一段
                    bullet.applyAttachmentEffectiveRange(it.effectiveRange)
                    // 兼容层 ③ C2-exp：explosion OR 语义（配件可点亮爆炸）
                    bullet.applyAttachmentExplosion(it.explosion)
                }
                bullet.applyIgniteModifier(attachmentIgnite)
                // B1/A01：脚本动态属性修改（与 LivingEntityShoot 路径一致；脚本路径复用本 api 上下文）
                bullet.applyScriptPropertyModification(this, data)
                TACZBulletSpreadResolver.applySpread(
                    shooter = shooter,
                    dataHolder = dataHolder,
                    gunItem = itemStack,
                    iGun = gun,
                    gunData = data,
                    bullet = bullet,
                    bulletIndex = i,
                    processedSpeed = processedSpeed,
                    pitch = pitchVal,
                    yaw = yawVal,
                    scriptApi = this,
                )
                shooter.world.spawnEntity(bullet)
            }

            // 施工图 S2.5：脚本射击成功同样发布后置事件并通知客户端
            MinecraftForge.EVENT_BUS.post(GunFirePostEvent(shooter, itemStack, Side.SERVER))
            TACZNetworkHandler.sendToTrackingEntity(ServerMessageGunFirePost(shooter.entityId, itemStack), shooter)
        }
        return true
    }

    // =====================================================================
    // 弹药操作
    // =====================================================================

    fun reduceAmmoOnce(): Boolean {
        val gun = iGun ?: return false
        val data = gunData ?: return false
        val boltType = data.boltType
        val hasAmmoInBarrel = gun.hasBulletInBarrel(itemStack) && boltType != BoltType.OPEN_BOLT
        val useInv = gun.useInventoryAmmo(itemStack)
        val hasInvAmmo = if (useInv) gun.hasInventoryAmmo(shooter, itemStack, isReloadingNeedConsumeAmmo()) else false
        val noAmmo = if (useInv) !hasInvAmmo else gun.getCurrentAmmoCount(itemStack) < 1

        return when (boltType) {
            BoltType.MANUAL_ACTION -> {
                if (!hasAmmoInBarrel) return false
                gun.setBulletInBarrel(itemStack, false)
                true
            }
            BoltType.CLOSED_BOLT -> {
                if (!noAmmo) {
                    if (useInv) return consumeAmmoFromPlayer(1) == 1
                    gun.reduceCurrentAmmoCount(itemStack)
                    return true
                }
                if (!hasAmmoInBarrel) return false
                gun.setBulletInBarrel(itemStack, false)
                true
            }
            BoltType.OPEN_BOLT -> {
                if (noAmmo) return false
                if (useInv) return consumeAmmoFromPlayer(1) == 1
                gun.reduceCurrentAmmoCount(itemStack)
                true
            }
        }
    }

    fun consumeAmmoFromPlayer(neededAmount: Int): Int {
        val gunItem = itemStack.item as? ModernKineticGunItem ?: return 0
        if (gunItem.useInventoryAmmo(itemStack) && !isReloadingNeedConsumeAmmo()) {
            return neededAmount
        }
        if (gunItem.useDummyAmmo(itemStack)) {
            val dummy = gunItem.getDummyAmmoAmount(itemStack)
            val consume = minOf(dummy, neededAmount)
            gunItem.setDummyAmmoAmount(itemStack, dummy - consume)
            return consume
        }
        val handler = shooter.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null) ?: return 0
        return gunItem.findAndExtractInventoryAmmo(handler, itemStack, neededAmount)
    }

    fun isShootingNeedConsumeAmmo(): Boolean {
        return com.tacz.legacy.api.entity.IGunOperator.fromLivingEntity(shooter)?.consumesAmmoOrNot() != false
    }

    fun isReloadingNeedConsumeAmmo(): Boolean {
        return com.tacz.legacy.api.entity.IGunOperator.fromLivingEntity(shooter)?.needCheckAmmo() != false
    }

    fun getNeededAmmoAmount(): Int {
        val gun = iGun ?: return 0
        val maxAmmo = LegacyGunRefitRuntime.computeAmmoCapacity(itemStack)
        return maxAmmo - gun.getCurrentAmmoCount(itemStack)
    }

    fun getAmmoAmount(): Int = iGun?.getCurrentAmmoCount(itemStack) ?: 0

    fun getMaxAmmoCount(): Int = LegacyGunRefitRuntime.computeAmmoCapacity(itemStack)

    fun getMagExtentLevel(): Int {
        val gun = iGun ?: return 0
        val attachmentId = gun.getAttachmentId(itemStack, AttachmentType.EXTENDED_MAG)
        // C10：带上枪 stack，让 exclusive_attachments 里的 extended_mag_level 生效
        return GunDataAccessor.getAttachmentExtendedMagLevel(itemStack, attachmentId).coerceIn(0, 3)
    }

    fun hasAmmoToConsume(): Boolean {
        if (!isReloadingNeedConsumeAmmo()) return true
        val gun = iGun ?: return false
        if (gun.useDummyAmmo(itemStack)) return gun.getDummyAmmoAmount(itemStack) > 0
        return gun.hasInventoryAmmo(shooter, itemStack, true)
    }

    fun putAmmoInMagazine(amount: Int): Int {
        if (amount < 0) return 0
        val gun = iGun ?: return amount
        val maxAmmo = LegacyGunRefitRuntime.computeAmmoCapacity(itemStack)
        val currentAmmo = gun.getCurrentAmmoCount(itemStack)
        val newAmmo = currentAmmo + amount
        if (maxAmmo < newAmmo) {
            gun.setCurrentAmmoCount(itemStack, maxAmmo)
            return newAmmo - maxAmmo
        }
        gun.setCurrentAmmoCount(itemStack, newAmmo)
        return 0
    }

    fun removeAmmoFromMagazine(amount: Int): Int {
        if (amount < 0) return 0
        val gun = iGun ?: return 0
        val currentAmmo = gun.getCurrentAmmoCount(itemStack)
        if (currentAmmo < amount) {
            gun.setCurrentAmmoCount(itemStack, 0)
            return currentAmmo
        }
        gun.setCurrentAmmoCount(itemStack, currentAmmo - amount)
        return amount
    }

    fun getAmmoCountInMagazine(): Int = iGun?.getCurrentAmmoCount(itemStack) ?: 0

    fun hasAmmoInBarrel(): Boolean {
        val data = gunData ?: return false
        return data.boltType != BoltType.OPEN_BOLT && (iGun?.hasBulletInBarrel(itemStack) == true)
    }

    fun setAmmoInBarrel(ammoInBarrel: Boolean) {
        iGun?.setBulletInBarrel(itemStack, ammoInBarrel)
    }

    /**
     * 脚本入口：按数量卸弹（对齐上游 ModernKineticGunScriptAPI.unloadAmmo）。
     * @param barrel 0 保留膛内，1 卸出膛内
     * @param amount 弹匣卸出数量，0 保留弹匣，-1 清空弹匣
     * @return 实际卸出总数（含膛内）；无效取值、背包直读或客户端调用返回 0
     */
    fun unloadAmmo(barrel: Int, amount: Int): Int {
        if ((barrel != 0 && barrel != 1) || amount < -1) {
            return 0
        }
        val gun = iGun ?: return 0
        val data = gunData ?: return 0
        return com.tacz.legacy.common.item.LegacyGunAmmoUnload.unloadAmmo(
            shooter = shooter,
            stack = itemStack,
            iGun = gun,
            gunData = data,
            unloadBarrel = barrel == 1,
            amount = amount,
        )
    }

    fun useInventoryAmmo(): Boolean = iGun?.useInventoryAmmo(itemStack) ?: false

    // =====================================================================
    // 时间与射击间隔
    // =====================================================================

    fun getShootInterval(): Long {
        val data = gunData ?: return 0L
        val gun = iGun ?: return 0L
        val fireMode = gun.getFireMode(itemStack)
        val coolDown = if (fireMode == FireMode.BURST) {
            (data.burstMinInterval * 1000f).toLong()
        } else {
            // 兼容层 ③ C1-3：配件 rpm modifier 与 heat 射速倍率共同参与射速计算，
            // 但顺序对齐上游 GunData:302-312 —— heat 在 clamp(1,1200) **之后**相乘（审计 B3-15）。
            val rpmModifiers = TACZGunPropertyResolver.collectGunNumericModifiers(itemStack, gun, "rpm")
            val heatRpmMultiplier = TACZGunPropertyResolver.resolveHeatRpmModifier(itemStack, gun, data)
            data.getShootIntervalMs(fireMode, rpmModifiers, heatRpmMultiplier)
        }
        return (coolDown - 5).coerceAtLeast(0L)
    }

    fun getLastShootTimestamp(): Long {
        return dataHolder.lastShootTimestamp + dataHolder.baseTimestamp
    }

    fun getCurrentTimestamp(): Long = LegacyGunClock.actionNowMillis(shooter.world)

    fun getRealSystemTimestamp(): Long = System.currentTimeMillis()

    fun adjustShootInterval(alpha: Long) {
        // 无上一发时不把偏移写进未初始化字段；-1 可能恰是合法时间戳，必须靠显式计数判断。
        if (dataHolder.timedShotCount > 0) {
            dataHolder.shootTimestamp += alpha
        }
    }

    fun adjustReloadTime(alpha: Long) {
        dataHolder.reloadTimestamp -= alpha
    }

    fun adjustBoltTime(alpha: Long) {
        dataHolder.boltTimestamp -= alpha
    }

    fun getAimingProgress(): Float = dataHolder.aimingProgress

    fun getChargeProgress(): Float = dataHolder.chargeProgress

    fun hasChargeData(): Boolean = chargeData() != null

    fun getMaxCharge(): Float = chargeData()?.maxCharge ?: 0f

    fun getFireThreshold(): Float = chargeData()?.fireThreshold ?: 0f

    fun getChargeRatio(): Float {
        val maxCharge = getMaxCharge()
        return if (maxCharge > 0f) (getChargeProgress() / maxCharge).coerceIn(0f, 1f) else 0f
    }

    private fun chargeData(): ChargeData? =
        iGun?.let { gun -> gunData?.chargeData?.get(gun.getFireMode(itemStack)) }

    fun getReloadStateType(): Int = dataHolder.reloadStateType.ordinal

    fun getFireMode(): Int = (iGun?.getFireMode(itemStack) ?: FireMode.UNKNOWN).ordinal

    // =====================================================================
    // 换弹时间
    // =====================================================================

    fun getReloadTime(): Long {
        if (dataHolder.reloadTimestamp == -1L) return 0L
        return getCurrentTimestamp() - dataHolder.reloadTimestamp
    }

    // =====================================================================
    // 拉栓时间
    // =====================================================================

    fun getBoltTime(): Long {
        if (!dataHolder.isBolting) return 0L
        // 审计 §16：boltTimestamp 是 tick 时基；墙钟差值会让 defaultTickBolt 瞬间完成拉栓。
        return com.tacz.legacy.common.foundation.LegacyGunClock.serverNowMillis(shooter.world) - dataHolder.boltTimestamp
    }

    // =====================================================================
    // 脚本数据缓存
    // =====================================================================

    fun cacheScriptData(luaValue: LuaValue) {
        dataHolder.scriptData = luaValue
    }

    fun getCachedProperty(id: String): LuaValue =
        LegacyGunPropertyModification.cachedValue(dataHolder, itemStack, id)

    internal fun modifyCachedProperty(gunData: GunCombatData, id: String, original: Number): Number =
        LegacyGunPropertyModification.modifyCached(this, dataHolder, itemStack, gunData, id, original)

    fun getCachedScriptData(): LuaValue {
        return dataHolder.scriptData as? LuaValue ?: LuaValue.NIL
    }

    // =====================================================================
    // 安全 NBT / 实体访问（API-04，对齐上游 ModernKineticGunScriptAPI#getNbt/#getEntityUtil）
    // =====================================================================

    /**
     * 当前枪械物品的 NBT 访问器。缺 tag 时创建并挂到物品上，保证脚本写入可持久化。
     * 返回包装只暴露基本类型读写，不交出原始 [NBTTagCompound]。
     */
    fun getNbt(): LuaNbtAccessor {
        val existing = itemStack.tagCompound
        if (existing == null) {
            val created = NBTTagCompound()
            itemStack.tagCompound = created
            return LuaNbtAccessor(created).also {
                nbtUtil = it
                nbtUtilSourceTag = created
            }
        }
        val cached = nbtUtil
        if (cached != null && nbtUtilSourceTag === existing) {
            return cached
        }
        return LuaNbtAccessor(existing).also {
            nbtUtil = it
            nbtUtilSourceTag = existing
        }
    }

    /**
     * 当前开枪实体的受限工具包装（发消息 / 血量 / 通用伤害 / 文本组件）。
     * 同一 API 实例内按实体身份缓存，换射手后自动重建。
     */
    fun getEntityUtil(): LuaEntityAccessor {
        val cached = entityAccessor
        if (cached != null && entityAccessorShooter === shooter) {
            return cached
        }
        entityAccessorShooter = shooter
        return LuaEntityAccessor(shooter).also { entityAccessor = it }
    }

    fun getScriptParams(): LuaTable {
        return scriptParamTable ?: LuaTable()
    }

    // =====================================================================
    // 异步任务
    // =====================================================================

    fun safeAsyncTask(value: LuaValue, delayMs: Long, periodMs: Long, cycles: Int) {
        val func = value.checkfunction()
        // G3（对齐上游 1.2.0 GunScriptGuard，施工图 GP-A）：延迟回调的异常隔离+持枪身份重查。
        // 旧实现把 func.call().checkboolean() 直接交给调度器——脚本 LuaError 或非 boolean
        // 返回值会传播进服务端 tick 崩服；死亡/换枪/离线后回调仍对失效上下文执行。
        // 现在：身份失效（死亡/换枪/空物品）或回调异常 → 记一次日志并终止该任务。
        BurstFireTaskScheduler.addCycleTask(
            BooleanSupplier {
                if (shooter.isDead || shooter.heldItemMainhand !== itemStack || itemStack.isEmpty) {
                    return@BooleanSupplier false
                }
                try {
                    func.call().checkboolean()
                } catch (throwable: Throwable) {
                    com.tacz.legacy.TACZLegacy.logger.warn(
                        "Async lua task aborted ({}: {})",
                        throwable.javaClass.simpleName, throwable.message
                    )
                    false
                }
            },
            delayMs, periodMs, cycles,
        )
    }

    // =====================================================================
    // 过热系统
    // =====================================================================

    fun handleShootHeat() {
        val data = gunData ?: return
        if (!data.hasHeatData) return
        val gun = iGun ?: return
        val newHeat = (gun.getHeatAmount(itemStack) + data.heatPerShot).coerceAtMost(data.heatMax)
        gun.setHeatAmount(itemStack, newHeat)
        if (newHeat >= data.heatMax) {
            gun.setOverheatLocked(itemStack, true)
        }
    }

    fun setHeatAmount(amount: Float) {
        iGun?.setHeatAmount(itemStack, amount)
    }

    fun getHeatAmount(): Float = iGun?.getHeatAmount(itemStack) ?: 0f

    fun hasHeatData(): Boolean = gunData?.hasHeatData == true

    private fun heatData(): GunCombatData? = gunData?.takeIf { it.hasHeatData }

    fun getHeatMinRpm(): Float = heatData()?.heatMinRpmModifier ?: 0f
    fun getHeatMaxRpm(): Float = heatData()?.heatMaxRpmModifier ?: 0f
    fun getHeatMinInaccuracy(): Float = heatData()?.heatMinInaccuracy ?: 0f
    fun getHeatMaxInaccuracy(): Float = heatData()?.heatMaxInaccuracy ?: 0f

    fun getHeatMax(): Float = heatData()?.heatMax ?: 0f
    fun getHeatPerShot(): Float = heatData()?.heatPerShot ?: 0f

    fun isOverheatLocked(): Boolean = iGun?.isOverheatLocked(itemStack) == true

    fun setOverheatLocked(locked: Boolean) {
        iGun?.setOverheatLocked(itemStack, locked)
    }

    fun getOverheatTime(): Long = heatData()?.heatOverHeatTimeMs ?: 0L
    fun getCoolingDelay(): Long = heatData()?.heatCoolingDelayMs ?: 0L

    fun calcHeatReduction(heatTimestamp: Long): Float {
        val data = gunData ?: return 0f
        if (!data.hasHeatData) return 0f
        // 审计 §16：heatTimestamp 是 tick 时基，必须同时基取 now（墙钟差值会让冷却量爆炸）。
        return ((com.tacz.legacy.common.foundation.LegacyGunClock.serverNowMillis(shooter.world) - heatTimestamp).toFloat() / 10000f) * data.heatCoolingMultiplier
    }

    // =====================================================================
    // Bolt
    // =====================================================================

    fun getBoltByInt(): Int {
        return when (gunData?.boltType) {
            BoltType.MANUAL_ACTION -> 1
            BoltType.CLOSED_BOLT -> 2
            BoltType.OPEN_BOLT -> 3
            else -> 0
        }
    }

    fun getBolt(): String = (gunData?.boltType ?: BoltType.OPEN_BOLT).name

    // =====================================================================
    // 配件
    // =====================================================================

    fun getAttachment(type: String): String {
        val gun = iGun ?: return DefaultAssets.EMPTY_AMMO_ID.toString()
        val attachmentType = runCatching { AttachmentType.valueOf(type.uppercase()) }.getOrNull()
            ?: return DefaultAssets.EMPTY_AMMO_ID.toString()
        return gun.getAttachmentId(itemStack, attachmentType).toString()
    }

    // =====================================================================
    // 内部工具
    // =====================================================================

    private fun nextBulletIsTracer(tracerCountInterval: Int): Boolean {
        dataHolder.shootCount++
        if (tracerCountInterval == -1) return false
        return dataHolder.shootCount % (tracerCountInterval + 1) == 0
    }

    companion object {
        fun resolveScript(gunData: GunCombatData): LuaTable? {
            val scriptId = gunData.scriptId ?: return null
            return TACZDataScriptManager.getScript(scriptId)
        }

        fun checkFunction(table: LuaTable, name: String): LuaFunction? {
            val value = table.get(name)
            if (value.isfunction()) return value as LuaFunction
            if (value.isnil()) return null
            throw org.luaj.vm2.LuaError("bad argument: function or nil expected, got ${value.typename()}")
        }

        fun create(
            shooter: EntityLivingBase,
            dataHolder: ShooterDataHolder,
            gunItem: ItemStack,
            pitch: Supplier<Float>? = null,
            yaw: Supplier<Float>? = null,
        ): TACZGunScriptAPI {
            val api = TACZGunScriptAPI()
            api.shooter = shooter
            api.dataHolder = dataHolder
            api.itemStack = gunItem
            api.pitchSupplier = pitch
            api.yawSupplier = yaw
            api.initGunItem()
            return api
        }
    }
}

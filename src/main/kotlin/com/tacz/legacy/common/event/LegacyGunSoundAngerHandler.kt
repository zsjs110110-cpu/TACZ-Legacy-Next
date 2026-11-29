package com.tacz.legacy.common.event

import com.tacz.legacy.api.event.GunFireEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunSoundRouting
import net.minecraft.entity.EntityLiving
import net.minecraft.entity.monster.EntityEnderman
import net.minecraft.entity.monster.EntityIronGolem
import net.minecraft.entity.monster.EntityPigZombie
import net.minecraft.entity.monster.EntityPolarBear
import net.minecraft.entity.monster.IMob
import net.minecraft.entity.passive.EntityLlama
import net.minecraft.entity.passive.EntityTameable
import net.minecraft.entity.passive.EntityWolf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraftforge.common.util.FakePlayer
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 枪声仇恨。对齐上游 1.2.0 `event/GunSoundAngerEvent`：
 * - 仅在服务端、真实非创造非旁观玩家开火时生效；
 * - 装消音器豁免；配置 `EnableGunSoundAnger` 关闭时豁免；
 * - 中立生物在 neutral 半径内、敌对生物在 hostile 半径内被激怒，半径按 fire_multiplier 缩放并 cap 到上限；
 * - 中立生物等价 `setLastHurtByMob` → 1.12 `setRevengeTarget`，敌对生物 → `setAttackTarget`。
 *
 * 1.12 没有 `NeutralMob` 接口（A 类平台适配），中立判定用可列举个例：
 * 狼/北极熊/羊驼/铁傀儡/末影人/僵尸猪人。
 */
public object LegacyGunSoundAngerHandler {
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public fun onGunFire(event: GunFireEvent) {
        val shooter = event.shooter
        val serverSide = event.logicalSide == Side.SERVER
        val serverPlayer = shooter is EntityPlayerMP
        if (shouldSkipGunSoundAnger(
                cancelled = event.isCanceled,
                enabled = LegacyConfigManager.server.enableGunSoundAnger,
                serverSide = serverSide,
                serverPlayer = serverPlayer,
                fakePlayer = shooter is FakePlayer,
                creative = serverPlayer && shooter.isCreative,
                spectator = serverPlayer && shooter.isSpectator,
                hasSilencer = TACZGunSoundRouting.hasSilencer(event.gunItemStack),
            )
        ) {
            return
        }
        val player = shooter as EntityPlayerMP
        val gunItem = event.gunItemStack
        val iGun = gunItem.item as? IGun ?: return
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(gunItem)) ?: return

        val multiplier = gunData.fireSoundMultiplier
        val maxRadius = LegacyConfigManager.server.maxGunSoundMobAngerDistance
        val neutralRadius = getCappedRadius(LegacyConfigManager.server.gunSoundNeutralMobAngerDistance, multiplier, maxRadius)
        val hostileRadius = getCappedRadius(LegacyConfigManager.server.gunSoundHostileMobAngerDistance, multiplier, maxRadius)
        if (neutralRadius <= 0 && hostileRadius <= 0) {
            return
        }
        angerMobs(player, neutralRadius, hostileRadius)
    }

    /** 纯门禁（单测直接驱动）。 */
    @JvmStatic
    public fun shouldSkipGunSoundAnger(
        cancelled: Boolean,
        enabled: Boolean,
        serverSide: Boolean,
        serverPlayer: Boolean,
        fakePlayer: Boolean,
        creative: Boolean,
        spectator: Boolean,
        hasSilencer: Boolean,
    ): Boolean = cancelled || !enabled || !serverSide || !serverPlayer || fakePlayer || creative || spectator || hasSilencer

    /** 对齐上游 getCappedRadius：round(base * multiplier)，再按配置上限截断。 */
    @JvmStatic
    public fun getCappedRadius(baseRadius: Int, multiplier: Float, maxRadius: Int): Int {
        if (baseRadius <= 0 || multiplier <= 0f) {
            return 0
        }
        return min((baseRadius * multiplier).roundToInt(), maxRadius)
    }

    private fun angerMobs(player: EntityPlayerMP, neutralRadius: Int, hostileRadius: Int) {
        val searchRadius = max(neutralRadius, hostileRadius)
        val neutralRadiusSqr = (neutralRadius * neutralRadius).toDouble()
        val hostileRadiusSqr = (hostileRadius * hostileRadius).toDouble()
        val mobs = player.world.getEntitiesWithinAABB(
            EntityLiving::class.java,
            player.entityBoundingBox.grow(searchRadius.toDouble()),
        )
        for (mob in mobs) {
            if (!shouldAnger(player, mob, neutralRadiusSqr, hostileRadiusSqr)) {
                continue
            }
            if (isNeutral(mob)) {
                mob.setRevengeTarget(player)
            } else {
                mob.setAttackTarget(player)
            }
        }
    }

    private fun shouldAnger(
        player: EntityPlayerMP,
        mob: EntityLiving,
        neutralRadiusSqr: Double,
        hostileRadiusSqr: Double,
    ): Boolean {
        if (!mob.isEntityAlive || mob.attackTarget != null) {
            return false
        }
        if (mob.isOnSameTeam(player) || !mob.canAttackClass(player.javaClass)) {
            return false
        }
        if (isNeutral(mob)) {
            if (mob is EntityTameable && mob.isTamed) {
                return false
            }
            if (mob is EntityIronGolem && mob.isPlayerCreated) {
                return false
            }
            return mob.getDistanceSq(player) <= neutralRadiusSqr
        }
        return mob is IMob && mob.getDistanceSq(player) <= hostileRadiusSqr
    }

    /** 1.12 无 NeutralMob 接口，按可列举的中立生物 + 可驯服/有主接口判定。 */
    private fun isNeutral(mob: EntityLiving): Boolean =
        mob is EntityWolf ||
            mob is EntityPolarBear ||
            mob is EntityLlama ||
            mob is EntityIronGolem ||
            mob is EntityEnderman ||
            mob is EntityPigZombie ||
            mob is EntityTameable ||
            mob is net.minecraft.entity.IEntityOwnable
}

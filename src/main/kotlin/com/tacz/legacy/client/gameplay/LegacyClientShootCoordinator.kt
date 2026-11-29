package com.tacz.legacy.client.gameplay

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.entity.ShootResult
import com.tacz.legacy.api.event.GunFireEvent
import com.tacz.legacy.api.event.GunFirePostEvent
import com.tacz.legacy.api.event.GunShootEvent
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.api.modifier.Modifier
import com.tacz.legacy.client.animation.statemachine.GunAnimationConstant
import com.tacz.legacy.client.event.FirstPersonRenderGunEvent
import com.tacz.legacy.client.event.TACZCameraRecoilHandler
import com.tacz.legacy.client.particle.LegacyMuzzleParticles
import com.tacz.legacy.client.resource.GunDisplayInstance
import com.tacz.legacy.client.sound.TACZClientGunSoundCoordinator
import com.tacz.legacy.common.foundation.FocusedSmokeRuntime
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerShoot
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunSoundRouting
import com.tacz.legacy.common.resource.TACZGunPropertyResolver
import com.tacz.legacy.sound.SoundManager
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.item.ItemStack
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.relauncher.Side

/**
 * 客户端射击请求协调器。
 *
 * 对齐上游 LocalPlayerShoot：客户端只负责本地门禁、冷却预测、动画与发包，
 * 不在本地真实执行 operator.shoot() 来修改弹药/膛内状态。
 *
 * 点射模式 (BURST) 使用定时调度器在客户端播放连续动画/音效，
 * 与上游 doShoot + scheduleAtFixedRate 行为一致。
 */
internal object LegacyClientShootCoordinator {
    private var clientShootTimestampMs: Long = -1L
    private var clientLastShootTimestampMs: Long = -1L

    private class BurstState(
        val stack: ItemStack,
        val iGun: IGun,
        val gunData: GunCombatData,
        val display: GunDisplayInstance?,
        val periodMs: Long,
        val maxCount: Int,
        val useSilence: Boolean,
        var played: Int,
        var nextDueMs: Long,
    )

    private var burst: BurstState? = null

    internal fun resetTiming() {
        clientShootTimestampMs = -1L
        clientLastShootTimestampMs = -1L
        cancelActiveBurst()
    }

    private fun cancelActiveBurst() {
        burst = null
    }

    /**
     * 点射后续轮次改由客户端 tick 驱动（施工图 S0.1）：暂停时不推进，
     * 恢复后也不补播暂停期间"遗漏"的轮次（上游 GunTime 语义）。
     */
    @SubscribeEvent
    public fun onClientTick(event: TickEvent.ClientTickEvent) {
        if (event.phase != TickEvent.Phase.END) {
            return
        }
        val mc = Minecraft.getMinecraft()
        if (mc.isGamePaused) {
            return
        }
        val state = burst ?: return
        val now = com.tacz.legacy.common.foundation.LegacyGunClock.clientNowMillis()
        if (now < state.nextDueMs) {
            return
        }
        val player = mc.player
        if (player == null || player.isDead || state.played >= state.maxCount ||
            player.heldItemMainhand.item !== state.stack.item
        ) {
            burst = null
            return
        }
        if (state.gunData.hasHeatData && state.iGun.isOverheatLocked(state.stack)) {
            burst = null
            return
        }
        state.played++
        state.nextDueMs = now + state.periodMs
        val fireEvent = GunFireEvent(player, state.stack, Side.CLIENT)
        if (!MinecraftForge.EVENT_BUS.post(fireEvent)) {
            val animationTriggered = LegacyClientGunAnimationDriver.triggerIfInitialized(state.stack, GunAnimationConstant.INPUT_SHOOT)
            logFocusedSmokeShootTrigger(
                gunId = state.iGun.getGunId(state.stack).toString(),
                display = state.display,
                animationTriggered = animationTriggered,
                phase = "burst",
            )
            TACZClientGunSoundCoordinator.stopPlayGunSound(state.display, SoundManager.INSPECT_SOUND)
            if (state.useSilence) {
                TACZClientGunSoundCoordinator.playSilenceSound(player, state.display, state.gunData)
            } else {
                TACZClientGunSoundCoordinator.playShootSound(player, state.display, state.gunData)
            }
            FirstPersonRenderGunEvent.onShoot()
            LegacyMuzzleParticles.onShoot(player, state.stack)
            TACZCameraRecoilHandler.onLocalGunFire(player, state.stack)
            // INPUT-06：本地预测成功后的通知事件（与服务端 S2C Post 契约互斥，见 Handler 去重）
            MinecraftForge.EVENT_BUS.post(GunFirePostEvent(player, state.stack, Side.CLIENT))
        }
    }

    /**
     * 脚本通过 adjustClientShootInterval 调整射击冷却时间戳。
     * 正值表示推迟下次射击 (增加冷却)，负值表示提前 (减少冷却)。
     */
    @JvmStatic
    public fun adjustClientShootTimestamp(alpha: Long) {
        if (clientShootTimestampMs > 0L) {
            clientShootTimestampMs += alpha
        }
    }

    /**
     * 返回客户端上一次射击的绝对系统时间戳（毫秒），用于状态机脚本。
     * 对应上游 LocalPlayerDataHolder.clientLastShootTimestamp。
     */
    @JvmStatic
    public fun getClientLastShootTimestampMs(): Long = clientLastShootTimestampMs

    internal fun attemptShoot(
        player: EntityPlayerSP,
        operator: IGunOperator,
        pitch: Float = player.rotationPitch,
        yaw: Float = player.rotationYaw,
        triggerAnimation: Boolean = true,
        chargeProgress: Float = 0f,
    ): ShootResult {
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return ShootResult.NOT_GUN
        val gunId = iGun.getGunId(stack)
        val gunData = GunDataAccessor.getGunData(gunId) ?: return ShootResult.ID_NOT_EXIST
        val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)

        val coolDown = getClientShootCoolDown(stack, iGun, gunData)
        if (coolDown > 0L) return ShootResult.COOL_DOWN
        if (operator.getSynReloadState().stateType.isReloading()) return ShootResult.IS_RELOADING
        if (operator.getSynDrawCoolDown() != 0L) return ShootResult.IS_DRAWING
        if (operator.getSynIsBolting()) return ShootResult.IS_BOLTING
        if (operator.getSynMeleeCoolDown() != 0L) return ShootResult.IS_MELEE

        val boltType = gunData.boltType
        val useInventoryAmmo = iGun.useInventoryAmmo(stack)
        val hasAmmoInBarrel = iGun.hasBulletInBarrel(stack) && boltType != BoltType.OPEN_BOLT
        val hasInventoryAmmo = iGun.hasInventoryAmmo(player, stack, operator.needCheckAmmo()) || hasAmmoInBarrel
        val ammoCount = iGun.getCurrentAmmoCount(stack) + (if (hasAmmoInBarrel) 1 else 0)
        val noAmmo = (useInventoryAmmo && !hasInventoryAmmo) || (!useInventoryAmmo && ammoCount < 1)
        if (noAmmo) {
            TACZClientGunSoundCoordinator.playDryFireSound(player, display)
            return ShootResult.NO_AMMO
        }
        if (gunData.hasHeatData && iGun.isOverheatLocked(stack)) {
            TACZClientGunSoundCoordinator.playDryFireSound(player, display)
            return ShootResult.OVERHEATED
        }
        if (boltType == BoltType.MANUAL_ACTION && !hasAmmoInBarrel) return ShootResult.NEED_BOLT
        if (operator.getSynSprintTime() > 0f) return ShootResult.IS_SPRINTING

        val shootEvent = GunShootEvent(player, stack, Side.CLIENT)
        if (MinecraftForge.EVENT_BUS.post(shootEvent)) return ShootResult.FORGE_EVENT_CANCEL

        val now = com.tacz.legacy.common.foundation.LegacyGunClock.clientNowMillis()
        val relativeTimestamp = now - operator.getDataHolder().baseTimestamp
        val holder = operator.getDataHolder()
        holder.lastShootTimestamp = holder.shootTimestamp
        holder.shootTimestamp = relativeTimestamp
        holder.timedShotCount++
        clientLastShootTimestampMs = clientShootTimestampMs
        clientShootTimestampMs = now

        TACZNetworkHandler.sendToServer(ClientMessagePlayerShoot(pitch, yaw, relativeTimestamp, chargeProgress))
        val fireEvent = GunFireEvent(player, stack, Side.CLIENT)
        val fireAccepted = !MinecraftForge.EVENT_BUS.post(fireEvent)
        if (fireAccepted) {
            var animationTriggered = false
            if (triggerAnimation) {
                animationTriggered = LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_SHOOT)
            }
            logFocusedSmokeShootTrigger(gunId.toString(), display, animationTriggered, phase = "attempt")
            TACZClientGunSoundCoordinator.stopPlayGunSound(display, SoundManager.INSPECT_SOUND)
            if (TACZGunSoundRouting.resolveNearbyFireSoundProfile(stack).useSilenceSound) {
                TACZClientGunSoundCoordinator.playSilenceSound(player, display, gunData)
            } else {
                TACZClientGunSoundCoordinator.playShootSound(player, display, gunData)
            }
            // Record shoot timestamp for procedural recoil/sway animation
            FirstPersonRenderGunEvent.onShoot()
            LegacyMuzzleParticles.onShoot(player, stack)
            TACZCameraRecoilHandler.onLocalGunFire(player, stack)
            // INPUT-06：本机预测 Post（上游 LocalPlayerShoot 在本地效果后发布 CLIENT 侧 Post）
            MinecraftForge.EVENT_BUS.post(GunFirePostEvent(player, stack, Side.CLIENT))
        }

        // 点射模式：调度后续动画/音效
        val fireMode = iGun.getFireMode(stack)
        if (fireMode == FireMode.BURST && gunData.burstCount > 1) {
            scheduleBurstFollowUp(player, stack, iGun, gunData, display)
        }

        return ShootResult.SUCCESS
    }

    /**
     * 点射模式客户端后续动画/声音调度。
     * 与上游 doShoot 的 count>0 轮次语义一致，但节拍改走暂停感知 tick 队列（S0.1）。
     * 服务端通过 BurstFireTaskScheduler 执行实际子弹生成，这里只补播客户端动画与声音。
     */
    private fun scheduleBurstFollowUp(
        player: EntityPlayerSP,
        stack: ItemStack,
        iGun: IGun,
        gunData: GunCombatData,
        display: GunDisplayInstance?,
    ) {
        cancelActiveBurst()
        val period = gunData.getBurstShootIntervalMs().coerceAtLeast(1L)
        // INPUT-04：实际 burst 数 = min(可用弹药, burstCount)；背包直供/弹膛规则与上游 doShoot 一致。
        val consumeAmmo = IGunOperator.fromLivingEntity(player).consumesAmmoOrNot()
        val hasBarrel = iGun.hasBulletInBarrel(stack) && gunData.boltType != BoltType.OPEN_BOLT
        val ammoCount = if (!consumeAmmo) {
            Int.MAX_VALUE
        } else if (iGun.useInventoryAmmo(stack)) {
            com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport.countInventoryAmmo(player, stack) +
                (if (hasBarrel) 1 else 0)
        } else {
            iGun.getCurrentAmmoCount(stack) + (if (hasBarrel) 1 else 0)
        }
        val maxCount = minOf(ammoCount, gunData.burstCount.coerceAtLeast(1)).coerceAtLeast(1)
        val useSilence = TACZGunSoundRouting.resolveNearbyFireSoundProfile(stack).useSilenceSound
        burst = BurstState(
            stack = stack,
            iGun = iGun,
            gunData = gunData,
            display = display,
            periodMs = period,
            maxCount = maxCount,
            useSilence = useSilence,
            played = 1, // first shot already played
            nextDueMs = com.tacz.legacy.common.foundation.LegacyGunClock.clientNowMillis() + period,
        )
    }

    private fun getClientShootCoolDown(stack: ItemStack, iGun: IGun, gunData: GunCombatData): Long {
        if (clientShootTimestampMs < 0L) return 0L
        val fireMode = iGun.getFireMode(stack)
        val interval = if (fireMode == FireMode.BURST) {
            (gunData.burstMinInterval * 1000f).toLong()
        } else {
            // 兼容层 ③ C1-3：客户端冷却预测接入配件 rpm modifier 与 heat 射速倍率，与服务端保持一致。
            // 顺序对齐上游 GunData:302-312 —— heat 在 clamp(1,1200) 之后相乘（审计 B3-15）。
            val rpmModifiers = TACZGunPropertyResolver.collectGunNumericModifiers(stack, iGun, "rpm")
            val heatRpmMultiplier = TACZGunPropertyResolver.resolveHeatRpmModifier(stack, iGun, gunData)
            gunData.getShootIntervalMs(fireMode, rpmModifiers, heatRpmMultiplier)
        }
        var coolDown = interval - (com.tacz.legacy.common.foundation.LegacyGunClock.clientNowMillis() - clientShootTimestampMs)
        coolDown -= 5L
        return if (coolDown < 0L) 0L else coolDown
    }

    private fun logFocusedSmokeShootTrigger(
        gunId: String,
        display: GunDisplayInstance?,
        animationTriggered: Boolean,
        phase: String,
    ) {
        if (!FocusedSmokeRuntime.enabled) {
            return
        }
        val stateMachine = display?.animationStateMachine
        com.tacz.legacy.TACZLegacy.logger.info(
            "[FocusedSmoke] SHOOT_ANIMATION_TRIGGER gun={} phase={} triggered={} displayPresent={} smInitialized={}",
            gunId,
            phase,
            animationTriggered,
            display != null,
            stateMachine?.isInitialized ?: false,
        )
    }
}
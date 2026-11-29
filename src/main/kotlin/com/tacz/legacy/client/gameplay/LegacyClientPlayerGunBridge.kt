package com.tacz.legacy.client.gameplay

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.entity.ShootResult
import com.tacz.legacy.api.client.other.KeepingItemRenderer
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.animation.statemachine.GunAnimationConstant
import com.tacz.legacy.client.gui.GunRefitScreen
import com.tacz.legacy.client.input.LegacyInputExtraCheck
import com.tacz.legacy.client.input.LegacyKeyBindings
import com.tacz.legacy.client.sound.TACZClientGunSoundCoordinator
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.foundation.FocusedSmokeRuntime
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerAim
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerBolt
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerDraw
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerFireSelect
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerMelee
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerReload
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerShoot
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerUnloadGun
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerZoom
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.config.InteractKeyConfigRead
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.entity.EntityList
import net.minecraft.item.ItemStack
import net.minecraft.network.play.client.CPacketEntityAction
import net.minecraft.util.EnumActionResult
import net.minecraft.util.EnumHand
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.text.TextComponentTranslation

internal object LegacyClientPlayerGunBridge {
    private var lastHeldGunSignature: String? = null
    private var lastHeldGunStack: ItemStack? = null
    private var lastShootSuccess: Boolean = false
    private var lastShootKeyDown: Boolean = false
    private var lastSprinting: Boolean = false
    /** INPUT-09：主动卸弹发包后的本地锁（对齐上游 250ms clientUnloadTimestamp）。 */
    private var unloadTimestampMs: Long = -1L

    internal fun onClientTick(): Unit {
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: run {
            resetTransientState()
            return
        }
        val world = mc.world ?: run {
            resetTransientState()
            return
        }
        val operator = IGunOperator.fromLivingEntity(player)

        syncHeldGun(player, operator)
        processRefitInput(mc, player)

        val inGame = LegacyInputExtraCheck.isInGame() && !player.isSpectator
        if (!inGame) {
            lastShootSuccess = false
            lastShootKeyDown = false
            lastSprinting = false
            if (FocusedSmokeRuntime.isForcedAimActive && IGun.mainHandHoldGun(player)) {
                setAimState(operator, true)
            } else if (operator.getSynIsAiming()) {
                setAimState(operator, false)
            }
            operator.tick()
            return
        }

        processSprintReloadCancel(player, operator)
        processAimInput(player, operator)
        processReloadInput(player, operator)
        processUnloadInput(player, operator)
        processFireSelectInput(player, operator)
        processInspectInput(player, operator)
        processZoomAndMeleeInput(player, operator)
        processInteractInput(mc, player)
        processShootInput(player, operator)
        processAutoReload(player, operator)
        tickClientAutoBolt(player, operator)
        operator.tick()
        LegacyClientGunAnimationDriver.tickLoopAnimation(player)
    }

    private fun syncHeldGun(player: EntityPlayerSP, operator: IGunOperator): Unit {
        if (!IGun.mainHandHoldGun(player)) {
            if (lastHeldGunSignature != null) {
                lastHeldGunStack?.let(::beginPutAwayAndKeep)
                operator.initialData()
                operator.getDataHolder().currentGunItem = null
                LegacyClientShootCoordinator.resetTiming()
                lastHeldGunSignature = null
                lastHeldGunStack = null
            }
            return
        }
        val mainHand = player.heldItemMainhand
        val iGun = mainHand.item as? IGun ?: return
        val signature = buildString {
            append(player.inventory.currentItem)
            append('|')
            append(iGun.getGunId(mainHand))
        }
        val holder = operator.getDataHolder()
        if (signature != lastHeldGunSignature || holder.currentGunItem == null) {
            holder.autoReloadSuppressed = false
            unloadTimestampMs = -1L
            lastHeldGunStack?.let(::beginPutAwayAndKeep)
            operator.draw { player.heldItemMainhand }
            TACZNetworkHandler.sendToServer(ClientMessagePlayerDraw())
            LegacyClientGunAnimationDriver.triggerIfInitialized(mainHand, GunAnimationConstant.INPUT_DRAW)
            val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(mainHand)
            TACZClientGunSoundCoordinator.playDrawSound(player, display)
            LegacyClientShootCoordinator.resetTiming()
            lastHeldGunSignature = signature
        }
        lastHeldGunStack = mainHand.copy()
    }

    private fun processSprintReloadCancel(player: EntityPlayerSP, operator: IGunOperator): Unit {
        // INPUT-07：对齐上游 LocalPlayerSprint#getProcessedSprintStatus——
        // ADS 或换弹中（finishing 除外）直接拒绝冲刺，而不是让 RUN 动画跑 3 tick 后再取消换弹。
        val reloadState = operator.getSynReloadState().stateType
        val blockSprint = operator.getSynIsAiming() || (reloadState.isReloading() && !reloadState.isReloadFinishing())
        if (player.isSprinting && blockSprint) {
            player.setSprinting(false)
            Minecraft.getMinecraft().connection?.sendPacket(
                CPacketEntityAction(player, CPacketEntityAction.Action.STOP_SPRINTING),
            )
        }
        lastSprinting = player.isSprinting
    }

    private fun processAimInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        // INPUT-09：卸弹 pending 窗口内不接受 aim 状态变化
        if (isUnloadPending()) {
            return
        }
        if (!IGun.mainHandHoldGun(player)) {
            if (operator.getSynIsAiming()) {
                setAimState(operator, false)
            }
            return
        }
        if (FocusedSmokeRuntime.isForcedAimActive) {
            setAimState(operator, true)
            return
        }
        if (LegacyConfigManager.client.holdToAim) {
            val shouldAim = LegacyKeyBindings.AIM.isKeyDown
            if (operator.getSynIsAiming() != shouldAim) {
                setAimState(operator, shouldAim)
            }
            return
        }
        while (LegacyKeyBindings.AIM.isPressed) {
            setAimState(operator, !operator.getSynIsAiming())
        }
    }

    private fun processReloadInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        // 1.12 的 KeyBinding 没有修饰键：ALT+R 会同时触发原版 R 键。ALT 按住时把 R 的按下队列排空，
        // 交给 S0 修饰键框架的 unload 边沿处理，避免一次按键同时卸弹和换弹。
        val altDown = com.tacz.legacy.client.input.LegacyModifiedKeys.isAltDown()
        while (LegacyKeyBindings.RELOAD.isPressed) {
            if (altDown) {
                continue
            }
            val stack = player.heldItemMainhand
            val iGun = stack.item as? IGun ?: continue
            if (iGun.useInventoryAmmo(stack)) {
                continue
            }
            requestReload(operator)
        }
    }

    private fun requestReload(operator: IGunOperator) {
        if (operator.getDataHolder().isCharging || operator.getSynShootCoolDown() != 0L ||
            operator.getSynReloadState().isReloading() || operator.getSynDrawCoolDown() != 0L ||
            operator.getSynIsBolting()) return
        TACZNetworkHandler.sendToServer(ClientMessagePlayerReload())
    }

    internal fun onReloadAccepted(player: EntityPlayerSP, serverStack: ItemStack) {
        val stack = player.heldItemMainhand
        val gun = IGun.getIGunOrNull(stack) ?: return
        val serverGun = IGun.getIGunOrNull(serverStack) ?: return
        if (gun.getGunId(stack) != serverGun.getGunId(serverStack)) return
        val operator = IGunOperator.fromLivingEntity(player)
        if (!operator.getSynReloadState().isReloading()) return
        operator.getDataHolder().autoReloadSuppressed = false
        val gunData = GunDataAccessor.getGunData(gun.getGunId(stack))
        val empty = if (gunData != null && gunData.boltType != BoltType.OPEN_BOLT) {
            !serverGun.hasBulletInBarrel(serverStack)
        } else {
            serverGun.getCurrentAmmoCount(serverStack) <= 0
        }
        LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_RELOAD)
        TACZClientGunSoundCoordinator.playReloadSound(
            player, LegacyClientGunAnimationDriver.resolveDisplayInstance(stack), empty,
        )
    }

    /** 施工图 S2.2：ALT+R 主动卸弹。门禁对齐上游 LocalPlayerUnload.isLocalIdle/isSyncIdle。 */
    private fun processUnloadInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        if (!com.tacz.legacy.client.input.LegacyModifiedKeys.consumePressed("unload")) {
            return
        }
        if (Minecraft.getMinecraft().currentScreen != null) {
            return
        }
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return
        val gunId = iGun.getGunId(stack)
        val gunData = GunDataAccessor.getGunData(gunId) ?: return
        val data = operator.getDataHolder()
        if (operator.getSynReloadState().stateType.isReloading() ||
            operator.getSynIsBolting() ||
            operator.getSynShootCoolDown() != 0L ||
            operator.getSynDrawCoolDown() != 0L ||
            operator.getSynMeleeCoolDown() != 0L ||
            operator.getSynSprintTime() > 0f ||
            player.isSprinting ||
            operator.getSynIsAiming() ||
            operator.getSynAimingProgress() > 0f ||
            data.chargeProgress > 0f
        ) {
            return
        }
        val hasUnloadScript =
            com.tacz.legacy.common.entity.shooter.GunScriptHooks.find(gunData, "unload_ammo") != null
        if (!gunData.canUnloadAmmo(hasUnloadScript) || iGun.useInventoryAmmo(stack)) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.unload.unsupported"), true)
            return
        }
        val hasBarrel = gunData.boltType != BoltType.OPEN_BOLT && iGun.hasBulletInBarrel(stack)
        if (iGun.getCurrentAmmoCount(stack) <= 0 && !hasBarrel) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.unload.no_ammo"), true)
            return
        }
        // 与上游 LocalPlayerUnload 一致：抑制自动换弹、清空蓄力、打断枪声、播放检视收枪动画后发包。
        data.autoReloadSuppressed = true
        data.chargeProgress = 0f
        TACZClientGunSoundCoordinator.stopPlayGunSound()
        LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_INSPECT_BREAK_OUT)
        TACZNetworkHandler.sendToServer(ClientMessagePlayerUnloadGun(player.inventory.currentItem, gunId))
        // INPUT-09：发包后 250ms 内锁住 aim/shoot，避免卸弹通知未回时先播本地效果再被服务器纠正。
        unloadTimestampMs = com.tacz.legacy.common.foundation.LegacyGunClock.clientNowMillis()
    }

    /** 本地发起拉栓；真正进入拉栓状态时才通知服务端并播放动画与音效。 */
    private fun requestBolt(player: EntityPlayerSP, operator: IGunOperator, stack: ItemStack): Unit {
        if (operator.getSynIsBolting()) {
            return
        }
        operator.bolt()
        if (!operator.getSynIsBolting()) {
            return
        }
        TACZNetworkHandler.sendToServer(ClientMessagePlayerBolt())
        LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_BOLT)
        val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)
        TACZClientGunSoundCoordinator.playBoltSound(player, display)
    }

    private fun processFireSelectInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        while (LegacyKeyBindings.FIRE_SELECT.isPressed) {
            // INPUT-03：蓄力期间不允许切换射击模式
            if (operator.getDataHolder().isCharging) {
                continue
            }
            val stack = player.heldItemMainhand
            val iGun = stack.item as? IGun ?: continue
            val before = iGun.getFireMode(stack)
            operator.fireSelect()
            if (before != iGun.getFireMode(stack)) {
                TACZNetworkHandler.sendToServer(ClientMessagePlayerFireSelect())
                LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_FIRE_SELECT)
            }
        }
    }

    private fun processInspectInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        while (LegacyKeyBindings.INSPECT.isPressed) {
            // INPUT-03：蓄力期间不允许检视
            if (operator.getDataHolder().isCharging) {
                continue
            }
            val stack = player.heldItemMainhand
            if (stack.item !is IGun) {
                continue
            }
            if (operator.getSynDrawCoolDown() != 0L) {
                continue
            }
            if (operator.getSynReloadState().stateType.isReloading()) {
                continue
            }
            if (operator.getSynIsBolting()) {
                continue
            }
            LegacyClientGunAnimationDriver.triggerIfInitialized(stack, GunAnimationConstant.INPUT_INSPECT)
        }
    }

    private fun processRefitInput(mc: Minecraft, player: EntityPlayerSP) {
        while (LegacyKeyBindings.REFIT.isPressed) {
            when (mc.currentScreen) {
                is GunRefitScreen -> {
                    mc.displayGuiScreen(null)
                    continue
                }
                null -> Unit
                else -> continue
            }
            if (!LegacyInputExtraCheck.isInGame() || player.isSpectator) {
                continue
            }
            if (!IGun.mainHandHoldGun(player)) {
                continue
            }
            // INPUT-03：蓄力期间不允许打开改装界面
            if (IGunOperator.fromLivingEntity(player).getDataHolder().isCharging) {
                continue
            }
            val gunStack = player.heldItemMainhand
            if (!LegacyGunRefitRuntime.canOpenRefit(gunStack)) {
                continue
            }
            mc.displayGuiScreen(GunRefitScreen())
        }
    }

    // Forge drains the mouse queue before the keyboard queue. Use the original
    // device timestamps for the shared binding so a later RMB release cannot change its action.
    private val aimEdges = ArrayList<AimInputEdge>()
    private val sharedPresses = ArrayList<Long>()
    private var aimAtTickStart: Boolean? = null

    internal fun recordControlEdge(key: Int, pressed: Boolean, time: Long) {
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        if (!LegacyInputExtraCheck.isInGame() || player.isSpectator || !IGun.mainHandHoldGun(player)) return
        val zoom = LegacyKeyBindings.ZOOM
        val melee = LegacyKeyBindings.MELEE
        if (!sharesBinding(zoom, melee)) return
        val aim = LegacyKeyBindings.AIM
        if (aim.keyCode != key && zoom.keyCode != key) return
        if (aimAtTickStart == null) {
            aimAtTickStart = IGunOperator.fromLivingEntity(player).getSynIsAiming()
        }
        if (aim.keyCode == key && (aim.isActiveAndMatches(key) || !pressed)) {
            aimEdges += AimInputEdge(time, pressed)
        }
        if (pressed && zoom.isActiveAndMatches(key)) sharedPresses += time
    }

    internal fun clearControlEdges() {
        aimEdges.clear()
        sharedPresses.clear()
        aimAtTickStart = null
    }

    private fun sharesBinding(
        zoom: net.minecraft.client.settings.KeyBinding,
        melee: net.minecraft.client.settings.KeyBinding,
    ): Boolean = zoom.keyCode == melee.keyCode && zoom.keyModifier == melee.keyModifier &&
        zoom.keyConflictContext == melee.keyConflictContext

    private fun processZoomAndMeleeInput(player: EntityPlayerSP, operator: IGunOperator) {
        val zoom = LegacyKeyBindings.ZOOM
        val melee = LegacyKeyBindings.MELEE
        if (sharesBinding(zoom, melee)) {
            var edge = 0
            while (zoom.isPressed || melee.isPressed) {
                val time = sharedPresses.getOrNull(edge++)
                val initialAim = aimAtTickStart
                val aiming = if (FocusedSmokeRuntime.isForcedAimActive || time == null || initialAim == null || isUnloadPending()) {
                    operator.getSynIsAiming()
                } else {
                    aimAtControlEdge(initialAim, time, aimEdges, LegacyConfigManager.client.holdToAim)
                }
                if (aiming) TACZNetworkHandler.sendToServer(ClientMessagePlayerZoom())
                else tryMelee(player, operator)
            }
            return
        }
        while (zoom.isPressed) {
            if (operator.getSynIsAiming()) TACZNetworkHandler.sendToServer(ClientMessagePlayerZoom())
        }
        while (melee.isPressed) {
            if (!operator.getSynIsAiming()) tryMelee(player, operator)
        }
    }

    private fun tryMelee(player: EntityPlayerSP, operator: IGunOperator) {
        if (operator.getDataHolder().isCharging || operator.getSynDrawCoolDown() != 0L ||
            operator.getSynReloadState().stateType.isReloading() || operator.getSynIsBolting() ||
            operator.getSynMeleeCoolDown() > 0L) return
        val stack = player.heldItemMainhand
        val meleeInput = LegacyClientGunAnimationDriver.determineMeleeInput(stack) ?: return
        LegacyClientGunAnimationDriver.triggerIfInitialized(stack, meleeInput)
        TACZNetworkHandler.sendToServer(ClientMessagePlayerMelee())
    }

    private fun processInteractInput(mc: Minecraft, player: EntityPlayerSP): Unit {
        while (LegacyKeyBindings.INTERACT.isPressed) {
            if (!IGun.mainHandHoldGun(player)) {
                continue
            }
            val hit = mc.objectMouseOver ?: continue
            when (hit.typeOfHit) {
                RayTraceResult.Type.BLOCK -> {
                    val pos = hit.blockPos ?: continue
                    val state = player.world.getBlockState(pos)
                    if (state.block.registryName?.let(InteractKeyConfigRead::canInteractBlock) != true) {
                        continue
                    }
                    val world = mc.world ?: continue
                    val result = mc.playerController.processRightClickBlock(player, world, pos, hit.sideHit, hit.hitVec, EnumHand.MAIN_HAND)
                    if (result == EnumActionResult.PASS) {
                        mc.playerController.processRightClick(player, world, EnumHand.MAIN_HAND)
                    }
                }
                RayTraceResult.Type.ENTITY -> {
                    val entity = hit.entityHit ?: continue
                    if (EntityList.getKey(entity)?.let(InteractKeyConfigRead::canInteractEntity) != true) {
                        continue
                    }
                    val result = mc.playerController.interactWithEntity(player, entity, hit, EnumHand.MAIN_HAND)
                    if (result == EnumActionResult.PASS) {
                        mc.playerController.processRightClick(player, player.world, EnumHand.MAIN_HAND)
                    }
                }
                else -> Unit
            }
        }
    }

    /**
     * 客户端自动拉拴 tick。与上游 LocalPlayerBolt.tickAutoBolt() 行为一致：
     * 每 tick 检查是否需要拉拴，自动触发拉拴操作，并在膛内弹药同步到位后结束拉拴状态。
     */
    private fun tickClientAutoBolt(player: EntityPlayerSP, operator: IGunOperator) {
        val data = operator.getDataHolder()
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: run {
            data.isBolting = false
            return
        }

        // 尝试触发拉拴（与上游 bolt() 条件对齐）
        if (!data.isBolting) {
            val gunId = iGun.getGunId(stack)
            val gunData = GunDataAccessor.getGunData(gunId) ?: return
            if (gunData.boltType != BoltType.MANUAL_ACTION) return
            val hasAmmoInBarrel = iGun.hasBulletInBarrel(stack)
            if (hasAmmoInBarrel) return
            val useInventoryAmmo = iGun.useInventoryAmmo(stack)
            val hasInventoryAmmo = iGun.hasInventoryAmmo(player, stack, operator.needCheckAmmo())
            val noAmmo = (useInventoryAmmo && !hasInventoryAmmo) ||
                (!useInventoryAmmo && iGun.getCurrentAmmoCount(stack) < 1)
            if (noAmmo) return
            if (operator.getSynReloadState().stateType.isReloading()) return
            if (operator.getSynDrawCoolDown() != 0L) return

            requestBolt(player, operator, stack)
        }

        // 对于客户端来说，膛内弹药被填入的状态同步到客户端的瞬间，bolt 过程才算完全结束
        if (data.isBolting && iGun.hasBulletInBarrel(stack)) {
            data.isBolting = false
        }
    }

    private fun processShootInput(player: EntityPlayerSP, operator: IGunOperator): Unit {
        // INPUT-09：卸弹 pending 窗口内不发起射击（含充能路径）
        if (isUnloadPending()) {
            lastShootSuccess = false
            lastShootKeyDown = LegacyKeyBindings.SHOOT.isKeyDown
            return
        }
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: run {
            lastShootSuccess = false
            lastShootKeyDown = false
            return
        }
        val shootDown = LegacyKeyBindings.SHOOT.isKeyDown
        val gunId = iGun.getGunId(stack)
        val fireMode = iGun.getFireMode(stack)
        val isBurstAuto = fireMode == FireMode.BURST && LegacyRuntimeTooltipSupport.isContinuousBurst(gunId)

        // 充能武器走充能进度跟踪路径
        val gunData = GunDataAccessor.getGunData(gunId)
        val chargeData = gunData?.chargeData?.get(fireMode)
        if (chargeData != null) {
            processChargeShoot(player, operator, shootDown, chargeData, iGun, gunData!!)
            lastShootKeyDown = shootDown
            return
        }

        if (shootDown) {
            operator.getDataHolder().autoReloadSuppressed = false
            if (player.isSprinting) {
                player.setSprinting(false)
                Minecraft.getMinecraft().connection?.sendPacket(
                    CPacketEntityAction(player, CPacketEntityAction.Action.STOP_SPRINTING),
                )
            }
            val shouldAttempt = fireMode == FireMode.AUTO || isBurstAuto || !lastShootSuccess
            if (shouldAttempt) {
                val result = attemptShoot(player, operator)
                lastShootSuccess = result == ShootResult.SUCCESS
                if (result == ShootResult.NEED_BOLT) {
                    requestBolt(player, operator, stack)
                } else if (result == ShootResult.UNKNOWN_FAIL && !lastShootKeyDown && fireMode == FireMode.UNKNOWN) {
                    player.sendMessage(TextComponentTranslation("message.tacz.fire_select.fail"))
                }
            }
        } else {
            lastShootSuccess = false
            TACZClientGunSoundCoordinator.resetDryFireSound()
        }
        lastShootKeyDown = shootDown
    }

    /**
     * INPUT-02：充能可用的前置检查（对齐上游 LocalPlayerShoot#preCheck 的非副作用部分）。
     * 与 attemptShoot 的门禁保持一致，但不在充能阶段播放空仓音/触发拉栓。
     */
    private fun chargePrecheck(
        player: EntityPlayerSP,
        operator: IGunOperator,
        stack: ItemStack,
        iGun: IGun,
        gunData: com.tacz.legacy.common.resource.GunCombatData,
    ): Boolean {
        if (operator.getSynReloadState().stateType.isReloading()) return false
        if (operator.getSynDrawCoolDown() != 0L) return false
        if (operator.getSynIsBolting()) return false
        if (operator.getSynMeleeCoolDown() != 0L) return false
        val boltType = gunData.boltType
        val useInventoryAmmo = iGun.useInventoryAmmo(stack)
        val hasAmmoInBarrel = iGun.hasBulletInBarrel(stack) && boltType != BoltType.OPEN_BOLT
        val hasInventoryAmmo = iGun.hasInventoryAmmo(player, stack, operator.needCheckAmmo()) || hasAmmoInBarrel
        val ammoCount = iGun.getCurrentAmmoCount(stack) + if (hasAmmoInBarrel) 1 else 0
        val noAmmo = (useInventoryAmmo && !hasInventoryAmmo) || (!useInventoryAmmo && ammoCount < 1)
        if (noAmmo) return false
        if (gunData.hasHeatData && iGun.isOverheatLocked(stack)) return false
        if (boltType == BoltType.MANUAL_ACTION && !hasAmmoInBarrel) return false
        return true
    }

    /**
     * 充能武器射击逻辑（对齐原版 LocalPlayerShoot.chargeShoot）。
     * 根据 ChargeType 跟踪充能进度，达到条件时触发射击。
     */
    private fun processChargeShoot(
        player: EntityPlayerSP,
        operator: IGunOperator,
        isCharging: Boolean,
        chargeData: com.tacz.legacy.common.resource.ChargeData,
        iGun: IGun,
        gunData: com.tacz.legacy.common.resource.GunCombatData,
    ) {
        // 对齐上游 ChargeData.charge_during_cooldown：冷却期间是否允许继续蓄力（默认 true）。
        // 关闭时只冻结"增长"与"开火"，衰减照常——否则蓄力进度会一直悬挂在冷却前的值。
        // X-36：上游 LocalPlayerShoot.java:75 的宽限是 `getCoolDown(...) < 50` 就仍允许蓄力，
        // 所以只有冷却剩余 ≥ 50ms 时才算"冷却中"。
        val canChargeDuringCooldown = chargeData.chargeDuringCooldown || operator.getSynShootCoolDown() < 50L
        // INPUT-02：充能入口与射击前置检查统一（对齐上游 chargeShoot 的 preCheck 门控），
        // 换弹/拔枪/拉栓/近战/无弹/过热时不再累计充能进度。
        val canCharge = canChargeDuringCooldown &&
            chargePrecheck(player, operator, player.heldItemMainhand, iGun, gunData)
        val data = operator.getDataHolder()
        if (isCharging) {
            data.autoReloadSuppressed = false
        }
        // S3.5（对齐上游 chargeShoot 开头）：每 tick 重算蓄力状态，避免提前返回或松开扳机后保留状态。
        data.isCharging = false
        val progress = data.chargeProgress
        val type = chargeData.chargeType
        var shouldFire = false

        when (type) {
            "auto" -> {
                if (isCharging && canCharge) {
                    data.isCharging = true
                    data.chargeProgress = (progress + chargeData.increasePerTick).coerceAtMost(chargeData.maxCharge)
                    shouldFire = chargeData.maxCharge > 0f && data.chargeProgress >= chargeData.maxCharge
                } else {
                    data.chargeProgress = (progress - chargeData.decreasePerTick).coerceAtLeast(0f)
                }
            }
            "hold" -> {
                if (isCharging && canCharge) {
                    data.isCharging = true
                    data.chargeProgress = (progress + chargeData.increasePerTick).coerceAtMost(chargeData.maxCharge)
                } else {
                    if (canChargeDuringCooldown && progress >= chargeData.fireThreshold && progress > 0f) {
                        shouldFire = true
                    } else {
                        data.chargeProgress = (progress - chargeData.decreasePerTick).coerceAtLeast(0f)
                    }
                }
            }
            "delay" -> {
                if ((isCharging || progress > 0f) && canCharge) {
                    data.isCharging = true
                    data.chargeProgress = (progress + chargeData.increasePerTick).coerceAtMost(chargeData.maxCharge)
                    shouldFire = chargeData.maxCharge > 0f && data.chargeProgress >= chargeData.maxCharge
                } else {
                    data.chargeProgress = (progress - chargeData.decreasePerTick).coerceAtLeast(0f)
                }
            }
        }

        if (shouldFire) {
            if (player.isSprinting) {
                player.setSprinting(false)
                Minecraft.getMinecraft().connection?.sendPacket(
                    CPacketEntityAction(player, CPacketEntityAction.Action.STOP_SPRINTING),
                )
            }
            val chargeProgress = data.chargeProgress
            val result = attemptShoot(player, operator, chargeProgress = chargeProgress)
            lastShootSuccess = result == ShootResult.SUCCESS
            if (result == ShootResult.SUCCESS) {
                // 开火后更新充能进度（对齐原版）
                if (type == "delay") {
                    data.chargeProgress = 0f
                } else {
                    data.chargeProgress = (data.chargeProgress - chargeData.decreaseOnFire).coerceAtLeast(0f)
                }
            }
        } else {
            lastShootSuccess = false
        }
    }

    private fun beginPutAwayAndKeep(stack: ItemStack) {
        val putAwayTimeMs = LegacyClientGunAnimationDriver.resolvePutAwayTimeMs(stack)
        val started = LegacyClientGunAnimationDriver.beginPutAway(stack)
        if (started && putAwayTimeMs > 0L) {
            val display = LegacyClientGunAnimationDriver.resolveDisplayInstance(stack)
            TACZClientGunSoundCoordinator.playPutAwaySound(Minecraft.getMinecraft().player, display)
            KeepingItemRenderer.getRenderer()?.keep(stack.copy(), putAwayTimeMs)
            if (System.getProperty("tacz.focusedSmoke", "false").toBoolean()) {
                val gunId = (stack.item as? IGun)?.getGunId(stack)
                TACZLegacy.logger.info("[FocusedSmoke] KEEP_ITEM_RENDER armed gun={} durationMs={}", gunId ?: "unknown", putAwayTimeMs)
            }
        }
    }

    private fun processAutoReload(player: EntityPlayerSP, operator: IGunOperator): Unit {
        if (!LegacyConfigManager.client.autoReload || player.ticksExisted % 5 != 0) {
            return
        }
        if (operator.getDataHolder().autoReloadSuppressed) {
            return
        }
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return
        if (iGun.useInventoryAmmo(stack)) {
            return
        }
        val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: return
        val ammoCount = LegacyRuntimeTooltipSupport.getCurrentAmmoWithBarrel(stack, iGun, gunData)
        if (ammoCount > 0) {
            return
        }
        // 与手动换弹走同一路径（原实现自动换弹时不播放换弹音效）
        requestReload(operator)
    }

    private fun attemptShoot(player: EntityPlayerSP, operator: IGunOperator, chargeProgress: Float = 0f): ShootResult {
        return LegacyClientShootCoordinator.attemptShoot(player, operator, chargeProgress = chargeProgress)
    }

    /** INPUT-09：卸弹发包后的 250ms 本地锁是否仍生效。 */
    private fun isUnloadPending(): Boolean {
        val ts = unloadTimestampMs
        return ts >= 0L && com.tacz.legacy.common.foundation.LegacyGunClock.clientNowMillis() - ts <= 250L
    }

    private fun setAimState(operator: IGunOperator, aiming: Boolean): Unit {
        if (operator.getSynIsAiming() == aiming) {
            return
        }
        val wasAiming = operator.getSynIsAiming()
        operator.aim(aiming)
        val nowAiming = operator.getSynIsAiming()
        // 施工图 S2.5：force_aim_exit 会拒绝 aim(true)。被拒绝时不要每 tick 发包，
        // 只在上一次确实是瞄准状态时补一个 aim(false) 纠正服务端（对齐上游 LocalPlayerAim.aim）。
        if (nowAiming != aiming) {
            if (wasAiming && !nowAiming) {
                TACZNetworkHandler.sendToServer(ClientMessagePlayerAim(false))
            }
            return
        }
        TACZNetworkHandler.sendToServer(ClientMessagePlayerAim(aiming))
    }

    private fun resetTransientState(): Unit {
        lastHeldGunSignature = null
        lastHeldGunStack = null
        lastShootSuccess = false
        lastShootKeyDown = false
        lastSprinting = false
        unloadTimestampMs = -1L
        LegacyClientShootCoordinator.resetTiming()
        LegacyClientGunAnimationDriver.clearTransientState()
    }
}

internal data class AimInputEdge(val time: Long, val pressed: Boolean)

internal fun aimAtControlEdge(initial: Boolean, time: Long, edges: List<AimInputEdge>, hold: Boolean): Boolean {
    var aiming = initial
    for (edge in edges.sortedBy { it.time }) {
        if (edge.time > time) break
        if (hold) aiming = edge.pressed
        else if (edge.pressed) aiming = !aiming
    }
    return aiming
}

package com.tacz.legacy.client.event

import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.client.foundation.TACZAsciiFontHelper
import com.tacz.legacy.client.gameplay.LegacyClientGunAnimationDriver
import com.tacz.legacy.client.input.LegacyInputExtraCheck
import com.tacz.legacy.client.input.LegacyKeyBindings
import com.tacz.legacy.client.gui.GunRefitScreen
import com.tacz.legacy.client.gui.LegacyInteractPromptPlan
import com.tacz.legacy.common.block.LegacyAmmoStorageBlock
import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import com.tacz.legacy.common.block.LegacyGunDisplayCaseSlotHelper
import com.tacz.legacy.common.block.LegacyGunSmithTableBlock
import com.tacz.legacy.common.block.entity.GunDisplayCaseTileEntity
import com.tacz.legacy.common.item.LegacyGunPegboardItemConfigRead
import com.tacz.legacy.client.renderer.crosshair.CrosshairType
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.util.RenderHelper
import com.tacz.legacy.client.resource.pojo.display.gun.AmmoCountStyle
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.config.InteractKeyConfigRead
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.entity.EntityList
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.Item
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.text.translation.I18n
import net.minecraftforge.client.event.RenderGameOverlayEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import java.text.DecimalFormat
import java.util.Locale

internal object LegacyClientOverlayEventHandler {
    private val SEMI: ResourceLocation = ResourceLocation("tacz", "textures/hud/fire_mode_semi.png")
    private val AUTO: ResourceLocation = ResourceLocation("tacz", "textures/hud/fire_mode_auto.png")
    private val BURST: ResourceLocation = ResourceLocation("tacz", "textures/hud/fire_mode_burst.png")
    private val HEAT_BASE: ResourceLocation = ResourceLocation("tacz", "textures/hud/heat_base.png")
    private val HIT_ICON: ResourceLocation = ResourceLocation("tacz", "textures/crosshair/hit/hit_marker.png")

    // GUI07：上游 ChatFormatting.YELLOW / GRAY 的颜色值
    private const val INTERACT_TITLE_COLOR: Int = 0xFFFF55
    private const val INTERACT_SUBTITLE_COLOR: Int = 0xAAAAAA

    private val currentAmmoFormat: DecimalFormat = DecimalFormat("000")
    private val currentAmmoFormatPercent: DecimalFormat = DecimalFormat("000%")
    private val reserveAmmoFormat: DecimalFormat = DecimalFormat("0000")
    private val heatPercentFormat: DecimalFormat = DecimalFormat("0.0%")
    private var heatScale: Float = 0.75f
    private var lastFocusedSmokeCrosshairKey: String? = null
    private var lastFocusedSmokeHudKey: String? = null

    @SubscribeEvent
    fun onRenderCrosshair(event: RenderGameOverlayEvent.Pre) {
        if (event.type != RenderGameOverlayEvent.ElementType.CROSSHAIRS) {
            return
        }
        // 必须在任何提前 return 之前消费掉：这个标志是按帧的，一旦某条分支没读它，
        // 上一帧的 true 就会滞留到下一帧，准心保留判断跟着错位。
        val scopeFallback = RenderHelper.consumeScopeFallbackThisFrame()
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        if (player.isSpectator || !IGun.mainHandHoldGun(player)) {
            return
        }
        event.isCanceled = true
        renderHitMarker(mc)

        val gunStack = player.heldItemMainhand
        gunStack.item as? IGun ?: return
        val operator = IGunOperator.fromLivingEntity(player)
        if (operator.getSynReloadState().stateType != com.tacz.legacy.api.entity.ReloadState.StateType.NOT_RELOADING) {
            return
        }
        if (mc.currentScreen is GunRefitScreen || mc.gameSettings.thirdPersonView != 0) {
            return
        }

        val displayInstance = LegacyClientGunAnimationDriver.resolveDisplayInstance(gunStack)
        val shouldForceShow = displayInstance?.isShowCrosshair == true
        // scopeFallback 已在函数入口消费（光影下无模板降级时没画出分划，GUI 准心必须保留）
        if (operator.getSynAimingProgress() > 0.9f && !shouldForceShow && !scopeFallback) {
            return
        }
        if (displayInstance?.animationStateMachine?.context?.shouldHideCrossHair() == true) {
            return
        }
        renderCrosshair(mc)
    }

    @SubscribeEvent
    fun onRenderOverlay(event: RenderGameOverlayEvent.Post): Unit {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) {
            return
        }
        renderGunHud(event)
        renderKillAmountOverlay(event)
        renderInteractPrompt(event)
    }

    private fun renderHitMarker(mc: Minecraft) {
        val scaled = ScaledResolution(mc)
        val snapshot = LegacyHitFeedbackState.currentHitMarkerSnapshot(
            now = System.currentTimeMillis(),
            startPosition = LegacyConfigManager.client.hitMarkerStartPosition.toFloat(),
        ) ?: return

        val x = scaled.scaledWidth / 2f - 8f
        val y = scaled.scaledHeight / 2f - 8f
        val red = 1f
        val green = if (snapshot.headShotTint) 0f else 1f
        val blue = if (snapshot.headShotTint) 0f else 1f

        GlStateManager.pushMatrix()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        GlStateManager.color(red, green, blue, snapshot.alpha)
        mc.textureManager.bindTexture(HIT_ICON)
        Gui.drawModalRectWithCustomSizedTexture((x - snapshot.offset).toInt(), (y - snapshot.offset).toInt(), 0f, 0f, 8, 8, 16f, 16f)
        Gui.drawModalRectWithCustomSizedTexture((x + 8f + snapshot.offset).toInt(), (y - snapshot.offset).toInt(), 8f, 0f, 8, 8, 16f, 16f)
        Gui.drawModalRectWithCustomSizedTexture((x - snapshot.offset).toInt(), (y + 8f + snapshot.offset).toInt(), 0f, 8f, 8, 8, 16f, 16f)
        Gui.drawModalRectWithCustomSizedTexture((x + 8f + snapshot.offset).toInt(), (y + 8f + snapshot.offset).toInt(), 8f, 8f, 8, 8, 16f, 16f)
        GlStateManager.color(1f, 1f, 1f, 1f)
        GlStateManager.disableBlend()
        GlStateManager.popMatrix()
    }

    private fun renderGunHud(event: RenderGameOverlayEvent.Post): Unit {
        val mc = Minecraft.getMinecraft()
        if (!shouldRenderPersistentGunHud(mc)) {
            return
        }
        val player = mc.player ?: return
        if (player.isSpectator || !IGun.mainHandHoldGun(player)) {
            return
        }
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun ?: return
        val gunId = iGun.getGunId(stack)
        val gunData = GunDataAccessor.getGunData(gunId) ?: return

        val heatInfo = LegacyRuntimeTooltipSupport.resolveHeatInfo(stack, gunId, iGun)
        val overheatLocked = heatInfo?.locked == true
        val useInventoryAmmo = iGun.useInventoryAmmo(stack)
        val useDummyAmmo = iGun.useDummyAmmo(stack)
        val currentAmmo = if (useInventoryAmmo) {
            val reserve = LegacyRuntimeTooltipSupport.countInventoryAmmo(player, stack)
            reserve + if (iGun.hasBulletInBarrel(stack) && gunData.boltType != com.tacz.legacy.common.resource.BoltType.OPEN_BOLT) 1 else 0
        } else {
            LegacyRuntimeTooltipSupport.getCurrentAmmoWithBarrel(stack, iGun, gunData)
        }.coerceIn(0, 9999)
        val maxAmmo = LegacyRuntimeTooltipSupport.getMaxAmmoWithBarrel(stack, gunData).coerceAtLeast(1)
        val reserveAmmo = when {
            useInventoryAmmo -> 0
            gunData.isReloadInfinite -> Int.MAX_VALUE
            useDummyAmmo -> iGun.getDummyAmmoAmount(stack)
            else -> LegacyRuntimeTooltipSupport.countInventoryAmmo(player, stack)
        }.coerceIn(0, 9999)

        val ammoCountColor = when {
            overheatLocked || (currentAmmo < maxAmmo * 0.25f && currentAmmo < 10) -> 0xFF5555
            useInventoryAmmo && useDummyAmmo -> 0x55FFFF
            useInventoryAmmo -> 0xFFFF55
            else -> 0xFFFFFF
        }
        val reserveColor = if (!useInventoryAmmo && useDummyAmmo) 0x55FFFF else 0xAAAAAA

        // Resolve ammo count style from display JSON
        val displayId = LegacyRuntimeTooltipSupport.resolveGunDisplayId(stack, iGun)
        val gunDisplay = displayId?.let(TACZClientAssetManager::getGunDisplay)
        val ammoCountStyle = gunDisplay?.ammoCountStyle ?: AmmoCountStyle.NORMAL

        val currentAmmoText = if (ammoCountStyle == AmmoCountStyle.PERCENT) {
            currentAmmoFormatPercent.format(currentAmmo.toFloat() / if (maxAmmo == 0) 1f else maxAmmo.toFloat())
        } else {
            currentAmmoFormat.format(currentAmmo)
        }
        val reserveText = when {
            useInventoryAmmo -> ""
            gunData.isReloadInfinite -> "∞"
            else -> reserveAmmoFormat.format(reserveAmmo)
        }
        logFocusedSmokeHud(
            screenName = mc.currentScreen?.javaClass?.simpleName ?: "null",
            gunId = gunId,
            displayId = displayId,
            ammoCountStyle = ammoCountStyle,
            useInventoryAmmo = useInventoryAmmo,
            useDummyAmmo = useDummyAmmo,
            currentAmmo = currentAmmo,
            maxAmmo = maxAmmo,
            reserveAmmo = reserveAmmo,
            currentAmmoText = currentAmmoText,
            reserveText = reserveText,
        )

        val width = event.resolution.scaledWidth
        val height = event.resolution.scaledHeight
        val font = mc.fontRenderer

        Gui.drawRect(width - 75, height - 43, width - 74, height - 25, 0xFFFFFFFF.toInt())

        GlStateManager.pushMatrix()
        GlStateManager.scale(1.5f, 1.5f, 1f)
        TACZAsciiFontHelper.drawString(font, currentAmmoText, ((width - 70) / 1.5f).toInt(), ((height - 43) / 1.5f).toInt(), ammoCountColor)
        GlStateManager.popMatrix()

        GlStateManager.pushMatrix()
        GlStateManager.scale(0.8f, 0.8f, 1f)
        TACZAsciiFontHelper.drawString(
            font,
            reserveText,
            ((width - 68 + TACZAsciiFontHelper.getStringWidth(font, currentAmmoText) * 1.5f) / 0.8f).toInt(),
            ((height - 43) / 0.8f).toInt(),
            reserveColor,
        )
        GlStateManager.popMatrix()

        // Resolve HUD textures through the client asset runtime (same path slot
        // textures use), not by hand-crafting paths from raw display JSON.
        val hudPrimary = gunDisplay?.hudTextureLocation?.let(TACZClientAssetManager::getTextureLocation)
        val hudEmpty = gunDisplay?.hudEmptyTextureLocation?.let(TACZClientAssetManager::getTextureLocation)
        val hudTexture = when {
            currentAmmo <= 0 || overheatLocked -> hudEmpty ?: hudPrimary
            else -> hudPrimary
        }
        if (hudTexture != null) {
            mc.textureManager.bindTexture(hudTexture)
            if ((currentAmmo <= 0 || overheatLocked) && hudEmpty == null) {
                GlStateManager.color(1f, 0.3f, 0.3f, 1f)
            } else {
                GlStateManager.color(1f, 1f, 1f, 1f)
            }
            Gui.drawModalRectWithCustomSizedTexture(width - 117, height - 44, 0f, 0f, 39, 13, 39f, 13f)
            GlStateManager.color(1f, 1f, 1f, 1f)
        }

        val fireModeTexture = when (iGun.getFireMode(stack)) {
            FireMode.AUTO -> AUTO
            FireMode.BURST -> BURST
            else -> SEMI
        }
        mc.textureManager.bindTexture(fireModeTexture)
        Gui.drawModalRectWithCustomSizedTexture(
            (width - 68.5 + TACZAsciiFontHelper.getStringWidth(font, currentAmmoText) * 1.5).toInt(),
            height - 38,
            0f,
            0f,
            10,
            10,
            10f,
            10f,
        )

        if (heatInfo != null) {
            renderHeatBar(mc, width, height, heatInfo.current / heatInfo.max, heatInfo.locked)
        }
    }

    private fun renderCrosshair(mc: Minecraft) {
        if (mc.gameSettings.hideGUI) {
            return
        }
        val type = CrosshairType.fromConfig(LegacyConfigManager.client.crosshairType)
        val texture = CrosshairType.getTextureLocation(type)
        val scaled = ScaledResolution(mc)
        val x = scaled.scaledWidth / 2 - 8
        val y = scaled.scaledHeight / 2 - 8
        GlStateManager.pushMatrix()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        GlStateManager.color(1f, 1f, 1f, 1f)
        mc.textureManager.bindTexture(texture)
        Gui.drawModalRectWithCustomSizedTexture(x, y, 0f, 0f, 16, 16, 16f, 16f)
        GlStateManager.disableBlend()
        GlStateManager.popMatrix()
        logFocusedSmokeCrosshair(type, texture)
    }

    private fun logFocusedSmokeCrosshair(type: CrosshairType, texture: ResourceLocation) {
        if (!System.getProperty("tacz.focusedSmoke", "false").toBoolean()) {
            return
        }
        val key = "${type.name}|$texture"
        if (lastFocusedSmokeCrosshairKey == key) {
            return
        }
        lastFocusedSmokeCrosshairKey = key
        com.tacz.legacy.TACZLegacy.logger.info("[FocusedSmoke] CROSSHAIR_RENDERED type={} texture={}", type.name.lowercase(Locale.ROOT), texture)
    }

    private fun logFocusedSmokeHud(
        screenName: String,
        gunId: ResourceLocation,
        displayId: ResourceLocation?,
        ammoCountStyle: AmmoCountStyle,
        useInventoryAmmo: Boolean,
        useDummyAmmo: Boolean,
        currentAmmo: Int,
        maxAmmo: Int,
        reserveAmmo: Int,
        currentAmmoText: String,
        reserveText: String,
    ) {
        if (!System.getProperty("tacz.focusedSmoke", "false").toBoolean()) {
            return
        }
        val key = listOf(
            screenName,
            gunId.toString(),
            displayId?.toString() ?: "null",
            ammoCountStyle.name,
            useInventoryAmmo.toString(),
            useDummyAmmo.toString(),
            currentAmmo.toString(),
            maxAmmo.toString(),
            reserveAmmo.toString(),
            currentAmmoText,
            reserveText,
        ).joinToString("|")
        if (lastFocusedSmokeHudKey == key) {
            return
        }
        lastFocusedSmokeHudKey = key
        com.tacz.legacy.TACZLegacy.logger.info(
            "[FocusedSmoke] HUD_AMMO screen={} gun={} display={} style={} useInventoryAmmo={} useDummyAmmo={} current={} max={} reserve={} currentText={} reserveText={}",
            screenName,
            gunId,
            displayId ?: "null",
            ammoCountStyle.name.lowercase(Locale.ROOT),
            useInventoryAmmo,
            useDummyAmmo,
            currentAmmo,
            maxAmmo,
            reserveAmmo,
            currentAmmoText,
            reserveText,
        )
    }

    private fun shouldRenderPersistentGunHud(mc: Minecraft): Boolean {
        if (!LegacyConfigManager.client.gunHudEnable || mc.gameSettings.hideGUI) {
            return false
        }
        return mc.player != null && mc.world != null
    }

    private fun renderHeatBar(mc: Minecraft, width: Int, height: Int, rawPercent: Float, locked: Boolean): Unit {
        val percent = rawPercent.coerceIn(0f, 1f)
        val scaleTarget = percent / 8f + 0.75f
        when {
            heatScale < scaleTarget -> heatScale += 0.05f
            heatScale > scaleTarget -> heatScale -= 0.025f
        }
        if (heatScale > scaleTarget - 0.03f && heatScale < scaleTarget + 0.055f) {
            heatScale = scaleTarget
        }

        val scaledWidth = (width / heatScale).toInt()
        val scaledHeight = (height / heatScale).toInt()
        val tick = mc.player?.ticksExisted ?: 0
        val color = heatColor(percent, locked, tick)

        GlStateManager.pushMatrix()
        GlStateManager.scale(heatScale, heatScale, 1f)
        Gui.drawRect(
            scaledWidth / 2 - 30,
            scaledHeight / 2 + 30,
            scaledWidth / 2 - 30 + (percent * 60f).toInt(),
            scaledHeight / 2 + 34,
            color,
        )
        mc.textureManager.bindTexture(HEAT_BASE)
        if (locked) {
            if (tick % 20 < 10) {
                GlStateManager.color(1f, 0.1f, 0.1f, 1f)
            } else {
                GlStateManager.color(1f, 1f, 0.1f, 1f)
            }
        }
        Gui.drawModalRectWithCustomSizedTexture(scaledWidth / 2 - 64, scaledHeight / 2 - 44, 0f, 0f, 128, 128, 128f, 128f)
        GlStateManager.color(1f, 1f, 1f, 1f)
        val percentText = if (locked) I18n.translateToLocal("hud.tacz.heat.overheat") else heatPercentFormat.format(percent.toDouble())
        val textColor = if (locked) {
            if (tick % 20 < 10) 0xFFFF0000.toInt() else 0xFFFFFF00.toInt()
        } else {
            0xFFFFFFFF.toInt()
        }
        TACZAsciiFontHelper.drawStringWithShadow(
            mc.fontRenderer,
            percentText,
            (scaledWidth / 2f - TACZAsciiFontHelper.getStringWidth(mc.fontRenderer, percentText) / 2f),
            (scaledHeight / 2f + 38f),
            textColor,
        )
        GlStateManager.popMatrix()
    }

    private fun renderKillAmountOverlay(event: RenderGameOverlayEvent.Post) {
        if (!LegacyConfigManager.client.killAmountEnable) {
            return
        }
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        if (player.isSpectator || !IGun.mainHandHoldGun(player)) {
            return
        }
        val timeoutMs = (LegacyConfigManager.client.killAmountDurationSecond * 1000.0).toLong().coerceAtLeast(0L)
        val snapshot = LegacyHitFeedbackState.currentKillAmountSnapshot(System.currentTimeMillis(), timeoutMs) ?: return
        val width = event.resolution.scaledWidth
        val height = event.resolution.scaledHeight
        val fontWidth = TACZAsciiFontHelper.getStringWidth(mc.fontRenderer, snapshot.text)

        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        GlStateManager.pushMatrix()
        GlStateManager.scale(0.5f, 0.5f, 1f)
        TACZAsciiFontHelper.drawStringWithShadow(mc.fontRenderer, snapshot.text, width.toFloat() - fontWidth / 2f, (height - 45) * 2f - 1f, snapshot.color)
        GlStateManager.popMatrix()
        GlStateManager.disableBlend()
    }

    private fun renderInteractPrompt(event: RenderGameOverlayEvent.Post): Unit {
        if (LegacyConfigManager.client.disableInteractHudText || !LegacyInputExtraCheck.isInGame()) {
            return
        }
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        if (player.isSpectator) {
            return
        }
        val hit = mc.objectMouseOver ?: return
        val plan = when (hit.typeOfHit) {
            RayTraceResult.Type.BLOCK -> LegacyInteractPromptPlan.decideBlock(collectBlockFacts(player, hit))
            RayTraceResult.Type.ENTITY -> LegacyInteractPromptPlan.decideEntity(
                mainHandHoldGun = IGun.mainHandHoldGun(player),
                canInteractEntity = hit.entityHit != null
                    && EntityList.getKey(hit.entityHit)?.let(InteractKeyConfigRead::canInteractEntity) == true,
            )
            else -> null
        } ?: return
        if (plan.first == LegacyInteractPromptPlan.Action.NONE) {
            return
        }
        // 上游：默认交互键名；枪桌未持枪只持有过滤物时提示的是"使用键"
        val keyName = if (plan.first == LegacyInteractPromptPlan.Action.SHOW_USE_KEY) {
            mc.gameSettings.keyBindUseItem.displayName
        } else {
            LegacyKeyBindings.INTERACT.displayName
        }
        renderPromptText(mc, event, prettyKeyName(keyName), plan.second)
    }

    /** GUI07：块目标事实收集；分支顺序（展示柜→弹药库→白名单块）在 [LegacyInteractPromptPlan] 内对齐上游。 */
    private fun collectBlockFacts(player: EntityPlayer, hit: RayTraceResult): LegacyInteractPromptPlan.BlockFacts {
        val pos = hit.blockPos ?: return LegacyInteractPromptPlan.BlockFacts.NONE
        val world = player.world
        val state = world.getBlockState(pos)
        val block = state.block
        val mainHandHoldGun = IGun.mainHandHoldGun(player)
        if (block is LegacyGunDisplayCaseBlock) {
            // 上游 renderDisplayCaseText：持枪+未锁+槽位有效+(被占|可放置主手物)
            val locked = state.getValue(LegacyGunDisplayCaseBlock.LOCKED)
            var slotValid = false
            var occupied = false
            if (mainHandHoldGun && !locked) {
                val slot = LegacyGunDisplayCaseSlotHelper.getSlot(state, pos, hit.hitVec)
                val te = world.getTileEntity(pos) as? GunDisplayCaseTileEntity
                if (slot >= 0 && te != null) {
                    slotValid = true
                    occupied = !te.getItem(slot).isEmpty
                }
            }
            return LegacyInteractPromptPlan.BlockFacts(
                isDisplayCase = true,
                displayCaseRenderable = LegacyInteractPromptPlan.displayCaseRenderable(
                    mainHandHoldGun = mainHandHoldGun,
                    locked = locked,
                    slotValid = slotValid,
                    occupied = occupied,
                    canPlaceHeld = LegacyGunPegboardItemConfigRead.canPlace(player.heldItemMainhand),
                ),
                isAmmoStorage = false,
                canInteractBlock = false,
                mainHandHoldGun = mainHandHoldGun,
                mainHandIsFilterItem = false,
                willFilterByHand = false,
            )
        }
        val canInteractBlock = block.registryName?.let(InteractKeyConfigRead::canInteractBlock) == true
        // 上游 hasGunSmithTableFilterItem：枪桌 + 主手枪/配件/弹药
        val mainHandIsFilterItem = canInteractBlock && block is LegacyGunSmithTableBlock && isFilterItem(player.heldItemMainhand.item)
        return LegacyInteractPromptPlan.BlockFacts(
            isDisplayCase = false,
            displayCaseRenderable = false,
            isAmmoStorage = block is LegacyAmmoStorageBlock,
            canInteractBlock = canInteractBlock,
            mainHandHoldGun = mainHandHoldGun,
            mainHandIsFilterItem = mainHandIsFilterItem,
            willFilterByHand = LegacyConfigManager.client.autoSelectGunSmithTableFilter && mainHandIsFilterItem,
        )
    }

    private fun isFilterItem(item: Item): Boolean = item is IGun || item is IAttachment || item is IAmmo

    /** 上游 renderText：标题黄（height/2-25），副标题灰（height/2-14），无阴影居中。 */
    private fun renderPromptText(mc: Minecraft, event: RenderGameOverlayEvent.Post, keyName: String, subtitleKey: String?) {
        val title = I18n.translateToLocalFormatted("gui.tacz.interact_key.text.desc", keyName)
        val font = mc.fontRenderer
        val width = event.resolution.scaledWidth
        val height = event.resolution.scaledHeight
        TACZAsciiFontHelper.drawString(
            font,
            title,
            (width - TACZAsciiFontHelper.getStringWidth(font, title)) / 2f,
            height / 2f - 25f,
            INTERACT_TITLE_COLOR,
            false,
        )
        if (subtitleKey != null) {
            val subtitle = I18n.translateToLocal(subtitleKey)
            TACZAsciiFontHelper.drawString(
                font,
                subtitle,
                (width - TACZAsciiFontHelper.getStringWidth(font, subtitle)) / 2f,
                height / 2f - 14f,
                INTERACT_SUBTITLE_COLOR,
                false,
            )
        }
    }

    private fun prettyKeyName(keyName: String): String {
        if (keyName.isBlank()) {
            return keyName
        }
        return keyName.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    private fun heatColor(percent: Float, locked: Boolean, tickCount: Int): Int {
        if (locked) {
            return if (tickCount % 20 < 10) 0x9FFF0000.toInt() else 0x9FFFFF00.toInt()
        }
        if (percent < 0.4f) {
            return 0x9FFFFFFF.toInt()
        }
        return if (percent <= 0.65f) {
            lerpColor((percent * 4f - 1.6f).coerceIn(0f, 1f), 0x9FFFFFFF.toInt(), 0x9FFFFF00.toInt())
        } else {
            lerpColor(((percent - 0.65f) / 0.35f).coerceIn(0f, 1f), 0x9FFFFF00.toInt(), 0x9FFF0000.toInt())
        }
    }

    private fun lerpColor(progress: Float, start: Int, end: Int): Int {
        val clamped = MathHelper.clamp(progress, 0f, 1f)
        val a = ((start ushr 24 and 0xFF) + ((end ushr 24 and 0xFF) - (start ushr 24 and 0xFF)) * clamped).toInt()
        val r = ((start ushr 16 and 0xFF) + ((end ushr 16 and 0xFF) - (start ushr 16 and 0xFF)) * clamped).toInt()
        val g = ((start ushr 8 and 0xFF) + ((end ushr 8 and 0xFF) - (start ushr 8 and 0xFF)) * clamped).toInt()
        val b = ((start and 0xFF) + ((end and 0xFF) - (start and 0xFF)) * clamped).toInt()
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}

package com.tacz.legacy.client.gui

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.item.gun.FireMode
import com.tacz.legacy.client.foundation.TACZAsciiFontHelper
import com.tacz.legacy.client.animation.screen.RefitTransform
import com.tacz.legacy.client.input.LegacyKeyBindings
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.application.refit.LegacyRefitInventorySlot
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessageLaserColor
import com.tacz.legacy.common.network.message.client.ClientMessageInstallVirtualAttachment
import com.tacz.legacy.common.network.message.client.ClientMessagePlayerFireSelect
import com.tacz.legacy.common.network.message.client.ClientMessageRefitGun
import com.tacz.legacy.common.network.message.client.ClientMessageRefitGunCreative
import com.tacz.legacy.common.network.message.client.ClientMessageUnloadAttachment
import com.tacz.legacy.common.resource.TACZAttachmentLaserConfigDefinition
import com.tacz.legacy.common.resource.TACZAttachmentModifierRegistry
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.item.LegacySlotAdapterHelper
import com.tacz.legacy.common.item.LegacyVariantHelper
import com.tacz.legacy.common.network.message.client.ClientMessageSetAttachmentVariant
import com.tacz.legacy.common.network.message.client.ClientMessageSetSlotAdapter
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZGunPropertyResolver
import com.tacz.legacy.common.resource.GunDataAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.client.renderer.Tessellator
import net.minecraft.client.renderer.vertex.DefaultVertexFormats
import net.minecraft.client.resources.I18n
import net.minecraft.client.settings.KeyBinding
import net.minecraft.client.util.ITooltipFlag
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextComponentTranslation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.input.Keyboard
import org.lwjgl.input.Mouse
import org.lwjgl.opengl.GL11
import java.awt.Color
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@SideOnly(Side.CLIENT)
internal class GunRefitScreen : GuiScreen() {
	private var currentPage: Int = 0
	private var selectedType: AttachmentType = AttachmentType.NONE
	private var gunOverviewSelected: Boolean = true

	private val slotButtons: MutableList<AttachmentSlotButton> = mutableListOf()
	private val inventoryButtons: MutableList<InventoryAttachmentButton> = mutableListOf()
	private val variantListButtons: MutableList<VariantListButton> = mutableListOf()
	private val adapterListButtons: MutableList<AdapterListButton> = mutableListOf()
	private var unloadButton: UnloadButton? = null
	private var pageUpButton: TurnPageButton? = null
	private var pageDownButton: TurnPageButton? = null
	private var hueSlider: ColorSliderButton? = null
	private var saturationSlider: ColorSliderButton? = null
	private var lockedYaw: Float? = null
	private var lockedPitch: Float? = null
	private var originalThirdPersonView: Int? = null

	init {
		RefitTransform.init()
	}

	override fun initGui() {
		if (handlingClick) {
			// 点击处理期间推迟重建，见 mouseClicked
			pendingInit = true
			return
		}
		super.initGui()
		buttonList.clear()
		slotButtons.clear()
		inventoryButtons.clear()
		variantListButtons.clear()
		adapterListButtons.clear()
		unloadButton = null
		pageUpButton = null
		pageDownButton = null
		hueSlider = null
		saturationSlider = null

		if (!canStayOpen()) {
			restoreViewFocusLock()
			mc.displayGuiScreen(null)
			return
		}

		captureAndApplyViewFocusLock()
		syncSelectionFromTransform()
		normalizeSelection()
		addTopButtons()
		addSlotButtons()
		addInventoryButtons()
		addLaserControls()
	}

	override fun doesGuiPauseGame(): Boolean = false

	private var handlingClick: Boolean = false
	private var pendingInit: Boolean = false

	override fun mouseClicked(mouseX: Int, mouseY: Int, mouseButton: Int) {
		// 原版 GuiScreen.mouseClicked 在 actionPerformed 后不会 break。若在遍历按钮时调用 initGui 重建按钮，
		// 新生成在同一位置的“下一页”按钮会被同一次点击连续触发，导致直接跳到最后一页。
		handlingClick = true
		try {
			super.mouseClicked(mouseX, mouseY, mouseButton)
		} finally {
			handlingClick = false
		}
		if (pendingInit) {
			pendingInit = false
			if (mc.currentScreen === this) {
				initGui()
			}
		}
	}

	override fun updateScreen() {
		super.updateScreen()
		if (!canStayOpen()) {
			restoreViewFocusLock()
			mc.displayGuiScreen(null)
			return
		}
		enforceViewAndInputFocusLock()
	}

	override fun handleMouseInput() {
		super.handleMouseInput()
		val wheel = Mouse.getEventDWheel()
		if (wheel == 0) {
			return
		}

		val mouseX = Mouse.getEventX() * width / mc.displayWidth
		val mouseY = height - Mouse.getEventY() * height / mc.displayHeight - 1
		val delta = if (wheel > 0) -1 else 1
		if (isMouseInAttachmentPanel(mouseX, mouseY)) {
			currentPage = (currentPage + delta).coerceIn(0, inventoryMaxPage())
			initGui()
			return
		}
		if (isMouseInSlotBar(mouseX, mouseY)) {
			cycleSlot(delta)
		}
	}

	override fun keyTyped(typedChar: Char, keyCode: Int) {
		when (keyCode) {
			Keyboard.KEY_ESCAPE, LegacyKeyBindings.REFIT.keyCode -> {
				mc.displayGuiScreen(null)
				return
			}

			Keyboard.KEY_TAB -> {
				HIDE_GUN_PROPERTY_PANEL = !HIDE_GUN_PROPERTY_PANEL
				initGui()
				return
			}
		}
		super.keyTyped(typedChar, keyCode)
	}

	override fun onGuiClosed() {
		val player = currentPlayer()
		val gunStack = currentGunStack()
		if (player != null && !gunStack.isEmpty && gunStack.item is IGun) {
			TACZNetworkHandler.sendToServer(ClientMessageLaserColor(gunStack, player.inventory.currentItem))
		}
		restoreViewFocusLock()
		super.onGuiClosed()
	}

	override fun actionPerformed(button: GuiButton) {
		when (button.id) {
			BUTTON_TOGGLE_PROPERTIES -> {
				HIDE_GUN_PROPERTY_PANEL = !HIDE_GUN_PROPERTY_PANEL
				initGui()
			}

			BUTTON_FIRE_SELECT -> {
				val player = currentPlayer() ?: return
				val gunStack = currentGunStack()
				val iGun = gunStack.item as? IGun ?: return
				val before = iGun.getFireMode(gunStack)
				IGunOperator.fromLivingEntity(player).fireSelect()
				if (before != iGun.getFireMode(gunStack)) {
					TACZNetworkHandler.sendToServer(ClientMessagePlayerFireSelect())
				}
				initGui()
			}
			BUTTON_PAGE_UP -> {
				currentPage = (currentPage - 1).coerceAtLeast(0)
				initGui()
			}

			BUTTON_PAGE_DOWN -> {
				currentPage = (currentPage + 1).coerceAtMost(inventoryMaxPage())
				initGui()
			}

			BUTTON_UNLOAD -> tryUnloadSelectedAttachment()

			in BUTTON_VARIANT_BASE until BUTTON_VARIANT_BASE + 1000 -> {
				val player = currentPlayer() ?: return
				variantListButtons.firstOrNull { it.id == button.id }?.let { vb ->
					TACZNetworkHandler.sendToServer(
						ClientMessageSetAttachmentVariant(player.inventory.currentItem, selectedType, vb.variantId),
					)
				}
			}

			in BUTTON_ADAPTER_BASE until BUTTON_ADAPTER_BASE + 1000 -> {
				val player = currentPlayer() ?: return
				adapterListButtons.firstOrNull { it.id == button.id }?.let { ab ->
					TACZNetworkHandler.sendToServer(
						ClientMessageSetSlotAdapter(player.inventory.currentItem, selectedType, ab.adapterId),
					)
				}
			}
			else -> {
				slotButtons.firstOrNull { it.id == button.id }?.let { slotButton ->
					if (!slotButton.isAllowed()) {
						changeSelectedType(AttachmentType.NONE)
					} else if (selectedType == slotButton.type) {
						changeSelectedType(AttachmentType.NONE)
					} else {
						changeSelectedType(slotButton.type)
					}
					return
				}
				inventoryButtons.firstOrNull { it.id == button.id }?.let { inventoryButton ->
					val player = currentPlayer() ?: return
					installCandidate(player, inventoryButton.candidate)
				}
			}
		}
	}

	override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
		val gunStack = currentGunStack()

		if (gunStack.isEmpty) {
			TACZAsciiFontHelper.drawCenteredStringWithShadow(fontRenderer, I18n.format("gui.tacz.gun_smith_table.refit.unavailable"), width / 2, 60, 0xFF6666)
			super.drawScreen(mouseX, mouseY, partialTicks)
			return
		}

		if (!HIDE_GUN_PROPERTY_PANEL) {
			// Like upstream, the expanded property diagram owns the upper-left information area.
			drawStatsPanel(mouseX, mouseY)
		} else {
			drawWorkbenchInfo()
		}

		// Refit overlays the held gun; the smithing-table atlas belongs only to its own screen.
		drawAttachmentPanelBackdrop()

		super.drawScreen(mouseX, mouseY, partialTicks)
		drawColorPreview()
		renderHoveredTooltips(mouseX, mouseY)
	}

	/**
	 * 用**本地快照**重算界面。
	 *
	 * 原名 `refreshFromServer()` 有误导性：它并不与服务端往返 —— 服务端只是发一个通知包
	 * （[com.tacz.legacy.common.network.message.event.ServerMessageRefreshRefitScreen]，
	 * 载荷只带失败原因码），真正的数据仍来自本地快照。改名以免后来的人把 GUI 重算
	 * 误当成服务端确认。
	 */
	fun refreshFromLocalSnapshot() {
		syncSelectionFromTransform()
		initGui()
	}

	fun triggerFocusedSmokeSelectType(): AttachmentType? {
		val player = currentPlayer() ?: return null
		val allowed = allowedAttachmentTypes()
		if (allowed.isEmpty()) {
			return null
		}
		val gunStack = currentGunStack()
		val preferred = focusedSmokePreferredAttachmentType()?.takeIf { type ->
			type != AttachmentType.NONE && allowed.contains(type) && (
				!LegacyGunRefitRuntime.displayedAttachment(gunStack, type).isEmpty || compatibleCandidates(player, type).isNotEmpty()
			)
		}
		val currentValid = selectedType.takeIf { type ->
			type != AttachmentType.NONE && (
				!LegacyGunRefitRuntime.displayedAttachment(gunStack, type).isEmpty || compatibleCandidates(player, type).isNotEmpty()
				)
		}
		val chosen = preferred
			?: currentValid
			?: allowed.firstOrNull { type ->
				!LegacyGunRefitRuntime.displayedAttachment(gunStack, type).isEmpty || compatibleCandidates(player, type).isNotEmpty()
			}
			?: allowed.firstOrNull()
			?: return null
		if (!changeSelectedType(chosen)) {
			return null
		}
		return chosen
	}

	fun triggerFocusedSmokeToggleProperties(): Boolean {
		val toggleButton = buttonList.firstOrNull { it.id == BUTTON_TOGGLE_PROPERTIES } ?: return HIDE_GUN_PROPERTY_PANEL
		actionPerformed(toggleButton)
		return HIDE_GUN_PROPERTY_PANEL
	}

	fun triggerFocusedSmokeInstallFirstCandidate(): ResourceLocation? {
		val preferredAttachmentId = focusedSmokePreferredAttachmentId()
		val player = currentPlayer()
		val preferredCandidate = if (player == null || preferredAttachmentId == null) {
			null
		} else {
			compatibleCandidates(player, selectedType).firstOrNull { candidate ->
				val attachment = candidate.stack.item as? IAttachment ?: return@firstOrNull false
				attachment.getAttachmentId(candidate.stack) == preferredAttachmentId
			}
		}
		if (player != null && preferredCandidate != null) {
			return installCandidate(player, preferredCandidate)
		}
		val button = when (selectedType) {
			AttachmentType.LASER -> inventoryButtons
				.asSequence()
				.mapNotNull { inventoryButton ->
					val attachment = inventoryButton.candidate.stack.item as? IAttachment ?: return@mapNotNull null
					val attachmentId = attachment.getAttachmentId(inventoryButton.candidate.stack)
					val laserConfig = TACZGunPackPresentation.resolveAttachmentLaserConfig(
						TACZGunPackRuntimeRegistry.getSnapshot(),
						attachmentId,
					) ?: return@mapNotNull null
					if (!laserConfig.canEdit) {
						return@mapNotNull null
					}
					Triple(inventoryButton, laserConfig.length, attachmentId.namespace.equals("tacz", ignoreCase = true))
				}
				.sortedWith(
					compareByDescending<Triple<InventoryAttachmentButton, Int, Boolean>> { it.third }
						.thenByDescending { it.second }
				)
				.map { it.first }
				.firstOrNull()
				?: inventoryButtons.firstOrNull()
			else -> inventoryButtons.firstOrNull()
		} ?: return null
		val attachmentId = (button.candidate.stack.item as? IAttachment)?.getAttachmentId(button.candidate.stack) ?: return null
		actionPerformed(button)
		return attachmentId
	}

	private fun installCandidate(player: EntityPlayerSP, candidate: RefitCandidate): ResourceLocation? {
		val attachmentId = (candidate.stack.item as? IAttachment)?.getAttachmentId(candidate.stack) ?: return null
		val slotIndex = candidate.inventorySlotIndex
		val gunSlot = player.inventory.currentItem
		val message = when {
			slotIndex != null -> ClientMessageRefitGun(slotIndex, gunSlot, selectedType)
			LegacyGunRefitRuntime.isVirtualOem(candidate.stack) -> {
				ClientMessageInstallVirtualAttachment(gunSlot, selectedType, attachmentId)
			}
			else -> ClientMessageRefitGunCreative(attachmentId, gunSlot, selectedType)
		}
		TACZNetworkHandler.sendToServer(message)
		return attachmentId
	}

	fun focusedSmokeSelectedAttachmentId(): ResourceLocation? {
		if (selectedType == AttachmentType.NONE) {
			return null
		}
		return currentIGun()?.getAttachmentId(currentGunStack(), selectedType)
	}

	fun triggerFocusedSmokeAdjustLaserPreview(): Int? {
		val currentColor = currentEditableLaserColor() ?: return null
		val hue = hueSlider ?: return null
		val saturation = saturationSlider ?: return null
		val targetColor = focusedSmokeTargetLaserColor(currentColor)
		val targetHsb = Color.RGBtoHSB(
			(targetColor shr 16) and 0xFF,
			(targetColor shr 8) and 0xFF,
			targetColor and 0xFF,
			null,
		)
		hue.setSliderValue(targetHsb[0].toDouble(), notify = false)
		saturation.setSliderValue(targetHsb[1].toDouble(), notify = false)
		applyLaserPreview()
		return currentEditableLaserColor()
	}

	private fun canStayOpen(): Boolean {
		val player = currentPlayer() ?: return false
		return !player.isSpectator && LegacyGunRefitRuntime.canOpenRefit(player.heldItemMainhand)
	}

	private fun currentPlayer(): EntityPlayerSP? = mc.player

	private fun currentGunStack(): ItemStack = currentPlayer()?.heldItemMainhand ?: ItemStack.EMPTY

	private fun currentIGun(): IGun? = IGun.getIGunOrNull(currentGunStack())

	private fun focusedSmokePreferredAttachmentType(): AttachmentType? {
		val raw = System.getProperty("tacz.focusedSmoke.refitType") ?: return null
		return AttachmentType.values().firstOrNull { type ->
			type.serializedName.equals(raw, ignoreCase = true) || type.name.equals(raw, ignoreCase = true)
		}
	}

	private fun focusedSmokePreferredAttachmentId(): ResourceLocation? {
		val raw = System.getProperty("tacz.focusedSmoke.refitAttachment") ?: return null
		return runCatching { ResourceLocation(raw.trim()) }.getOrNull()
	}

	private fun focusedSmokeTargetLaserColor(currentColor: Int): Int {
		val normalized = currentColor and 0xFFFFFF
		val magenta = 0xFF00FF
		val cyan = 0x00FFFF
		return if (colorDistanceSquared(normalized, magenta) >= colorDistanceSquared(normalized, cyan)) magenta else cyan
	}

	private fun colorDistanceSquared(first: Int, second: Int): Int {
		val dr = ((first shr 16) and 0xFF) - ((second shr 16) and 0xFF)
		val dg = ((first shr 8) and 0xFF) - ((second shr 8) and 0xFF)
		val db = (first and 0xFF) - (second and 0xFF)
		return dr * dr + dg * dg + db * db
	}

	private fun syncSelectionFromTransform() {
		val transformType = RefitTransform.getCurrentTransformType()
		if (transformType == AttachmentType.NONE) {
			selectedType = AttachmentType.NONE
			gunOverviewSelected = true
		} else {
			selectedType = transformType
			gunOverviewSelected = false
		}
	}

	private fun normalizeSelection() {
		val allowedTypes = allowedAttachmentTypes()
		if (allowedTypes.isEmpty()) {
			selectedType = AttachmentType.NONE
			gunOverviewSelected = true
			currentPage = 0
			return
		}
		if (selectedType != AttachmentType.NONE && selectedType !in allowedTypes) {
			selectedType = AttachmentType.NONE
			gunOverviewSelected = true
		}
		if (selectedType == AttachmentType.NONE) {
			gunOverviewSelected = true
		}
		currentPage = currentPage.coerceIn(0, inventoryMaxPage())
	}

	private fun allowedAttachmentTypes(): List<AttachmentType> {
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return emptyList()
		return SLOT_DISPLAY_ORDER.filter { type -> iGun.allowAttachmentType(gunStack, type) }
	}

	private fun cycleSlot(delta: Int) {
		val allowed = allowedAttachmentTypes()
		if (allowed.isEmpty()) {
			return
		}
		val currentIndex = allowed.indexOf(selectedType)
		val nextIndex = when {
			currentIndex < 0 -> if (delta > 0) 0 else allowed.lastIndex
			else -> floorMod(currentIndex + delta, allowed.size)
		}
		changeSelectedType(allowed[nextIndex])
	}

	private fun changeSelectedType(type: AttachmentType): Boolean {
		val targetType = if (type in allowedAttachmentTypes() || type == AttachmentType.NONE) type else AttachmentType.NONE
		if (selectedType == targetType && RefitTransform.getCurrentTransformType() == targetType) {
			gunOverviewSelected = targetType == AttachmentType.NONE
			currentPage = 0
			initGui()
			return true
		}
		if (!RefitTransform.changeRefitScreenView(targetType)) {
			return false
		}
		selectedType = targetType
		gunOverviewSelected = targetType == AttachmentType.NONE
		currentPage = 0
		initGui()
		return true
	}

	private fun addTopButtons() {
		if (HIDE_GUN_PROPERTY_PANEL) {
			addButton(
				RefitFlatButton(
					BUTTON_TOGGLE_PROPERTIES,
					11,
					11,
					288,
					16,
					I18n.format("gui.tacz.gun_refit.property_diagrams.show"),
				),
			)
		} else {
			addButton(
				RefitFlatButton(
					BUTTON_FIRE_SELECT,
					14,
					14,
					12,
					12,
					"S",
					listOf(I18n.format("gui.tacz.gun_refit.property_diagrams.fire_mode.switch")),
				),
			)
			addButton(
				RefitFlatButton(
					BUTTON_TOGGLE_PROPERTIES,
					11,
					hidePropertiesButtonY(),
					288,
					12,
					I18n.format("gui.tacz.gun_refit.property_diagrams.hide"),
				),
			)
		}
	}

	private fun addSlotButtons() {
		var x = width - SLOT_BAR_RIGHT_MARGIN - SLOT_SIZE
		SLOT_DISPLAY_ORDER.forEach { type ->
			val button = AttachmentSlotButton(BUTTON_SLOT_BASE + type.ordinal, x, SLOT_BAR_Y, type)
			slotButtons += button
			addButton(button)
			x -= SLOT_SIZE
		}
	}

	private fun addInventoryButtons() {
		if (selectedType == AttachmentType.NONE) {
			return
		}
		val player = currentPlayer() ?: return
		val allCandidates = compatibleCandidates(player)
		val pageStart = currentPage * CANDIDATES_PER_PAGE
		val pageItems = allCandidates.drop(pageStart).take(CANDIDATES_PER_PAGE)
		val startX = attachmentColumnLeft()
		val startY = attachmentColumnTop()

		if (currentPage > 0) {
			pageUpButton = addButton(
				TurnPageButton(
					BUTTON_PAGE_UP,
					startX,
					startY - 10,
					true,
					listOf(I18n.format("tooltip.tacz.page.previous")),
				),
			)
		}
		if (currentPage < inventoryMaxPage()) {
			pageDownButton = addButton(
				TurnPageButton(
					BUTTON_PAGE_DOWN,
					startX,
					startY + SLOT_SIZE * CANDIDATES_PER_PAGE + 2,
					false,
					listOf(I18n.format("tooltip.tacz.page.next")),
				),
			)
		}

		val iGun = currentIGun() ?: return
		val installed = iGun.getAttachment(currentGunStack(), selectedType)
		if (!installed.isEmpty) {
			slotButtons.firstOrNull { it.type == selectedType }?.let { slotButton ->
				unloadButton = addButton(UnloadButton(BUTTON_UNLOAD, slotButton.x + 5, slotButton.y + SLOT_SIZE + 2))
			}
		}
		// RES-03/04（对齐上游 GunRefitScreen addVariantButtons/addSlotAdapterButtons）：
		// 选中槽位后列出该附件的可用变体（有附件才有）与该槽位的可用适配器（空槽也可装）。
		addVariantAndAdapterListButtons(installed)

		pageItems.forEachIndexed { index, candidate ->
			val button = InventoryAttachmentButton(
				BUTTON_INVENTORY_BASE + index,
				startX,
				startY + index * SLOT_SIZE,
				candidate,
			)
			inventoryButtons += button
			addButton(button)
		}
	}

	/**
	 * RES-03/04（对齐上游 GunRefitScreen addVariantButtons/addSlotAdapterButtons）：
	 * 变体列表 = 该已装附件适用的全部变体 + 「标准」回退键；适配器列表 = 该槽位可用适配器
	 * + 「无适配器」键（与当前附件不兼容的键禁用并给 tooltip）。点击发对应 C2S，
	 * 服务端权威校验后经 RefreshRefitScreen 回刷本界面。
	 */
	private fun addVariantAndAdapterListButtons(installed: ItemStack) {
		if (selectedType == AttachmentType.NONE) {
			return
		}
		val player = currentPlayer() ?: return
		val gunStack = currentGunStack()
		val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()

		val hasAdapters = LegacySlotAdapterHelper.getAvailableSlotAdapters(snapshot, gunStack, selectedType).isNotEmpty()
		val adapterListX = attachmentColumnLeft() - ADAPTER_LIST_WIDTH - LIST_COLUMN_GAP
		val variantListX = if (hasAdapters) {
			adapterListX - ADAPTER_LIST_WIDTH - LIST_COLUMN_GAP
		} else {
			attachmentColumnLeft() - ADAPTER_LIST_WIDTH - LIST_COLUMN_GAP
		}

		val iAttachment = IAttachment.getIAttachmentOrNull(installed)
		val attachmentId = if (!installed.isEmpty) iAttachment?.getAttachmentId(installed) else null

		// ---- 变体列表（有已装附件才有；上游 addVariantButtons）----
		if (!installed.isEmpty && iAttachment != null) {
			val variants = snapshot.attachmentVariantIndices.entries
				.filter { TACZGunPackPresentation.attachmentVariantAppliesTo(snapshot, it.key, attachmentId!!) }
				.sortedBy { it.value.sort }
			if (variants.isNotEmpty()) {
				val current = LegacyVariantHelper.getVariant(installed)
				val defaultLabel = if (current == null) {
					"> " + I18n.format("gui.tacz.refit.variant_default")
				} else {
					I18n.format("gui.tacz.refit.variant_default")
				}
				val defaultButton = VariantListButton(
					BUTTON_VARIANT_BASE + variantListButtons.size,
					variantListX,
					attachmentColumnTop(),
					null,
					defaultLabel,
				)
				variantListButtons += defaultButton
				addButton(defaultButton)
				var currentY = attachmentColumnTop() + VARIANT_BUTTON_HEIGHT + VARIANT_BUTTON_SPACING
				for ((variantId, definition) in variants) {
					val name = I18n.format(definition.name)
					val label = if (variantId == current) "> " + name else name
					val tooltip = definition.tooltip?.let { listOf(I18n.format(it)) } ?: emptyList()
					val button = VariantListButton(
						BUTTON_VARIANT_BASE + variantListButtons.size,
						variantListX,
						currentY,
						variantId,
						label,
						tooltip,
					)
					variantListButtons += button
					addButton(button)
					currentY += VARIANT_BUTTON_HEIGHT + VARIANT_BUTTON_SPACING
				}
			}
		}

		// ---- 适配器列表（空槽也可装；上游 addSlotAdapterButtons）----
		val adapters = LegacySlotAdapterHelper.getAvailableSlotAdapters(snapshot, gunStack, selectedType)
		if (adapters.isEmpty()) {
			return
		}
		val currentAdapter = LegacySlotAdapterHelper.getSelectedAvailableSlotAdapter(snapshot, gunStack, selectedType)
		var adapterY = attachmentColumnTop()
		val noneLabel = if (currentAdapter == null) {
			"> " + I18n.format("gui.tacz.refit.adapter_none")
		} else {
			I18n.format("gui.tacz.refit.adapter_none")
		}
		val noneButton = AdapterListButton(
			BUTTON_ADAPTER_BASE + adapterListButtons.size,
			adapterListX,
			adapterY,
			null,
			noneLabel,
		)
		if (attachmentId != null && !LegacySlotAdapterHelper.allowsDirectAttachment(snapshot, gunStack, attachmentId)) {
			noneButton.enabled = false
			noneButton.tooltipLines = listOf(I18n.format("gui.tacz.refit.adapter_requires_unload"))
		}
		adapterListButtons += noneButton
		addButton(noneButton)
		adapterY += VARIANT_BUTTON_HEIGHT + VARIANT_BUTTON_SPACING
		for ((adapterId, definition) in adapters) {
			val name = I18n.format(definition.name)
			val label = if (adapterId == currentAdapter) "> " + name else name
			val button = AdapterListButton(
				BUTTON_ADAPTER_BASE + adapterListButtons.size,
				adapterListX,
				adapterY,
				adapterId,
				label,
			)
			val compatible = attachmentId == null || LegacySlotAdapterHelper.adapterAllowsAttachment(snapshot, definition, attachmentId)
			if (!compatible) {
				button.enabled = false
				button.tooltipLines = listOf(I18n.format("gui.tacz.refit.adapter_requires_unload"))
			}
			adapterListButtons += button
			addButton(button)
			adapterY += VARIANT_BUTTON_HEIGHT + VARIANT_BUTTON_SPACING
		}
	}

	private fun addLaserControls() {
		val currentColor = currentEditableLaserColor() ?: return
		val hsb = Color.RGBtoHSB(
			(currentColor shr 16) and 0xFF,
			(currentColor shr 8) and 0xFF,
			currentColor and 0xFF,
			null,
		)
		hueSlider = addButton(
			ColorSliderButton(BUTTON_HUE_SLIDER, width - 140, height - 64, 120, hsb[0].toDouble()) {
				applyLaserPreview()
			},
		)
		saturationSlider = addButton(
			ColorSliderButton(BUTTON_SATURATION_SLIDER, width - 140, height - 48, 120, hsb[1].toDouble()) {
				applyLaserPreview()
			},
		)
	}

	private fun drawWorkbenchInfo() {
		val gunStack = currentGunStack()
		val fireModeText = I18n.format("gui.tacz.gun_refit.property_diagrams.fire_mode") + fireModeText(currentIGun()?.getFireMode(gunStack) ?: FireMode.UNKNOWN)
		val currentAttachment = if (selectedType == AttachmentType.NONE) ItemStack.EMPTY else LegacyGunRefitRuntime.displayedAttachment(gunStack, selectedType)
		val currentAttachmentName = when {
			selectedType == AttachmentType.NONE -> I18n.format("tooltip.tacz.attachment.none")
			currentAttachment.isEmpty -> I18n.format("tooltip.tacz.attachment.none")
			else -> currentAttachment.displayName
		}
		val slotLabel = if (selectedType == AttachmentType.NONE) I18n.format("tooltip.tacz.attachment.none") else attachmentTypeLabel(selectedType)
		TACZAsciiFontHelper.drawStringWithShadow(fontRenderer, fireModeText, 24f, 50f, 0xEAEAEA)
		TACZAsciiFontHelper.drawStringWithShadow(fontRenderer, "$slotLabel: $currentAttachmentName", 24f, 62f, 0xD7E6FF)
	}

	private fun drawAttachmentPanelBackdrop() {
		val left = attachmentPanelLeft()
		val right = attachmentPanelRight()
		val top = attachmentPanelTop()
		val bottom = attachmentPanelBottom()
		drawPanel(left, top, right, bottom)

		val header = if (selectedType == AttachmentType.NONE) I18n.format("key.tacz.refit.desc") else attachmentTypeLabel(selectedType)
		val pageText = if (selectedType == AttachmentType.NONE) "" else "${currentPage + 1}/${inventoryMaxPage() + 1}"
		TACZAsciiFontHelper.drawStringWithShadow(fontRenderer, header, (left + 8).toFloat(), (top + 8).toFloat(), 0xE9E9E9)
		if (pageText.isNotBlank()) {
			TACZAsciiFontHelper.drawStringWithShadow(fontRenderer, pageText, (right - 64).toFloat(), (top + 8).toFloat(), 0xC7D3EA)
		}

		if (selectedType != AttachmentType.NONE) {
			val attachment = LegacyGunRefitRuntime.displayedAttachment(currentGunStack(), selectedType)
			if (!attachment.isEmpty) {
				drawGuiStackIcon(attachment, left + 8, top + 24)
			}
			val currentAttachmentName = if (attachment.isEmpty) I18n.format("tooltip.tacz.attachment.none") else attachment.displayName
			TACZAsciiFontHelper.drawStringWithShadow(
				fontRenderer,
				TACZAsciiFontHelper.trimStringToWidth(fontRenderer, currentAttachmentName, ATTACHMENT_PANEL_WIDTH - 36),
				(left + 30).toFloat(),
				(top + 29).toFloat(),
				0xD7E6FF,
			)
		}

		if (selectedType != AttachmentType.NONE && inventoryButtons.isEmpty()) {
			TACZAsciiFontHelper.drawCenteredStringWithShadow(fontRenderer, I18n.format("tooltip.tacz.attachment.none"), left + ATTACHMENT_PANEL_WIDTH / 2, top + 82, 0xFF8888)
		}
	}

	private fun drawStatsPanel(mouseX: Int, mouseY: Int) {
		val gunStack = currentGunStack()
		val rawStats = computeRawStats(gunStack) ?: return
		val installedStats = computeStats(gunStack) ?: return
		// A08：候选差值=悬停配件装上后的状态；未悬停时 current=已装配件态（白条=枪 data 原始值，
		// 差值段即"已装配件加成"，与上游 GunPropertyDiagrams defaultLength/modifierLength 同语义）。
		val candidateStack = inventoryButtons.firstOrNull { it.contains(mouseX, mouseY) }?.candidate?.stack
		val candidateStats = candidateStack?.let(::buildPreviewGunStack)?.let(::computeStats)
		val previewStats = candidateStats ?: installedStats

		val panelLeft = 11
		val panelTop = 11
		val panelWidth = 288
		val nameTextX = panelLeft + 5
		val barX = panelLeft + 83
		val barWidth = 120
		val valueX = panelLeft + 210

		val rows = buildStatRows(gunStack, rawStats, installedStats, previewStats, candidateStack)
		val panelHeight = propertyDiagramHeight(rows.size)
		drawRect(panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight, 0xAF222222.toInt())
		val fireModeLine = I18n.format("gui.tacz.gun_refit.property_diagrams.fire_mode") + fireModeText(installedStats.fireMode)
		TACZAsciiFontHelper.drawStringWithShadow(fontRenderer, fireModeLine, (nameTextX + 12).toFloat(), (panelTop + 5).toFloat(), 0xCCCCCC)
		rows.forEachIndexed { index, row ->
			drawStatRow(row, nameTextX, panelTop + 15 + index * 10, barX, barWidth, valueX)
		}
	}

	/** A08：状态快照映射（raw/installed/candidate 共用一份换算；膛内弹+1 同上游弹容口径）。 */
	private fun buildStatRows(
		gunStack: ItemStack,
		raw: ComputedStats,
		installed: ComputedStats,
		preview: ComputedStats,
		candidateStack: ItemStack?,
	): List<com.tacz.legacy.client.gui.RefitStatRow> {
		val iGun = IGun.getIGunOrNull(gunStack)
		val gunId = iGun?.getGunId(gunStack)
		val boltOpen = gunId?.let { GunDataAccessor.getGunData(it)?.boltType == com.tacz.legacy.common.resource.BoltType.OPEN_BOLT } ?: true
		val barrelBonus = if (iGun != null && iGun.hasBulletInBarrel(gunStack) && !boltOpen) 1 else 0
		fun toSnapshot(stats: ComputedStats, capacityBase: Int, capacityCurrent: Int) = com.tacz.legacy.client.gui.RefitStatSnapshot(
			useInventoryAmmo = iGun?.useInventoryAmmo(gunStack) ?: false,
			ammoCapacityBase = capacityBase + barrelBonus,
			ammoCapacityCurrent = capacityCurrent + barrelBonus,
			sprintTime = stats.sprintTime,
			adsTime = stats.adsTime,
			rpm = stats.rpm,
			damage = stats.damage,
			ammoSpeed = stats.ammoSpeed,
			armorIgnorePercent = stats.armorIgnorePercent,
			headShotMultiplier = stats.headShotMultiplier,
			hipfireInaccuracy = stats.hipfireInaccuracy,
			sneakInaccuracy = stats.sneakInaccuracy,
			lieInaccuracy = stats.lieInaccuracy,
			aimInaccuracy = stats.aimInaccuracy,
			knockback = stats.knockback,
			pierce = stats.pierce,
			effectiveRange = stats.effectiveRange,
			recoilPitch = stats.recoilPitch,
			recoilYaw = stats.recoilYaw,
			weight = stats.weight,
			globalBulletSpeedModifier = LegacyConfigManager.common.globalBulletSpeedModifier.toFloat(),
		)
		// 弹容拆分：raw 侧无配件（=基准）；installed/candidate 各按自己的枪态取含配件值。
		val (rawCapacityBase, installedCapacity) = LegacyGunRefitRuntime.computeAmmoCapacityParts(gunStack)
		val previewParts = candidateStack?.let(::buildPreviewGunStack)?.let(LegacyGunRefitRuntime::computeAmmoCapacityParts)
			?: (rawCapacityBase to installedCapacity)
		val rawSnapshot = toSnapshot(raw, rawCapacityBase, rawCapacityBase)
		val installedSnapshot = toSnapshot(installed, rawCapacityBase, installedCapacity)
		val previewSnapshot = if (candidateStack != null) {
			toSnapshot(preview, rawCapacityBase, previewParts.second)
		} else {
			null
		}
		return com.tacz.legacy.client.gui.RefitStatRows.buildRows(rawSnapshot, installedSnapshot, previewSnapshot)
	}

	private fun drawStatRow(row: com.tacz.legacy.client.gui.RefitStatRow, x: Int, y: Int, barX: Int, barWidth: Int, valueX: Int) {
		TACZAsciiFontHelper.drawStringWithShadow(fontRenderer, I18n.format(row.labelKey), x.toFloat(), y.toFloat(), 0xCCCCCC)
		val barY = y + 2
		if (row.invRow) {
			// 背包直读（上游 useInventoryAmmo 分支）：满条 + INV 文本，无差值
			drawRect(barX, barY, barX + barWidth, barY + 4, 0xFF000000.toInt())
			drawRect(barX, barY, barX + barWidth, barY + 4, 0xFFFFFFFF.toInt())
			TACZAsciiFontHelper.drawStringWithShadow(fontRenderer, row.valueText, valueX.toFloat(), y.toFloat(), 0xCCCCCC)
			return
		}
		val baseRatio = normalizedRatio(row.base, row.maxValue, row.lowerIsBetter)
		val currentRatio = normalizedRatio(row.current, row.maxValue, row.lowerIsBetter)
		val baseFill = (barWidth * baseRatio).toInt().coerceIn(0, barWidth)
		val currentFill = (barWidth * currentRatio).toInt().coerceIn(0, barWidth)

		drawRect(barX, barY, barX + barWidth, barY + 4, 0xFF000000.toInt())
		drawRect(barX, barY, barX + baseFill, barY + 4, 0xFFFFFFFF.toInt())
		if (currentFill != baseFill) {
			val start = minOf(baseFill, currentFill)
			val end = maxOf(baseFill, currentFill)
			val improved = currentFill > baseFill
			val deltaColor = if (improved) 0xFF55FF55.toInt() else 0xFFFF5555.toInt()
			drawRect(barX + start, barY, barX + end, barY + 4, deltaColor)
		}

		TACZAsciiFontHelper.drawStringWithShadow(fontRenderer, row.valueText, valueX.toFloat(), y.toFloat(), 0xCCCCCC)
	}

	private fun drawColorPreview() {
		val currentColor = currentEditableLaserColor() ?: return
		val left = width - 140
		val top = height - 66
		TACZAsciiFontHelper.drawStringWithShadow(fontRenderer, "H", (left - 12).toFloat(), (top + 4).toFloat(), 0xF3EFE0)
		TACZAsciiFontHelper.drawStringWithShadow(fontRenderer, "S", (left - 12).toFloat(), (top + 20).toFloat(), 0xF3EFE0)
		drawRect(left + 124, top + 2, left + 140, top + 18, 0xFF000000.toInt() or (currentColor and 0xFFFFFF))
	}

	private fun renderHoveredTooltips(mouseX: Int, mouseY: Int) {
		buttonList.asSequence()
			.filterIsInstance<RefitTooltipButton>()
			.firstOrNull { it.contains(mouseX, mouseY) && it.tooltipLines.isNotEmpty() }
			?.let {
				TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, it.tooltipLines, Runnable { drawHoveringText(it.tooltipLines, mouseX, mouseY) })
				return
			}

		slotButtons.firstOrNull { it.contains(mouseX, mouseY) }?.let { button ->
			val stack = button.displayedAttachment()
			if (!stack.isEmpty) {
				val tooltipFlag = if (mc.gameSettings.advancedItemTooltips) ITooltipFlag.TooltipFlags.ADVANCED else ITooltipFlag.TooltipFlags.NORMAL
				val tooltipLines = stack.getTooltip(mc.player, tooltipFlag)
				TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, tooltipLines, Runnable { renderToolTip(stack, mouseX, mouseY) })
			} else {
				val lines = listOf(attachmentTypeLabel(button.type))
				TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, lines, Runnable { drawHoveringText(lines, mouseX, mouseY) })
			}
			return
		}

		inventoryButtons.firstOrNull { it.contains(mouseX, mouseY) }?.let { button ->
			val lines = buildCandidateTooltip(button.candidate)
			TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, lines, Runnable { drawHoveringText(lines, mouseX, mouseY) })
			return
		}
	}

	private fun buildCandidateTooltip(candidate: RefitCandidate): List<String> {
		val player = currentPlayer()
		val lines = candidate.stack.getTooltip(player, ITooltipFlag.TooltipFlags.NORMAL).toMutableList()
		val currentStats = computeStats(currentGunStack()) ?: return lines
		val previewStats = computeStats(buildPreviewGunStack(candidate.stack)) ?: return lines
		appendDeltaLine(lines, I18n.format("gui.tacz.gun_refit.property_diagrams.ammo_capacity"), currentStats.ammoCapacity, previewStats.ammoCapacity, "")
		appendDeltaLine(lines, I18n.format("gui.tacz.gun_refit.property_diagrams.damage"), currentStats.damage, previewStats.damage, "")
		appendDeltaLine(lines, I18n.format("gui.tacz.gun_refit.property_diagrams.ammo_speed"), currentStats.ammoSpeed, previewStats.ammoSpeed, "m/s")
		appendDeltaLine(lines, I18n.format("gui.tacz.gun_refit.property_diagrams.armor_ignore"), currentStats.armorIgnorePercent, previewStats.armorIgnorePercent, "%")
		appendDeltaLine(lines, I18n.format("gui.tacz.gun_refit.property_diagrams.head_shot"), currentStats.headShotMultiplier, previewStats.headShotMultiplier, "x")
		appendDeltaLine(lines, I18n.format("gui.tacz.gun_refit.property_diagrams.hipfire_inaccuracy"), currentStats.hipfireInaccuracy, previewStats.hipfireInaccuracy, "", lowerIsBetter = true)
		appendDeltaLine(lines, I18n.format("gui.tacz.gun_refit.property_diagrams.aim_inaccuracy"), currentStats.aimInaccuracy, previewStats.aimInaccuracy, "", lowerIsBetter = true)
		appendDeltaLine(lines, I18n.format("gui.tacz.gun_refit.property_diagrams.pitch"), currentStats.recoilPitch, previewStats.recoilPitch, "", lowerIsBetter = true)
		appendDeltaLine(lines, I18n.format("gui.tacz.gun_refit.property_diagrams.yaw"), currentStats.recoilYaw, previewStats.recoilYaw, "", lowerIsBetter = true)
		appendDeltaLine(lines, I18n.format("gui.tacz.gun_refit.property_diagrams.weight"), currentStats.weight, previewStats.weight, "", lowerIsBetter = true)
		return lines
	}

	private fun appendDeltaLine(lines: MutableList<String>, label: String, before: Float, after: Float, unit: String, lowerIsBetter: Boolean = false) {
		val delta = after - before
		if (abs(delta) < 0.0001f) {
			return
		}
		val positive = isPositiveDelta(lowerIsBetter, delta)
		val sign = if (delta > 0f) "+" else ""
		val color = if (positive) "§a" else "§c"
		lines += "$color$label $sign${formatNumber(delta)}$unit"
	}

	private fun hoveredPreviewGunStack(mouseX: Int, mouseY: Int): ItemStack {
		val hoveredAttachment = inventoryButtons.firstOrNull { it.contains(mouseX, mouseY) }?.candidate?.stack
		return hoveredAttachment?.let(::buildPreviewGunStack) ?: currentGunStack()
	}

	private fun buildPreviewGunStack(attachmentStack: ItemStack): ItemStack {
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return gunStack
		if (selectedType == AttachmentType.NONE || !iGun.allowAttachment(gunStack, attachmentStack)) {
			return gunStack
		}
		val preview = gunStack.copy()
		iGun.installAttachment(preview, attachmentStack.copy())
		return preview
	}

	private fun compatibleCandidates(player: EntityPlayerSP, type: AttachmentType = selectedType): List<RefitCandidate> {
		if (type == AttachmentType.NONE) {
			return emptyList()
		}
		if (player.capabilities.isCreativeMode) {
			return LegacyGunRefitRuntime.compatibleCreativeAttachments(currentGunStack(), type)
				.map { stack -> RefitCandidate(stack = stack) }
		}
		val slots = (0 until player.inventory.sizeInventory)
			.asSequence()
			.filter { slotIndex -> slotIndex != player.inventory.currentItem }
			.map { slotIndex -> LegacyRefitInventorySlot(slotIndex, player.inventory.getStackInSlot(slotIndex)) }
			.toList()
		val gunStack = currentGunStack()
		val inventoryCandidates = LegacyGunRefitRuntime.compatibleInventorySlots(gunStack, type, slots)
			.map { slot -> RefitCandidate(stack = slot.stack, inventorySlotIndex = slot.slotIndex) }
		val inventoryIds = inventoryCandidates.mapNotNull { candidate ->
			IAttachment.getIAttachmentOrNull(candidate.stack)?.getAttachmentId(candidate.stack)
		}.toSet()
		val virtualCandidates = LegacyGunRefitRuntime.compatibleVirtualAttachments(gunStack, type, inventoryIds)
			.map { stack -> RefitCandidate(stack) }
		val attachments = TACZGunPackRuntimeRegistry.getSnapshot().attachments
		return (inventoryCandidates + virtualCandidates).sortedBy { candidate ->
			val id = IAttachment.getIAttachmentOrNull(candidate.stack)?.getAttachmentId(candidate.stack)
			if (id != null && attachments[id]?.index?.builtinAttachment == true) 0 else 1
		}
	}

	private fun inventoryMaxPage(): Int {
		val player = currentPlayer() ?: return 0
		val total = compatibleCandidates(player).size
		return ((total - 1).coerceAtLeast(0)) / CANDIDATES_PER_PAGE
	}

	private fun tryUnloadSelectedAttachment() {
		val player = currentPlayer() ?: return
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return
		val attachment = iGun.getAttachment(gunStack, selectedType)
		if (attachment.isEmpty) {
			return
		}
		if (!player.capabilities.isCreativeMode && !LegacyGunRefitRuntime.isVirtualOem(attachment) &&
			player.inventory.getFirstEmptyStack() == -1
		) {
			player.sendMessage(TextComponentTranslation("gui.tacz.gun_refit.unload.no_space"))
			return
		}
		TACZNetworkHandler.sendToServer(ClientMessageUnloadAttachment(player.inventory.currentItem, selectedType))
	}

	private fun currentLaserConfig(): TACZAttachmentLaserConfigDefinition? {
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return null
		val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
		if (selectedType == AttachmentType.NONE) {
			return TACZGunPackPresentation.resolveGunLaserConfig(snapshot, iGun.getGunId(gunStack))
		}
		val attachment = iGun.getAttachment(gunStack, selectedType)
		val iAttachment = IAttachment.getIAttachmentOrNull(attachment) ?: return null
		return TACZGunPackPresentation.resolveAttachmentLaserConfig(snapshot, iAttachment.getAttachmentId(attachment))
	}

	private fun currentEditableLaserColor(): Int? {
		val config = currentLaserConfig()?.takeIf(TACZAttachmentLaserConfigDefinition::canEdit) ?: return null
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return null
		if (selectedType == AttachmentType.NONE) {
			return if (iGun.hasCustomLaserColor(gunStack)) iGun.getLaserColor(gunStack) else config.defaultColor
		}
		val attachment = iGun.getAttachment(gunStack, selectedType)
		val iAttachment = IAttachment.getIAttachmentOrNull(attachment) ?: return null
		return if (iAttachment.hasCustomLaserColor(attachment)) iAttachment.getLaserColor(attachment) else config.defaultColor
	}

	private fun applyLaserPreview() {
		val gunStack = currentGunStack()
		val iGun = currentIGun() ?: return
		val hue = hueSlider?.sliderValue ?: return
		val saturation = saturationSlider?.sliderValue ?: return
		val color = Color.HSBtoRGB(hue.toFloat(), saturation.toFloat(), 1.0f)
		if (selectedType == AttachmentType.NONE) {
			iGun.setLaserColor(gunStack, color)
			return
		}
		val attachment = iGun.getAttachment(gunStack, selectedType)
		val iAttachment = IAttachment.getIAttachmentOrNull(attachment) ?: return
		iAttachment.setLaserColor(attachment, color)
		iGun.installAttachment(gunStack, attachment)
	}

	private fun computeStats(gunStack: ItemStack): ComputedStats? {
		return computeStatsInternal(gunStack, applyAttachmentModifiers = true)
	}

	/**
	 * A08：无配件基准快照（上游 GunPropertyDiagrams 的 defaultPercent 取枪 data 原始值，
	 * modifier 差值=已装配件态-原始值；本侧属性图同语义需要 raw 侧数据）。
	 */
	private fun computeRawStats(gunStack: ItemStack): ComputedStats? {
		return computeStatsInternal(gunStack, applyAttachmentModifiers = false)
	}

	private fun computeStatsInternal(gunStack: ItemStack, applyAttachmentModifiers: Boolean): ComputedStats? {
		val iGun = IGun.getIGunOrNull(gunStack) ?: return null
		val gunId = iGun.getGunId(gunStack)
		val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
		val gunEntry = snapshot.guns[gunId] ?: return null
		val gunData = GunDataAccessor.getGunData(gunId) ?: return null
		val fireMode = iGun.getFireMode(gunStack)
		// 兼容层 ③ C5：复用 resolver 的解析，避免 GUI 与玩法对 fire_mode_adjust 的理解不一致
		val adjust = TACZGunPropertyResolver.parseFireModeAdjust(gunEntry.data.raw, fireMode)
		val attachmentIds = SLOT_DISPLAY_ORDER.mapNotNull { type ->
			val installed = iGun.getAttachmentId(gunStack, type)
			when {
				installed != DefaultAssets.EMPTY_ATTACHMENT_ID -> installed
				else -> iGun.getBuiltInAttachmentId(gunStack, type).takeIf { it != DefaultAssets.EMPTY_ATTACHMENT_ID }
			}
		}
		// A08 raw 侧：无配件基准不收集 modifier（attachmentIds 保留给弹药等其它消费路径）
		val modifierIds = if (applyAttachmentModifiers) attachmentIds else emptyList()

		// exclusive_attachments: 枪为特定配件指派的独占属性覆盖
		// 兼容层 ③ C1-1：collect* 逻辑统一收敛到 TACZGunPropertyResolver，GUI 与玩法共用同一实现
		val exclusiveMap = gunEntry.data.exclusiveAttachments
		val adsModifiers = TACZGunPropertyResolver.collectNumericModifiers(snapshot, modifierIds, "ads", exclusiveMap)
		val rpmModifiers = TACZGunPropertyResolver.collectNumericModifiers(snapshot, modifierIds, "rpm", exclusiveMap)
		val damageModifiers = TACZGunPropertyResolver.collectNumericModifiers(snapshot, modifierIds, "damage", exclusiveMap)
		val ammoSpeedModifiers = TACZGunPropertyResolver.collectNumericModifiers(snapshot, modifierIds, "ammo_speed", exclusiveMap)
		val armorIgnoreModifiers = TACZGunPropertyResolver.collectNumericModifiers(snapshot, modifierIds, "armor_ignore", exclusiveMap)
		val headShotModifiers = TACZGunPropertyResolver.collectNumericModifiers(snapshot, modifierIds, "head_shot", exclusiveMap)
		val weightModifiers = TACZGunPropertyResolver.collectNumericModifiers(snapshot, modifierIds, "weight_modifier", exclusiveMap)
		val knockbackModifiers = TACZGunPropertyResolver.collectNumericModifiers(snapshot, modifierIds, "knockback", exclusiveMap)
		val pierceModifiers = TACZGunPropertyResolver.collectNumericModifiers(snapshot, modifierIds, "pierce", exclusiveMap)
		val effectiveRangeModifiers = TACZGunPropertyResolver.collectNumericModifiers(snapshot, modifierIds, "effective_range", exclusiveMap)
		val inaccuracyModifiers = if (applyAttachmentModifiers) {
			TACZGunPropertyResolver.collectInaccuracyModifiers(snapshot, modifierIds, exclusiveMap)
		} else {
			emptyList()
		}
		val recoilModifiers = if (applyAttachmentModifiers) {
			TACZGunPropertyResolver.collectRecoilModifiers(snapshot, modifierIds, exclusiveMap)
		} else {
			emptyList()
		}
		val inaccuracyDefaults = TACZGunPropertyResolver.parseInaccuracyDefaults(
			gunEntry.data.raw,
			adjust.otherInaccuracy,
			adjust.aimInaccuracy,
		)
		val recoilDefaults = parseRecoilDefaults(gunEntry.data.raw)
		val recoilCache = TACZAttachmentModifierRegistry.evalRecoil(recoilModifiers, recoilDefaults.first, recoilDefaults.second)
		val finalInaccuracy = TACZAttachmentModifierRegistry.evalInaccuracy(inaccuracyModifiers, inaccuracyDefaults)

		val ammoSpeedBase = gunData.bulletData.speed + adjust.ammoSpeed
		val damageBase = gunData.bulletData.damage + adjust.damage
		val armorIgnoreBase = (gunData.bulletData.extraDamageData?.armorIgnore ?: 0f) + adjust.armorIgnore
		val headShotBase = (gunData.bulletData.extraDamageData?.headShotMultiplier ?: 1.0f) + adjust.headShot
		val rpmBase = (gunData.roundsPerMinute + adjust.rpm).coerceAtLeast(0)
		// A08：effective_range 基准=距离衰减曲线第一段（上游 EffectiveRangeModifier.initCache；
		// 无曲线=占位大值，展示层收敛满格）
		val effectiveRangeBase = gunData.bulletData.extraDamageData?.damageAdjust?.firstOrNull()?.distance?.toFloat()
			?: RefitStatRows.EFFECTIVE_RANGE_UNSET
		val knockbackBase = gunData.bulletData.knockback + adjust.knockback
		val pierceBase = gunData.bulletData.pierce.toFloat()

		if (!applyAttachmentModifiers) {
			return ComputedStats(
				fireMode = fireMode,
				ammoCapacity = LegacyGunRefitRuntime.computeAmmoCapacity(gunStack).toFloat(),
				sprintTime = gunData.sprintTimeS.coerceAtLeast(0f),
				adsTime = gunData.aimTimeS.coerceAtLeast(0f),
				rpm = rpmBase.toFloat(),
				damage = damageBase.coerceAtLeast(0f),
				ammoSpeed = ammoSpeedBase.coerceAtLeast(0f),
				armorIgnorePercent = armorIgnoreBase.coerceAtLeast(0f) * 100.0f,
				headShotMultiplier = headShotBase.coerceAtLeast(0f),
				hipfireInaccuracy = (inaccuracyDefaults["stand"] ?: 0f).coerceAtLeast(0f),
				sneakInaccuracy = (inaccuracyDefaults["sneak"] ?: 0f).coerceAtLeast(0f),
				lieInaccuracy = (inaccuracyDefaults["lie"] ?: 0f).coerceAtLeast(0f),
				aimInaccuracy = (inaccuracyDefaults["aim"] ?: 0f).coerceAtLeast(0f),
				knockback = knockbackBase.coerceAtLeast(0f),
				pierce = pierceBase,
				effectiveRange = effectiveRangeBase,
				recoilPitch = recoilDefaults.first.coerceAtLeast(0f),
				recoilYaw = recoilDefaults.second.coerceAtLeast(0f),
				weight = gunEntry.data.weight.coerceAtLeast(0f),
			)
		}

		return ComputedStats(
			fireMode = fireMode,
			ammoCapacity = LegacyGunRefitRuntime.computeAmmoCapacity(gunStack).toFloat(),
			sprintTime = gunData.sprintTimeS.coerceAtLeast(0f),
			adsTime = TACZAttachmentModifierRegistry.evalNumeric(adsModifiers, gunData.aimTimeS.toDouble()).toFloat().coerceAtLeast(0f),
			rpm = TACZAttachmentModifierRegistry.evalNumeric(rpmModifiers, rpmBase.toDouble()).toFloat().coerceAtLeast(0f),
			damage = TACZAttachmentModifierRegistry.evalNumeric(damageModifiers, damageBase.toDouble()).toFloat().coerceAtLeast(0f),
			ammoSpeed = TACZAttachmentModifierRegistry.evalNumeric(ammoSpeedModifiers, ammoSpeedBase.toDouble()).toFloat().coerceAtLeast(0f),
			armorIgnorePercent = (TACZAttachmentModifierRegistry.evalNumeric(armorIgnoreModifiers, armorIgnoreBase.toDouble()).toFloat() * 100.0f).coerceAtLeast(0f),
			headShotMultiplier = TACZAttachmentModifierRegistry.evalNumeric(headShotModifiers, headShotBase.toDouble()).toFloat().coerceAtLeast(0f),
			hipfireInaccuracy = (finalInaccuracy["stand"] ?: 0f).coerceAtLeast(0f),
			sneakInaccuracy = (finalInaccuracy["sneak"] ?: 0f).coerceAtLeast(0f),
			lieInaccuracy = (finalInaccuracy["lie"] ?: 0f).coerceAtLeast(0f),
			aimInaccuracy = (finalInaccuracy["aim"] ?: 0f).coerceAtLeast(0f),
			recoilPitch = recoilCache.left().eval(recoilDefaults.first.toDouble()).toFloat().coerceAtLeast(0f),
			recoilYaw = recoilCache.right().eval(recoilDefaults.second.toDouble()).toFloat().coerceAtLeast(0f),
			weight = TACZAttachmentModifierRegistry.evalNumeric(weightModifiers, gunEntry.data.weight.toDouble()).toFloat().coerceAtLeast(0f),
			knockback = TACZAttachmentModifierRegistry.evalNumeric(knockbackModifiers, knockbackBase.toDouble()).toFloat().coerceAtLeast(0f),
			pierce = TACZAttachmentModifierRegistry.evalNumeric(pierceModifiers, pierceBase.toDouble()).toFloat().coerceAtLeast(0f),
			effectiveRange = TACZAttachmentModifierRegistry.evalNumeric(effectiveRangeModifiers, effectiveRangeBase.toDouble())
				.toFloat().coerceAtLeast(0f),
		)
	}

	// 与玩法共用同一份缺省值（审计 08 改动 1 要点 5）：旧实现把缺省当 0，
	// 枪 data 未写 inaccuracy 时改装台显示"腰射散布 0"而实际按 5 开火。

	private fun parseRecoilDefaults(raw: JsonObject): Pair<Float, Float> {
		val recoilObject = raw.jsonObject("recoil") ?: return 0f to 0f
		return curveMagnitude(recoilObject.getAsJsonArray("pitch")) to curveMagnitude(recoilObject.getAsJsonArray("yaw"))
	}

	private fun curveMagnitude(curve: JsonArray?): Float {
		val first = curve?.firstOrNull()?.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: return 0f
		val values = first.getAsJsonArray("value")?.mapNotNull { value -> runCatching { abs(value.asFloat) }.getOrNull() }.orEmpty()
		return values.maxOrNull() ?: 0f
	}

	private fun attachmentTypeLabel(type: AttachmentType): String {
		return if (type == AttachmentType.NONE) {
			I18n.format("tooltip.tacz.attachment.none")
		} else {
			I18n.format("tooltip.tacz.attachment.${type.serializedName}")
		}
	}

	private fun fireModeText(fireMode: FireMode): String {
		val key = when (fireMode) {
			FireMode.AUTO -> "gui.tacz.gun_refit.property_diagrams.auto"
			FireMode.BURST -> "gui.tacz.gun_refit.property_diagrams.burst"
			FireMode.SEMI -> "gui.tacz.gun_refit.property_diagrams.semi"
			FireMode.UNKNOWN -> "gui.tacz.gun_refit.property_diagrams.unknown"
		}
		return I18n.format(key)
	}

	private fun statsPanelRight(): Int {
		val maxRight = attachmentPanelLeft() - 8
		return minOf(maxRight, 20 + STATS_PANEL_WIDTH)
	}

	private fun attachmentPanelLeft(): Int = width - UI_MARGIN - ATTACHMENT_PANEL_WIDTH

	private fun attachmentColumnLeft(): Int = width - 30

	private fun attachmentColumnTop(): Int = 50

	private fun attachmentPanelRight(): Int = width - UI_MARGIN

	private fun attachmentPanelTop(): Int = ATTACH_PANEL_TOP

	private fun attachmentPanelBottom(): Int = height - ATTACH_PANEL_BOTTOM_MARGIN

	private fun isMouseInAttachmentPanel(mouseX: Int, mouseY: Int): Boolean =
		mouseX in attachmentColumnLeft() until (attachmentColumnLeft() + SLOT_SIZE) &&
			mouseY in (attachmentColumnTop() - 10) until (attachmentColumnTop() + SLOT_SIZE * CANDIDATES_PER_PAGE + 10)

	private fun isMouseInSlotBar(mouseX: Int, mouseY: Int): Boolean {
		val left = width - SLOT_BAR_RIGHT_MARGIN - SLOT_SIZE * SLOT_DISPLAY_ORDER.size
		val right = width - SLOT_BAR_RIGHT_MARGIN
		return mouseX in left until right && mouseY in SLOT_BAR_Y until (SLOT_BAR_Y + SLOT_SIZE)
	}

	private fun drawPanel(left: Int, top: Int, right: Int, bottom: Int, fillColor: Int = 0x55191E2B) {
		drawRect(left, top, right, bottom, fillColor)
		drawHorizontalLine(left, right - 1, top, 0xFFF3EFE0.toInt())
		drawHorizontalLine(left, right - 1, bottom - 1, 0xAA4A4A4A.toInt())
		drawVerticalLine(left, top, bottom - 1, 0xFFF3EFE0.toInt())
		drawVerticalLine(right - 1, top, bottom - 1, 0xAA4A4A4A.toInt())
	}

	private fun captureAndApplyViewFocusLock() {
		val player = currentPlayer() ?: return
		if (originalThirdPersonView == null) {
			originalThirdPersonView = mc.gameSettings.thirdPersonView
		}
		mc.gameSettings.thirdPersonView = 0
		if (lockedYaw == null || lockedPitch == null) {
			lockedYaw = player.rotationYaw
			lockedPitch = player.rotationPitch
		}
		enforceViewAndInputFocusLock()
	}

	private fun enforceViewAndInputFocusLock() {
		val player = currentPlayer()
		val yaw = lockedYaw
		val pitch = lockedPitch
		if (player != null && yaw != null && pitch != null) {
			player.rotationYaw = yaw
			player.prevRotationYaw = yaw
			player.rotationYawHead = yaw
			player.renderYawOffset = yaw
			player.rotationPitch = pitch
			player.prevRotationPitch = pitch
		}
		releaseGameplayKeys()
	}

	private fun restoreViewFocusLock() {
		originalThirdPersonView?.let { mc.gameSettings.thirdPersonView = it }
		originalThirdPersonView = null
		lockedYaw = null
		lockedPitch = null
		releaseGameplayKeys()
	}

	private fun releaseGameplayKeys() {
		setKeyReleased(mc.gameSettings.keyBindForward)
		setKeyReleased(mc.gameSettings.keyBindBack)
		setKeyReleased(mc.gameSettings.keyBindLeft)
		setKeyReleased(mc.gameSettings.keyBindRight)
		setKeyReleased(mc.gameSettings.keyBindJump)
		setKeyReleased(mc.gameSettings.keyBindSneak)
		setKeyReleased(mc.gameSettings.keyBindSprint)
		setKeyReleased(mc.gameSettings.keyBindAttack)
		setKeyReleased(mc.gameSettings.keyBindUseItem)
	}

	private fun setKeyReleased(binding: KeyBinding?) {
		if (binding == null) {
			return
		}
		KeyBinding.setKeyBindState(binding.keyCode, false)
	}

	private fun drawGuiStackIcon(stack: ItemStack, x: Int, y: Int) {
		if (drawAttachmentSlotTexture(stack, x, y)) {
			return
		}
		RenderHelper.enableGUIStandardItemLighting()
		itemRender.renderItemAndEffectIntoGUI(stack, x, y)
		TACZAsciiFontHelper.renderItemOverlayIntoGUI(itemRender, fontRenderer, stack, x, y, null)
		RenderHelper.disableStandardItemLighting()
	}

	private fun drawAttachmentSlotTexture(stack: ItemStack, x: Int, y: Int): Boolean {
		val iAttachment = stack.item as? IAttachment ?: return false
		val attachmentId = iAttachment.getAttachmentId(stack)
		val slotTextureId = TACZClientAssetManager.getAttachmentIndex(attachmentId)?.slotTexture ?: return false
		val slotTexture = TACZClientAssetManager.getTextureLocation(slotTextureId) ?: return false
		mc.textureManager.bindTexture(slotTexture)
		GlStateManager.disableLighting()
		GlStateManager.enableBlend()
		GlStateManager.enableAlpha()
		GlStateManager.tryBlendFuncSeparate(
			GlStateManager.SourceFactor.SRC_ALPHA,
			GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
			GlStateManager.SourceFactor.ONE,
			GlStateManager.DestFactor.ZERO,
		)
		GlStateManager.color(1f, 1f, 1f, 1f)
		drawScaledTextureRegion(
			x = x,
			y = y,
			width = 16,
			height = 16,
			u = 0,
			v = 0,
			regionWidth = 16,
			regionHeight = 16,
			textureWidth = 16,
			textureHeight = 16,
		)
		GlStateManager.color(1f, 1f, 1f, 1f)
		return true
	}

	private fun drawScaledTextureRegion(
		x: Int,
		y: Int,
		width: Int,
		height: Int,
		u: Int,
		v: Int,
		regionWidth: Int,
		regionHeight: Int,
		textureWidth: Int,
		textureHeight: Int,
	) {
		val uv = TACZGuiTextureUv.region(u, v, regionWidth, regionHeight, textureWidth, textureHeight)
		val tessellator = Tessellator.getInstance()
		val buffer = tessellator.buffer
		buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX)
		buffer.pos(x.toDouble(), (y + height).toDouble(), zLevel.toDouble()).tex(uv.minU.toDouble(), uv.maxV.toDouble()).endVertex()
		buffer.pos((x + width).toDouble(), (y + height).toDouble(), zLevel.toDouble()).tex(uv.maxU.toDouble(), uv.maxV.toDouble()).endVertex()
		buffer.pos((x + width).toDouble(), y.toDouble(), zLevel.toDouble()).tex(uv.maxU.toDouble(), uv.minV.toDouble()).endVertex()
		buffer.pos(x.toDouble(), y.toDouble(), zLevel.toDouble()).tex(uv.minU.toDouble(), uv.minV.toDouble()).endVertex()
		tessellator.draw()
	}

	private fun normalizedRatio(value: Float, maxValue: Float, lowerIsBetter: Boolean): Float {
		if (maxValue <= 0f) {
			return 0f
		}
		val ratio = (value / maxValue).coerceIn(0f, 1f)
		return if (lowerIsBetter) 1f - ratio else ratio
	}

	private fun isPositiveDelta(lowerIsBetter: Boolean, delta: Float): Boolean =
		if (lowerIsBetter) delta < 0f else delta > 0f

	private fun formatNumber(value: Float): String {
		val rounded = String.format(Locale.ROOT, "%.2f", value)
		return rounded.replace(Regex("\\.00$"), "").replace(Regex("(\\.[0-9])0$"), "$1")
	}

	private fun floorMod(value: Int, mod: Int): Int {
		val remainder = value % mod
		return if (remainder < 0) remainder + mod else remainder
	}

	private fun propertyDiagramHeight(rowCount: Int): Int = 10 + (rowCount + 1) * 10 + 4

	private fun hidePropertiesButtonY(): Int {
		val gunStack = currentGunStack()
		val raw = computeRawStats(gunStack) ?: return 11
		val installed = computeStats(gunStack) ?: return 11
		// 高度只依赖行数，候选态不影响行集规模：直接以 installed 兼任 preview。
		return 11 + propertyDiagramHeight(buildStatRows(gunStack, raw, installed, installed, null).size) - 1
	}

	private data class ComputedStats(
		val fireMode: FireMode,
		val ammoCapacity: Float,
		val sprintTime: Float,
		val adsTime: Float,
		val rpm: Float,
		val damage: Float,
		val ammoSpeed: Float,
		val armorIgnorePercent: Float,
		val headShotMultiplier: Float,
		val hipfireInaccuracy: Float,
		val sneakInaccuracy: Float,
		val lieInaccuracy: Float,
		val aimInaccuracy: Float,
		val knockback: Float,
		val pierce: Float,
		val effectiveRange: Float,
		val recoilPitch: Float,
		val recoilYaw: Float,
		val weight: Float,
	)

	private data class RefitCandidate(
		val stack: ItemStack,
		val inventorySlotIndex: Int? = null,
	)

	private interface RefitTooltipButton {
		val tooltipLines: List<String>
		fun contains(mouseX: Int, mouseY: Int): Boolean
	}

	private inner class AttachmentSlotButton(id: Int, x: Int, y: Int, val type: AttachmentType) : GuiButton(id, x, y, SLOT_SIZE, SLOT_SIZE, "") {
		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			GlStateManager.enableBlend()
			GlStateManager.tryBlendFuncSeparate(
				GlStateManager.SourceFactor.SRC_ALPHA,
				GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
				GlStateManager.SourceFactor.ONE,
				GlStateManager.DestFactor.ZERO,
			)
			GlStateManager.color(1f, 1f, 1f, 1f)
			mc.textureManager.bindTexture(TACZ_REFIT_SLOT_TEXTURE)
			if (hovered || selectedType == type) {
				Gui.drawModalRectWithCustomSizedTexture(x, y, 0f, 0f, width, height, SLOT_SIZE.toFloat(), SLOT_SIZE.toFloat())
			} else {
				Gui.drawModalRectWithCustomSizedTexture(x + 1, y + 1, 1f, 1f, width - 2, height - 2, SLOT_SIZE.toFloat(), SLOT_SIZE.toFloat())
			}
			val displayStack = displayedAttachment()
			if (!displayStack.isEmpty) {
				drawGuiStackIcon(displayStack, x + 1, y + 1)
			} else {
				mc.textureManager.bindTexture(TACZ_REFIT_SLOT_ICONS_TEXTURE)
				GlStateManager.disableLighting()
				GlStateManager.color(1f, 1f, 1f, if (isAllowed()) 0.96f else 0.72f)
				drawScaledTextureRegion(
					x + 2,
					y + 2,
					SLOT_ICON_DRAW_SIZE,
					SLOT_ICON_DRAW_SIZE,
					slotIconU(type, isAllowed()),
					0,
					SLOT_ICON_UV_SIZE,
					SLOT_ICON_UV_SIZE,
					SLOT_ICON_TEXTURE_WIDTH,
					SLOT_ICON_UV_SIZE,
				)
				GlStateManager.color(1f, 1f, 1f, 1f)
			}
			if (hovered) {
				TACZAsciiFontHelper.drawCenteredStringWithShadow(fontRenderer, attachmentTypeLabel(type), x + width / 2, y + if (!displayStack.isEmpty && selectedType == type) 30 else 20, 0xFFFFFF)
			}
		}

		fun displayedAttachment(): ItemStack = LegacyGunRefitRuntime.displayedAttachment(currentGunStack(), type)

		fun isAllowed(): Boolean = type in allowedAttachmentTypes()

		fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	private inner class InventoryAttachmentButton(
		id: Int,
		x: Int,
		y: Int,
		val candidate: RefitCandidate,
	) : GuiButton(id, x, y, SLOT_SIZE, SLOT_SIZE, "") {
		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			GlStateManager.enableBlend()
			GlStateManager.tryBlendFuncSeparate(
				GlStateManager.SourceFactor.SRC_ALPHA,
				GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
				GlStateManager.SourceFactor.ONE,
				GlStateManager.DestFactor.ZERO,
			)
			GlStateManager.color(1f, 1f, 1f, 1f)
			mc.textureManager.bindTexture(TACZ_REFIT_SLOT_TEXTURE)
			if (hovered) {
				Gui.drawModalRectWithCustomSizedTexture(x, y, 0f, 0f, width, height, SLOT_SIZE.toFloat(), SLOT_SIZE.toFloat())
			} else {
				Gui.drawModalRectWithCustomSizedTexture(x + 1, y + 1, 1f, 1f, width - 2, height - 2, SLOT_SIZE.toFloat(), SLOT_SIZE.toFloat())
			}
			drawGuiStackIcon(candidate.stack, x + 1, y + 1)
		}

		fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	private open inner class RefitFlatButton(
		id: Int,
		x: Int,
		y: Int,
		width: Int,
		height: Int,
		displayString: String,
		override var tooltipLines: List<String> = emptyList(),
	) : GuiButton(id, x, y, width, height, displayString), RefitTooltipButton {
		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			val baseFill = if (hovered) 0xAF303030.toInt() else 0xAF222222.toInt()
			val fill = if (!enabled) 0xAF1A1A1A.toInt() else baseFill
			drawRect(x, y, x + width, y + height, fill)
			val baseBorder = if (hovered) 0xFFF3EFE0.toInt() else 0xFF5A5A5A.toInt()
			val border = if (!enabled) 0xFF3A3A3A.toInt() else baseBorder
			drawHorizontalLine(x, x + width - 1, y, border)
			drawHorizontalLine(x, x + width - 1, y + height - 1, border)
			drawVerticalLine(x, y, y + height - 1, border)
			drawVerticalLine(x + width - 1, y, y + height - 1, border)
			val textColor = if (!enabled) 0xFF6E6E6E.toInt() else 0xF3EFE0.toInt()
			TACZAsciiFontHelper.drawCenteredStringWithShadow(fontRenderer, displayString, x + width / 2, y + (height - 8) / 2, textColor)
		}

		override fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	private inner class VariantListButton(
		id: Int,
		x: Int,
		y: Int,
		val variantId: ResourceLocation?,
		displayString: String,
		override var tooltipLines: List<String> = emptyList(),
	) : RefitFlatButton(id, x, y, ADAPTER_LIST_WIDTH, VARIANT_BUTTON_HEIGHT, displayString, tooltipLines)

	private inner class AdapterListButton(
		id: Int,
		x: Int,
		y: Int,
		val adapterId: ResourceLocation?,
		displayString: String,
		override var tooltipLines: List<String> = emptyList(),
	) : RefitFlatButton(id, x, y, ADAPTER_LIST_WIDTH, VARIANT_BUTTON_HEIGHT, displayString, tooltipLines)

	private inner class UnloadButton(id: Int, x: Int, y: Int) : GuiButton(id, x, y, 8, 8, ""), RefitTooltipButton {
		override val tooltipLines: List<String> = listOf(I18n.format("tooltip.tacz.refit.unload"))

		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			GlStateManager.color(1f, 1f, 1f, 1f)
			mc.textureManager.bindTexture(TACZ_REFIT_UNLOAD_TEXTURE)
			val u = if (hovered) 0f else 80f
			drawScaledCustomSizeModalRect(x, y, u, 0f, 80, 80, width, height, 160f, 80f)
		}

		override fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	private inner class TurnPageButton(
		id: Int,
		x: Int,
		y: Int,
		private val upPage: Boolean,
		override val tooltipLines: List<String>,
	) : GuiButton(id, x, y, 18, 8, ""), RefitTooltipButton {
		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			GlStateManager.color(1f, 1f, 1f, 1f)
			mc.textureManager.bindTexture(TACZ_REFIT_TURN_PAGE_TEXTURE)
			val yOffset = if (upPage) 0 else 80
			if (hovered) {
				// GUI01：源区 180×80 缩放绘制（原实现把目标尺寸当源区，箭头被裁片）。
				drawScaledCustomSizeModalRect(x, y, 0f, yOffset.toFloat(), 180, 80, width, height, 180f, 160f)
			} else {
				drawScaledCustomSizeModalRect(x + 1, y + 1, 10f, (yOffset + 10).toFloat(), 160, 60, width - 2, height - 2, 180f, 160f)
			}
		}

		override fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	private inner class ColorSliderButton(
		id: Int,
		x: Int,
		y: Int,
		width: Int,
		value: Double,
		private val onValueChanged: () -> Unit,
	) : GuiButton(id, x, y, width, 12, "") {
		var sliderValue: Double = value.coerceIn(0.0, 1.0)
			private set
		private var dragging: Boolean = false

		override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
			if (!visible) {
				return
			}
			hovered = contains(mouseX, mouseY)
			drawRect(x, y + 5, x + width, y + 7, 0x66FFFFFF)
			val knobX = x + (sliderValue * (width - 6)).roundToInt()
			drawRect(knobX, y + 2, knobX + 6, y + 10, if (hovered || dragging) 0xFFF3EFE0.toInt() else 0xFFAAAAAA.toInt())
		}

		override fun mousePressed(mc: Minecraft, mouseX: Int, mouseY: Int): Boolean {
			val pressed = super.mousePressed(mc, mouseX, mouseY)
			if (pressed) {
				dragging = true
				updateValue(mouseX)
			}
			return pressed
		}

		override fun mouseDragged(mc: Minecraft, mouseX: Int, mouseY: Int) {
			if (visible && dragging) {
				updateValue(mouseX)
			}
			super.mouseDragged(mc, mouseX, mouseY)
		}

		override fun mouseReleased(mouseX: Int, mouseY: Int) {
			dragging = false
			super.mouseReleased(mouseX, mouseY)
		}

		fun setSliderValue(value: Double, notify: Boolean = true) {
			sliderValue = value.coerceIn(0.0, 1.0)
			if (notify) {
				onValueChanged()
			}
		}

		private fun updateValue(mouseX: Int) {
			setSliderValue((mouseX - x).toDouble() / (width - 6).toDouble())
		}

		private fun contains(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
	}

	private companion object {
		private const val BUTTON_TOGGLE_PROPERTIES: Int = 1
		private const val BUTTON_FIRE_SELECT: Int = 2
		private const val BUTTON_PAGE_UP: Int = 4
		private const val BUTTON_PAGE_DOWN: Int = 5
		private const val BUTTON_UNLOAD: Int = 6
		private const val BUTTON_HUE_SLIDER: Int = 7
		private const val BUTTON_SATURATION_SLIDER: Int = 8
		private const val BUTTON_SLOT_BASE: Int = 1000
		private const val BUTTON_INVENTORY_BASE: Int = 2000
		private const val BUTTON_VARIANT_BASE: Int = 3000
		private const val BUTTON_ADAPTER_BASE: Int = 4000

		private const val CANDIDATES_PER_PAGE: Int = 8
		private const val SLOT_SIZE: Int = 18
		private const val ADAPTER_LIST_WIDTH: Int = 92
		private const val VARIANT_BUTTON_HEIGHT: Int = 14
		private const val VARIANT_BUTTON_SPACING: Int = 3
		private const val LIST_COLUMN_GAP: Int = 10
		private const val SLOT_ICON_UV_SIZE: Int = 32
		private const val SLOT_ICON_DRAW_SIZE: Int = 14
		private const val SLOT_ICON_TEXTURE_WIDTH: Int = SLOT_ICON_UV_SIZE * 7


		private const val UI_MARGIN: Int = 16
		private const val TOP_BAR_TOP: Int = 16
		private const val TOP_BAR_BOTTOM: Int = 42
		private const val SLOT_BAR_Y: Int = 10
		private const val SLOT_BAR_RIGHT_MARGIN: Int = 12
		private const val ATTACH_PANEL_TOP: Int = 46
		private const val ATTACH_PANEL_BOTTOM_MARGIN: Int = 24
		private const val ATTACHMENT_PANEL_WIDTH: Int = 220
		private const val STATS_PANEL_WIDTH: Int = 320

		private val SLOT_DISPLAY_ORDER: List<AttachmentType> = listOf(
			AttachmentType.SCOPE,
			AttachmentType.MUZZLE,
			AttachmentType.STOCK,
			AttachmentType.GRIP,
			AttachmentType.LASER,
			AttachmentType.EXTENDED_MAG,
		)

		private val TACZ_REFIT_SLOT_TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/refit_slot.png")
		private val TACZ_REFIT_SLOT_ICONS_TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/refit_slot_icons.png")
		private val TACZ_REFIT_TURN_PAGE_TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/refit_turn_page.png")
		private val TACZ_REFIT_UNLOAD_TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/refit_unload.png")

		private var HIDE_GUN_PROPERTY_PANEL: Boolean = true

		private fun slotIconU(type: AttachmentType, allowed: Boolean): Int {
			if (!allowed) {
				return SLOT_ICON_UV_SIZE * 6
			}
			return when (type) {
				AttachmentType.GRIP -> SLOT_ICON_UV_SIZE * 0
				AttachmentType.LASER -> SLOT_ICON_UV_SIZE * 1
				AttachmentType.MUZZLE -> SLOT_ICON_UV_SIZE * 2
				AttachmentType.SCOPE -> SLOT_ICON_UV_SIZE * 3
				AttachmentType.STOCK -> SLOT_ICON_UV_SIZE * 4
				AttachmentType.EXTENDED_MAG -> SLOT_ICON_UV_SIZE * 5
				AttachmentType.NONE -> SLOT_ICON_UV_SIZE * 6
			}
		}

		private fun JsonObject.jsonObject(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
	}
}

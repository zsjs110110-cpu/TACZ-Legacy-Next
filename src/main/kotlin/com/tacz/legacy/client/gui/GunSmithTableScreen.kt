package com.tacz.legacy.client.gui

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.foundation.TACZAsciiFontHelper
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithIngredient
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithRecipe
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithTab
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.inventory.GunSmithTableContainer
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessageGunSmithCraft
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiConfirmOpenLink
import net.minecraft.client.gui.GuiTextField
import net.minecraft.client.gui.inventory.GuiContainer
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.client.resources.I18n
import net.minecraft.client.util.ITooltipFlag
import net.minecraft.entity.player.InventoryPlayer
import net.minecraft.item.ItemStack
import net.minecraftforge.oredict.OreDictionary
import org.lwjgl.opengl.GL11
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.input.Keyboard
import org.lwjgl.input.Mouse
import java.awt.Desktop
import java.net.URI

@SideOnly(Side.CLIENT)
internal class GunSmithTableScreen(
    private val menu: GunSmithTableContainer,
    playerInventory: InventoryPlayer,
) : GuiContainer(menu) {
    private val blockId: ResourceLocation = menu.blockId
    private var typePage: Int = 0
    private var selectedType: ResourceLocation? = null
    private var selectedRecipeList: List<LegacyGunSmithRecipe> = emptyList()
    private var indexPage: Int = 0
    private var selectedRecipe: LegacyGunSmithRecipe? = null
    private var ingredientCounts: MutableMap<Int, Int> = linkedMapOf()

    private var previewScale: Int = 70
    private var filterPanelVisible: Boolean = false
    private var byHandOnly: Boolean = false
    private var autoByHandFilterApplied: Boolean = false
    private var packPage: Int = 0
    private var namespaceSelectionInitialized: Boolean = false
    private var pendingUrl: String? = null

    private var allNamespaces: List<String> = emptyList()
    private val selectedNamespaces: LinkedHashSet<String> = linkedSetOf()
    private var visibleTabs: List<LegacyGunSmithTab> = emptyList()

    private lateinit var searchField: GuiTextField
    private val tabButtons: MutableList<TabButton> = mutableListOf()
    private val resultButtons: MutableList<ResultButton> = mutableListOf()

    init {
        xSize = 344
        ySize = 186
    }

    override fun initGui() {
        if (handlingClick) {
            pendingInit = true
            return
        }
        // S5.2：消费 JEI transfer 排队的配方选中请求（对齐上游 applyRequestedRecipeSelection）。
        // 有请求时清掉用户过滤（上游 filterEnabled=false 语义：搜索/命名空间/仅手持全部复位），
        // 让目标配方一定进入候选列表，再由 refreshRecipeState 的 preferred 分支定位。
        val requestedRecipeId = menu.consumeRecipeSelection()
        val preferredRecipeId = requestedRecipeId?.takeIf { menu.canSelectRecipe(it) }
        val previousSearch = if (preferredRecipeId == null && this::searchField.isInitialized) searchField.text else ""
        super.initGui()
        Keyboard.enableRepeatEvents(true)
        // S7（基线补齐）：对齐上游 GunSmithTableScreen.init 的 autoByHandFilter——
        // 配置 AutoSelectGunSmithTableFilter（默认 true）且首次 init 时，按主手物品是否为
        // 枪械/配件/弹药来决定"仅手持"过滤的初始选中状态（上游 filterList.setByHandSelected(shouldFilterByMainHand())）。
        if (!autoByHandFilterApplied && LegacyConfigManager.client.autoSelectGunSmithTableFilter
            && preferredRecipeId == null) {
            autoByHandFilterApplied = true
            byHandOnly = shouldFilterByMainHand()
        }
        searchField = GuiTextField(SEARCH_FIELD_ID, fontRenderer, guiLeft + 6, guiTop + 20, 122, 14).apply {
            maxStringLength = 64
            text = previousSearch
            isFocused = filterPanelVisible
            enableBackgroundDrawing = true
        }
        allNamespaces = LegacyGunSmithingRuntime.recipeNamespacesForBlock(blockId)
        if (preferredRecipeId != null) {
            selectedNamespaces.clear()
            selectedNamespaces.addAll(allNamespaces)
            byHandOnly = false
            namespaceSelectionInitialized = true
        } else if (!namespaceSelectionInitialized) {
            selectedNamespaces.clear()
            selectedNamespaces.addAll(allNamespaces)
            namespaceSelectionInitialized = true
        } else {
            selectedNamespaces.retainAll(allNamespaces.toSet())
        }
        refreshRecipeState(preserveSelection = preferredRecipeId == null, preferredRecipeId = preferredRecipeId)
        rebuildWidgets()
    }

    override fun onGuiClosed() {
        Keyboard.enableRepeatEvents(false)
        super.onGuiClosed()
    }

    /** S7：对齐上游 shouldFilterByMainHand——主手物品是否为枪械/配件/弹药（决定"仅手持"过滤初始态）。 */
    private fun shouldFilterByMainHand(): Boolean {
        val player = mc.player ?: return false
        val stack = player.heldItemMainhand
        if (stack.isEmpty) return false
        val item = stack.item
        return item is IGun || item is IAttachment || item is IAmmo
    }

    override fun updateScreen() {
        super.updateScreen()
        searchField.updateCursorCounter()
        updateIngredientCounts()
    }

    override fun handleMouseInput() {
        super.handleMouseInput()
        val wheel = Mouse.getEventDWheel()
        if (wheel == 0) {
            return
        }
        val mouseX = Mouse.getEventX() * width / mc.displayWidth
        val mouseY = height - Mouse.getEventY() * height / mc.displayHeight - 1
        if (isInsideResultArea(mouseX, mouseY)) {
            scrollResults(wheel)
        } else if (filterPanelVisible && isInsidePackArea(mouseX, mouseY)) {
            scrollPacks(wheel)
        }
    }

    override fun keyTyped(typedChar: Char, keyCode: Int) {
        if (searchField.textboxKeyTyped(typedChar, keyCode)) {
            refreshRecipeState(preserveSelection = true)
            rebuildWidgets()
            return
        }
        super.keyTyped(typedChar, keyCode)
    }

    override fun mouseClicked(mouseX: Int, mouseY: Int, mouseButton: Int) {
        searchField.mouseClicked(mouseX, mouseY, mouseButton)
        // 原版 GuiScreen.mouseClicked 在 actionPerformed 后不会 break，若在点击过程中重建按钮，
        // 同一位置新生成的按钮（例如“下一页”）会被同一次点击再次触发，导致直接翻到最后一页。
        // 因此点击期间推迟重建，等遍历结束后再统一执行。
        handlingClick = true
        try {
            super.mouseClicked(mouseX, mouseY, mouseButton)
        } finally {
            handlingClick = false
        }
        flushPendingRebuild()
    }

    private var handlingClick: Boolean = false
    private var pendingInit: Boolean = false
    private var pendingRebuild: Boolean = false

    private fun flushPendingRebuild() {
        if (pendingInit) {
            pendingInit = false
            pendingRebuild = false
            initGui()
        } else if (pendingRebuild) {
            pendingRebuild = false
            rebuildWidgets()
        }
    }

    override fun actionPerformed(button: GuiButton) {
        when {
            button.id == BUTTON_FILTER -> {
                filterPanelVisible = !filterPanelVisible
                initGui()
            }
            button.id == BUTTON_CRAFT -> tryCraft()
            button.id == BUTTON_REFIT -> openRefitScreenFromWorkbench()
            button.id == BUTTON_TYPE_PREV -> {
                if (typePage > 0) {
                    typePage--
                    rebuildWidgets()
                }
            }
            button.id == BUTTON_TYPE_NEXT -> {
                val maxPage = ((visibleTabs.size - 1).coerceAtLeast(0)) / TABS_PER_PAGE
                if (typePage < maxPage) {
                    typePage++
                    rebuildWidgets()
                }
            }
            button.id == BUTTON_RESULT_PREV -> {
                if (indexPage > 0) {
                    indexPage--
                    rebuildWidgets()
                }
            }
            button.id == BUTTON_RESULT_NEXT -> {
                val maxPage = ((selectedRecipeList.size - 1).coerceAtLeast(0)) / RESULTS_PER_PAGE
                if (indexPage < maxPage) {
                    indexPage++
                    rebuildWidgets()
                }
            }
            button.id == BUTTON_SCALE_UP -> previewScale = (previewScale + 20).coerceAtMost(200)
            button.id == BUTTON_SCALE_DOWN -> previewScale = (previewScale - 20).coerceAtLeast(10)
            button.id == BUTTON_SCALE_RESET -> previewScale = 70
            button.id == BUTTON_BY_HAND -> {
                byHandOnly = !byHandOnly
                refreshRecipeState(preserveSelection = true)
                rebuildWidgets()
            }
            button.id == BUTTON_SELECT_ALL -> {
                if (selectedNamespaces.size == allNamespaces.size) {
                    selectedNamespaces.clear()
                } else {
                    selectedNamespaces.clear()
                    selectedNamespaces.addAll(allNamespaces)
                }
                packPage = 0
                refreshRecipeState(preserveSelection = true)
                rebuildWidgets()
            }
            button.id == BUTTON_PACK_PREV -> {
                if (packPage > 0) {
                    packPage--
                    rebuildWidgets()
                }
            }
            button.id == BUTTON_PACK_NEXT -> {
                val maxPage = ((allNamespaces.size - 1).coerceAtLeast(0)) / PACKS_PER_PAGE
                if (packPage < maxPage) {
                    packPage++
                    rebuildWidgets()
                }
            }
            button.id == BUTTON_URL -> openSelectedPackUrl()
            button.id in BUTTON_TAB_BASE until BUTTON_RESULT_BASE -> {
                val index = button.id - BUTTON_TAB_BASE + typePage * TABS_PER_PAGE
                val tab = visibleTabs.getOrNull(index) ?: return
                selectedType = tab.id
                indexPage = 0
                selectedRecipe = null
                refreshRecipeState(preserveSelection = true)
                rebuildWidgets()
            }
            button.id in BUTTON_RESULT_BASE until BUTTON_PACK_BASE -> {
                val index = button.id - BUTTON_RESULT_BASE + indexPage * RESULTS_PER_PAGE
                val recipe = selectedRecipeList.getOrNull(index) ?: return
                selectedRecipe = recipe
                updateIngredientCounts()
                rebuildWidgets()
            }
            button.id in BUTTON_PACK_BASE until BUTTON_PACK_BASE + PACKS_PER_PAGE -> {
                val index = button.id - BUTTON_PACK_BASE + packPage * PACKS_PER_PAGE
                val namespace = allNamespaces.getOrNull(index) ?: return
                if (!selectedNamespaces.add(namespace)) {
                    selectedNamespaces.remove(namespace)
                }
                refreshRecipeState(preserveSelection = true)
                rebuildWidgets()
            }
        }
    }

    override fun confirmClicked(result: Boolean, id: Int) {
        if (id == URL_CONFIRM_ID) {
            val url = pendingUrl
            pendingUrl = null
            if (result && !url.isNullOrBlank()) {
                runCatching { Desktop.getDesktop().browse(URI(url)) }
                    .onFailure { throwable -> TACZLegacy.logger.warn("Failed to open pack url {}", url, throwable) }
            }
            mc.displayGuiScreen(this)
            return
        }
        super.confirmClicked(result, id)
    }

    override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
        drawDefaultBackground()
        super.drawScreen(mouseX, mouseY, partialTicks)
        TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, searchField.text, Runnable { searchField.drawTextBox() })
        if (searchField.text.isEmpty() && !searchField.isFocused) {
            TACZAsciiFontHelper.drawString(fontRenderer, I18n.format("gui.tacz.gun_smith_table.filter.search"), guiLeft + 10, guiTop + 23, 0x7F7F7F)
        }
        renderHoveredTooltips(mouseX, mouseY)
    }

    override fun drawGuiContainerBackgroundLayer(partialTicks: Float, mouseX: Int, mouseY: Int) {
        GlStateManager.color(1f, 1f, 1f, 1f)
        mc.textureManager.bindTexture(SIDE_TEXTURE)
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, 134, 187)
        mc.textureManager.bindTexture(TEXTURE)
        drawTexturedModalRect(guiLeft + 136, guiTop + 27, 0, 0, 208, 160)

        if (!filterPanelVisible) {
            renderPreviewItem(mouseX, mouseY)
            renderPackInfo()
        } else {
            drawPackFilterPanel()
        }
        renderIngredients()
    }

    override fun drawGuiContainerForegroundLayer(mouseX: Int, mouseY: Int) {
        TACZAsciiFontHelper.drawString(fontRenderer, I18n.format("gui.tacz.gun_smith_table.preview"), 54, 6, TITLE_COLOR)
        selectedType?.let { typeId ->
            visibleTabs.firstOrNull { it.id == typeId }?.let { tab ->
                TACZAsciiFontHelper.drawString(fontRenderer, tab.displayName, 150, 32, TITLE_COLOR)
            }
        }
        TACZAsciiFontHelper.drawString(fontRenderer, I18n.format("gui.tacz.gun_smith_table.ingredient"), 254, 50, TITLE_COLOR)
        TACZAsciiFontHelper.drawCenteredStringWithShadow(fontRenderer, I18n.format("gui.tacz.gun_smith_table.craft"), 312, 167, 0xFFFFFF)

        if (selectedRecipe == null) {
            TACZAsciiFontHelper.drawString(fontRenderer, I18n.format("gui.tacz.gun_smith_table.no_matching_recipes"), 151, 67, 0xAA4444)
        } else if (!filterPanelVisible) {
            TACZAsciiFontHelper.drawString(
                fontRenderer,
                I18n.format("gui.tacz.gun_smith_table.count", selectedRecipe!!.result.count),
                254,
                140,
                TITLE_COLOR,
            )
        }
    }

    private fun refreshRecipeState(preserveSelection: Boolean, preferredRecipeId: ResourceLocation? = null) {
        visibleTabs = LegacyGunSmithingRuntime.tabsForBlock(blockId)
        val previousType = if (preserveSelection) selectedType else null
        val previousRecipeId = if (preserveSelection) selectedRecipe?.id else null
        val recipes = if (allNamespaces.isNotEmpty() && selectedNamespaces.isEmpty()) {
            emptyList()
        } else {
            val namespaceFilter = if (selectedNamespaces.size == allNamespaces.size) emptySet() else selectedNamespaces.toSet()
            LegacyGunSmithingRuntime.visibleRecipes(
                blockId = blockId,
                selectedTab = null,
                selectedNamespaces = namespaceFilter,
                searchText = searchField.text,
                heldStack = mc.player?.heldItemMainhand ?: ItemStack.EMPTY,
                byHandOnly = byHandOnly,
            )
        }
        val recipeGroups = recipes.groupBy(LegacyGunSmithRecipe::group)
        visibleTabs = visibleTabs.filter { tab -> recipeGroups[tab.id]?.isNotEmpty() == true }
        if (visibleTabs.isEmpty()) {
            selectedType = null
            selectedRecipeList = emptyList()
            selectedRecipe = null
            ingredientCounts.clear()
            typePage = 0
            indexPage = 0
            return
        }
        // S5.2：JEI transfer 指定配方时直接定位到它所在的 tab/页（对齐上游 applyRequestedRecipeSelection）。
        val preferredRecipe = preferredRecipeId?.let { id -> recipes.firstOrNull { it.id == id } }
        if (preferredRecipe != null && visibleTabs.any { it.id == preferredRecipe.group }) {
            selectedType = preferredRecipe.group
            selectedRecipeList = recipeGroups[selectedType].orEmpty()
            selectedRecipe = preferredRecipe
            typePage = (visibleTabs.indexOfFirst { it.id == preferredRecipe.group }.coerceAtLeast(0)) / TABS_PER_PAGE
            indexPage = (selectedRecipeList.indexOf(preferredRecipe).coerceAtLeast(0)) / RESULTS_PER_PAGE
            updateIngredientCounts()
            return
        }
        if (previousType != null && visibleTabs.any { it.id == previousType }) {
            selectedType = previousType
        } else {
            selectedType = visibleTabs.first().id
        }
        selectedRecipeList = recipeGroups[selectedType].orEmpty()
        val maxIndexPage = ((selectedRecipeList.size - 1).coerceAtLeast(0)) / RESULTS_PER_PAGE
        if (indexPage > maxIndexPage) {
            indexPage = maxIndexPage
        }
        selectedRecipe = previousRecipeId?.let { id -> selectedRecipeList.firstOrNull { it.id == id } } ?: selectedRecipeList.firstOrNull()
        val maxTypePage = ((visibleTabs.size - 1).coerceAtLeast(0)) / TABS_PER_PAGE
        if (typePage > maxTypePage) {
            typePage = maxTypePage
        }
        updateIngredientCounts()
    }

    private fun rebuildWidgets() {
        if (handlingClick) {
            pendingRebuild = true
            return
        }
        buttonList.clear()
        labelList.clear()
        tabButtons.clear()
        resultButtons.clear()

        addButton(FlatButton(BUTTON_FILTER, guiLeft - 10, guiTop, 12, 12, "F", tooltipLines = listOf(I18n.format("gui.tacz.gun_smith_table.filter"))))
        addButton(TexturedButton(BUTTON_TYPE_PREV, guiLeft + 136, guiTop + 4, 18, 20, 0, 162, tooltipLines = listOf(I18n.format("tooltip.tacz.page.previous"))))
        addButton(TexturedButton(BUTTON_TYPE_NEXT, guiLeft + 327, guiTop + 4, 18, 20, 20, 162, tooltipLines = listOf(I18n.format("tooltip.tacz.page.next"))))
        addButton(TexturedButton(BUTTON_RESULT_PREV, guiLeft + 143, guiTop + 56, 96, 6, 40, 166, tooltipLines = listOf(I18n.format("tooltip.tacz.page.previous"))))
        addButton(TexturedButton(BUTTON_RESULT_NEXT, guiLeft + 143, guiTop + 171, 96, 6, 40, 186, tooltipLines = listOf(I18n.format("tooltip.tacz.page.next"))))
        addButton(TexturedButton(BUTTON_CRAFT, guiLeft + 289, guiTop + 162, 48, 18, 138, 164))

        if (filterPanelVisible) {
            addButton(
                FlatButton(
                    BUTTON_BY_HAND,
                    guiLeft + 6,
                    guiTop + 40,
                    58,
                    14,
                    I18n.format("gui.tacz.gun_smith_table.filter.handgun"),
                    selected = byHandOnly,
                ),
            )
            addButton(
                FlatButton(
                    BUTTON_SELECT_ALL,
                    guiLeft + 68,
                    guiTop + 40,
                    60,
                    14,
                    if (selectedNamespaces.size == allNamespaces.size) {
                        I18n.format("gui.tacz.gun_smith_table.filter.clear")
                    } else {
                        I18n.format("gui.tacz.gun_smith_table.filter.all")
                    },
                ),
            )
            if (allNamespaces.size > PACKS_PER_PAGE) {
                addButton(FlatButton(BUTTON_PACK_PREV, guiLeft + 6, guiTop + 56, 20, 12, "<", tooltipLines = listOf(I18n.format("tooltip.tacz.page.previous"))))
                addButton(FlatButton(BUTTON_PACK_NEXT, guiLeft + 108, guiTop + 56, 20, 12, ">", tooltipLines = listOf(I18n.format("tooltip.tacz.page.next"))))
            }
            addPackButtons()
        } else {
            addButton(TexturedButton(BUTTON_SCALE_UP, guiLeft + 5, guiTop + 5, 10, 10, 188, 173, tooltipLines = listOf(I18n.format("gui.tacz.gun_smith_table.scale.increase"))))
            addButton(TexturedButton(BUTTON_SCALE_DOWN, guiLeft + 17, guiTop + 5, 10, 10, 200, 173, tooltipLines = listOf(I18n.format("gui.tacz.gun_smith_table.scale.decrease"))))
            addButton(TexturedButton(BUTTON_SCALE_RESET, guiLeft + 29, guiTop + 5, 10, 10, 212, 173, tooltipLines = listOf(I18n.format("gui.tacz.gun_smith_table.scale.reset"))))
            val refitButton = FlatButton(
                BUTTON_REFIT,
                guiLeft + 6,
                guiTop + 162,
                102,
                18,
                I18n.format("gui.tacz.gun_smith_table.refit"),
                tooltipLines = refitTooltipLines(),
            )
            refitButton.enabled = canOpenHeldGunRefit()
            addButton(refitButton)
            val hasUrl = selectedRecipe?.let { recipe ->
                TACZGunPackRuntimeRegistry.getSnapshot().packInfos[recipe.sourceNamespace]?.url?.isNotBlank() == true
            } ?: false
            if (hasUrl) {
                addButton(TexturedButton(BUTTON_URL, guiLeft + 112, guiTop + 164, 18, 18, 149, 211, tooltipLines = listOf(I18n.format("gui.tacz.gun_smith_table.pack_url"))))
            }
        }

        val visibleTabSlice = visibleTabs.drop(typePage * TABS_PER_PAGE).take(TABS_PER_PAGE)
        visibleTabSlice.forEachIndexed { index, tab ->
            val button = TabButton(
                id = BUTTON_TAB_BASE + index,
                x = guiLeft + 157 + 24 * index,
                y = guiTop + 2,
                tab = tab,
                selected = selectedType == tab.id,
            )
            tabButtons += button
            addButton(button)
        }

        val visibleResultSlice = selectedRecipeList.drop(indexPage * RESULTS_PER_PAGE).take(RESULTS_PER_PAGE)
        visibleResultSlice.forEachIndexed { index, recipe ->
            val button = ResultButton(
                id = BUTTON_RESULT_BASE + index,
                x = guiLeft + 144,
                y = guiTop + 66 + 17 * index,
                recipe = recipe,
                selected = selectedRecipe?.id == recipe.id,
            )
            resultButtons += button
            addButton(button)
        }
    }

    private fun addPackButtons() {
        val visibleNamespaces = allNamespaces.drop(packPage * PACKS_PER_PAGE).take(PACKS_PER_PAGE)
        visibleNamespaces.forEachIndexed { index, namespace ->
            val packName = namespaceDisplayName(namespace)
            addButton(
                FlatButton(
                    BUTTON_PACK_BASE + index,
                    guiLeft + 6,
                    guiTop + 70 + 14 * index,
                    122,
                    12,
                    packName,
                    selected = namespace in selectedNamespaces,
                ),
            )
        }
    }

    private fun updateIngredientCounts() {
        val recipe = selectedRecipe ?: run {
            ingredientCounts.clear()
            return
        }
        ingredientCounts.clear()
        recipe.materials.forEachIndexed { index, ingredient ->
            ingredientCounts[index] = LegacyGunSmithingRuntime.ingredientCount(mc.player ?: return@forEachIndexed, ingredient)
        }
    }

    private fun tryCraft() {
        val recipe = selectedRecipe ?: return
        val player = mc.player ?: return
        if (!LegacyGunSmithingRuntime.canCraft(player, recipe)) {
            return
        }
        TACZNetworkHandler.sendToServer(ClientMessageGunSmithCraft(menu.windowId, recipe.id))
    }

    private fun openSelectedPackUrl() {
        val recipe = selectedRecipe ?: return
        val url = TACZGunPackRuntimeRegistry.getSnapshot().packInfos[recipe.sourceNamespace]?.url ?: return
        if (url.isBlank()) {
            return
        }
        pendingUrl = url
        mc.displayGuiScreen(GuiConfirmOpenLink(this, url, URL_CONFIRM_ID, false))
    }

    private fun renderPreviewItem(mouseX: Int, mouseY: Int) {
        val recipe = selectedRecipe ?: return
        val centerX = guiLeft + 68.0f
        // 模型按几何中心居中，放在预览框（guiTop+35 ~ guiTop+115）的正中
        val centerY = guiTop + 75.0f
        val previewYaw = -26.0f + ((centerX - mouseX) * 0.08f).coerceIn(-20.0f, 20.0f)
        val previewPitch = 12.0f + ((centerY - mouseY) * 0.05f).coerceIn(-12.0f, 12.0f)
        // GUI02：3D/2D 预览统一裁剪进预览面板（上游 GunSmithTableScreen796-841 有 scissor；
        // 裁剪矩形经 GUI 坐标→帧缓冲像素换算，GL scissor 的 y 轴为自下而上）。
        // 预览框实际为 guiTop+35 ~ guiTop+115（见 centerY 注释）；下方 guiTop+119 起是
        // 枪包说明区。旧值 by1=guiTop+163 把说明区也纳入裁剪，200 档握把会压进说明第一行。
        val scaleFactor = mc.displayWidth.toFloat() / this.width.toFloat()
        val bx0 = guiLeft + 6
        val bx1 = guiLeft + 128
        val by0 = guiTop + 35
        val by1 = guiTop + 115
        GL11.glPushAttrib(GL11.GL_SCISSOR_BIT)
        GL11.glEnable(GL11.GL_SCISSOR_TEST)
        // 裁剪矩形四项必须同一单位：this.height 是 GUI 缩放坐标，先与 by1 相减再乘 scaleFactor；
        // 旧写法 `this.height - by1 * scaleFactor` 混用了 GUI 与帧缓冲单位，y 会变成负值，
        // GL 把整个裁剪框推到屏幕外，预览模型被全部裁掉（视觉表现为预览面板全空）。
        GL11.glScissor(
            (bx0 * scaleFactor).toInt(),
            ((this.height - by1) * scaleFactor).toInt(),
            ((bx1 - bx0) * scaleFactor).toInt(),
            ((by1 - by0) * scaleFactor).toInt(),
        )
        try {
            val rendered = TACZGuiModelPreviewRenderer.renderStackPreview(
                stack = recipe.result,
                centerX = centerX,
                centerY = centerY,
                scale = previewScale / 2.0f,
                yaw = previewYaw,
                pitch = previewPitch,
            )
            if (!rendered) {
                val scale = previewScale / 20f
                GlStateManager.pushMatrix()
                GlStateManager.translate((guiLeft + 60).toFloat(), (guiTop + 60).toFloat(), 250f)
                GlStateManager.scale(scale, scale, 1f)
                RenderHelper.enableGUIStandardItemLighting()
                itemRender.renderItemAndEffectIntoGUI(recipe.result, -8, -8)
                TACZAsciiFontHelper.renderItemOverlayIntoGUI(itemRender, fontRenderer, recipe.result, -8, -8, null)
                RenderHelper.disableStandardItemLighting()
                GlStateManager.popMatrix()
            }
        } finally {
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
            GL11.glPopAttrib()
        }
    }

    private fun canOpenHeldGunRefit(): Boolean {
        val player = mc.player ?: return false
        return LegacyGunRefitRuntime.canOpenRefit(player.heldItemMainhand)
    }

    private fun openRefitScreenFromWorkbench() {
        if (!canOpenHeldGunRefit()) {
            return
        }
        mc.player?.closeScreen()
        mc.addScheduledTask {
            mc.displayGuiScreen(GunRefitScreen())
        }
    }

    private fun refitTooltipLines(): List<String> {
        return if (canOpenHeldGunRefit()) {
            listOf(I18n.format("gui.tacz.gun_smith_table.refit"))
        } else {
            listOf(I18n.format("gui.tacz.gun_smith_table.refit.unavailable"))
        }
    }

    /**
     * 枪包信息。可用高度只有预览框下方到“打开改装”按钮之间的约 42px，原先按正常字号绘制
     * 最多 8 行会压到按钮下面甚至超出面板，这里与上游一样以半字号绘制并限制在可用区域内。
     */
    private fun renderPackInfo() {
        val recipe = selectedRecipe ?: return
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val packInfo = snapshot.packInfos[recipe.sourceNamespace]
        val x = guiLeft + 6
        val top = guiTop + 119
        val bottom = guiTop + 160
        if (packInfo == null) {
            TACZAsciiFontHelper.drawString(fontRenderer, I18n.format("gui.tacz.gun_smith_table.error"), x, top, 0xAF0000)
            return
        }
        val lines = mutableListOf<String>()
        lines += "${namespaceDisplayName(recipe.sourceNamespace)} v${packInfo.version}"
        val description = TACZGunPackPresentation.localizedText(snapshot, packInfo.description) ?: packInfo.description
        if (description.isNotBlank()) {
            lines += TACZAsciiFontHelper.listFormattedStringToWidth(fontRenderer, description, PACK_INFO_WRAP_WIDTH).take(3)
        }
        lines += I18n.format("gui.tacz.gun_smith_table.license") + packInfo.license
        if (packInfo.authors.isNotEmpty()) {
            lines += TACZAsciiFontHelper.listFormattedStringToWidth(
                fontRenderer,
                I18n.format("gui.tacz.gun_smith_table.authors") + packInfo.authors.joinToString(", "),
                PACK_INFO_WRAP_WIDTH,
            ).take(2)
        }
        lines += I18n.format("gui.tacz.gun_smith_table.date") + packInfo.date

        val lineHeight = 5
        val maxLines = (bottom - top) / lineHeight
        GlStateManager.pushMatrix()
        GlStateManager.translate(x.toFloat(), top.toFloat(), 0f)
        GlStateManager.scale(0.5f, 0.5f, 1f)
        lines.take(maxLines).forEachIndexed { index, line ->
            TACZAsciiFontHelper.drawString(fontRenderer, line, 0, index * lineHeight * 2, 0x555555)
        }
        GlStateManager.popMatrix()
    }

    private fun drawPackFilterPanel() {
        drawPanel(guiLeft + 4, guiTop + 18, guiLeft + 130, guiTop + 180)
    }

    private fun renderIngredients() {
        val recipe = selectedRecipe ?: return
        recipe.materials.take(MAX_INGREDIENTS).forEachIndexed { index, ingredient ->
            val column = index % 2
            val row = index / 2
            val x = guiLeft + 254 + 45 * column
            val y = guiTop + 62 + 17 * row
            val matchingStacks = displayStacks(ingredient)
            if (matchingStacks.isNotEmpty()) {
                val stack = cyclingStack(matchingStacks)
                // 背景层绘制时 GUI 物品光照处于关闭状态，不开启会导致 3D/自定义渲染物品发暗
                RenderHelper.enableGUIStandardItemLighting()
                itemRender.renderItemAndEffectIntoGUI(stack, x, y)
                RenderHelper.disableStandardItemLighting()
            }
            val need = ingredient.count
            val has = ingredientCounts[index] ?: 0
            val color = if (mc.player?.capabilities?.isCreativeMode == true || has >= need) 0xFFFFFF else 0xFF0000
            GlStateManager.pushMatrix()
            GlStateManager.translate(0f, 0f, 200f)
            GlStateManager.scale(0.5f, 0.5f, 1f)
            val label = if (mc.player?.capabilities?.isCreativeMode == true) "$need/∞" else "$need/$has"
            TACZAsciiFontHelper.drawString(fontRenderer, label, (x + 17) * 2, (y + 10) * 2, color)
            GlStateManager.popMatrix()
        }
    }

    private fun renderHoveredTooltips(mouseX: Int, mouseY: Int) {
        tabButtons.firstOrNull { it.isMouseOver(mouseX, mouseY) }?.let { button ->
            TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, listOf(button.tab.displayName), Runnable { drawHoveringText(listOf(button.tab.displayName), mouseX, mouseY) })
            return
        }
        buttonList.asSequence()
            .filterIsInstance<HoverTooltipButton>()
            .firstOrNull { it.isMouseOver(mouseX, mouseY) && it.tooltipLines.isNotEmpty() }
            ?.let { button ->
                TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, button.tooltipLines, Runnable { drawHoveringText(button.tooltipLines, mouseX, mouseY) })
                return
            }
        resultButtons.firstOrNull { it.isMouseOver(mouseX, mouseY) }?.let { button ->
            val tooltipFlag = if (mc.gameSettings.advancedItemTooltips) ITooltipFlag.TooltipFlags.ADVANCED else ITooltipFlag.TooltipFlags.NORMAL
            val tooltipLines = button.recipe.result.getTooltip(mc.player, tooltipFlag)
            TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, tooltipLines, Runnable { renderToolTip(button.recipe.result, mouseX, mouseY) })
            return
        }
        selectedRecipe?.materials?.take(MAX_INGREDIENTS)?.forEachIndexed { index, ingredient ->
            val column = index % 2
            val row = index / 2
            val x = guiLeft + 254 + 45 * column
            val y = guiTop + 62 + 17 * row
            if (mouseX in x until (x + 16) && mouseY in y until (y + 16)) {
                val stacks = displayStacks(ingredient)
                if (stacks.isNotEmpty()) {
                    // GUI04：悬停与图标轮播共用同一时间索引，避免"图标显示 B、tooltip 名称是 A"。
                    val hoveredStack = cyclingStack(stacks)
                    val tooltipFlag = if (mc.gameSettings.advancedItemTooltips) ITooltipFlag.TooltipFlags.ADVANCED else ITooltipFlag.TooltipFlags.NORMAL
                    val tooltipLines = hoveredStack.getTooltip(mc.player, tooltipFlag)
                    TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, tooltipLines, Runnable { renderToolTip(hoveredStack, mouseX, mouseY) })
                } else {
                    val lines = listOf(I18n.format("gui.tacz.gun_smith_table.missing_ingredient"))
                    TACZAsciiFontHelper.runWithTemporaryUnicodeFlagDisabled(fontRenderer, lines, Runnable { drawHoveringText(lines, mouseX, mouseY) })
                }
                return
            }
        }
    }

    /**
     * 用于显示的材料物品。矿物词典材料常带通配元数据（32767），直接渲染会显示为紫黑色的缺失材质，
     * 这里与 JEI 一样换成元数据 0 再显示。
     */
    private fun displayStacks(ingredient: LegacyGunSmithIngredient): List<ItemStack> =
        // 必须显式调用 public 方法 getMatchingStacks()；属性语法 .matchingStacks 会被解析为
        // 对 private 字段 matchingStacks 的 getfield，运行期没装 JEI（AT 不生效）时会 IllegalAccessError
        ingredient.ingredient.getMatchingStacks().map { stack ->
            stack.copy().also { copy ->
                if (copy.metadata == OreDictionary.WILDCARD_VALUE) {
                    copy.itemDamage = 0
                }
            }
        }

    /** GUI04：图标轮播与 tooltip 共用的时间索引（1 秒一项，与上游同帧索引语义一致）。 */
    private fun cyclingStack(stacks: List<ItemStack>): ItemStack =
        stacks[(System.currentTimeMillis() / 1_000L % stacks.size.toLong()).toInt()]

    private fun scrollResults(wheel: Int) {
        val maxPage = ((selectedRecipeList.size - 1).coerceAtLeast(0)) / RESULTS_PER_PAGE
        if (wheel > 0) {
            indexPage = (indexPage - 1).coerceAtLeast(0)
        } else if (wheel < 0) {
            indexPage = (indexPage + 1).coerceAtMost(maxPage)
        }
        rebuildWidgets()
    }

    private fun scrollPacks(wheel: Int) {
        val maxPage = ((allNamespaces.size - 1).coerceAtLeast(0)) / PACKS_PER_PAGE
        if (wheel > 0) {
            packPage = (packPage - 1).coerceAtLeast(0)
        } else if (wheel < 0) {
            packPage = (packPage + 1).coerceAtMost(maxPage)
        }
        rebuildWidgets()
    }

    private fun isInsideResultArea(mouseX: Int, mouseY: Int): Boolean =
        mouseX in (guiLeft + 143)..(guiLeft + 237) && mouseY in (guiTop + 66)..(guiTop + 151)

    private fun isInsidePackArea(mouseX: Int, mouseY: Int): Boolean =
        mouseX in (guiLeft + 6)..(guiLeft + 128) && mouseY in (guiTop + 70)..(guiTop + 168)

    private fun namespaceDisplayName(namespace: String): String {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val key = snapshot.packInfos[namespace]?.name
        return com.tacz.legacy.common.resource.TACZGunPackPresentation.localizedText(snapshot, key)
            ?: namespace
    }

    private fun drawPanel(left: Int, top: Int, right: Int, bottom: Int, fillColor: Int = 0x7A161616.toInt()) {
        drawRect(left, top, right, bottom, fillColor)
        drawHorizontalLine(left, right - 1, top, 0xFFF3EFE0.toInt())
        drawHorizontalLine(left, right - 1, bottom - 1, 0xAA4A4A4A.toInt())
        drawVerticalLine(left, top, bottom - 1, 0xFFF3EFE0.toInt())
        drawVerticalLine(right - 1, top, bottom - 1, 0xAA4A4A4A.toInt())
    }

    private interface HoverTooltipButton {
        val tooltipLines: List<String>
        fun isMouseOver(mouseX: Int, mouseY: Int): Boolean
    }

    private inner class FlatButton(
        id: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        displayString: String,
        private val selected: Boolean = false,
        override val tooltipLines: List<String> = emptyList(),
    ) : GuiButton(id, x, y, width, height, displayString), HoverTooltipButton {
        override fun drawButton(mc: net.minecraft.client.Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
            if (!visible) {
                return
            }
            hovered = isMouseOver(mouseX, mouseY)
            val fill = when {
                selected -> 0xAF303030.toInt()
                hovered -> 0xAF2A2A2A.toInt()
                else -> 0xAF222222.toInt()
            }
            drawRect(x, y, x + width, y + height, fill)
            val border = if (hovered || selected) 0xFFF3EFE0.toInt() else 0xFF5A5A5A.toInt()
            drawHorizontalLine(x, x + width - 1, y, border)
            drawHorizontalLine(x, x + width - 1, y + height - 1, border)
            drawVerticalLine(x, y, y + height - 1, border)
            drawVerticalLine(x + width - 1, y, y + height - 1, border)
            val textColor = if (enabled) 0xF3EFE0 else 0x777777
            TACZAsciiFontHelper.drawCenteredStringWithShadow(fontRenderer, displayString, x + width / 2, y + (height - 8) / 2, textColor)
        }

        override fun isMouseOver(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
    }

    private inner class TexturedButton(
        id: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        private val u: Int,
        private val v: Int,
        override val tooltipLines: List<String> = emptyList(),
    ) : GuiButton(id, x, y, width, height, ""), HoverTooltipButton {
        override fun drawButton(mc: net.minecraft.client.Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
            if (!visible) {
                return
            }
            hovered = isMouseOver(mouseX, mouseY)
            mc.textureManager.bindTexture(TEXTURE)
            GlStateManager.color(1f, 1f, 1f, 1f)
            if (hovered) {
                drawTexturedModalRect(x - 1, y - 1, (u - 1).coerceAtLeast(0), (v - 1).coerceAtLeast(0), width + 2, height + 2)
            } else {
                drawTexturedModalRect(x, y, u, v, width, height)
            }
        }

        override fun isMouseOver(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
    }

    private inner class TabButton(
        id: Int,
        x: Int,
        y: Int,
        val tab: LegacyGunSmithTab,
        private val selected: Boolean,
    ) : GuiButton(id, x, y, 24, 25, "") {
        override fun drawButton(mc: net.minecraft.client.Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
            if (!visible) {
                return
            }
            hovered = isMouseOver(mouseX, mouseY)
            mc.textureManager.bindTexture(TEXTURE)
            val vOffset = if (hovered) 204 + height else 204
            val uOffset = if (selected) 0 else 26
            GlStateManager.enableBlend()
            GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ZERO,
            )
            drawTexturedModalRect(x, y, uOffset, vOffset, width, height)
            GlStateManager.disableBlend()
            RenderHelper.enableGUIStandardItemLighting()
            itemRender.renderItemAndEffectIntoGUI(tab.icon, x + 4, y + 5)
            RenderHelper.disableStandardItemLighting()
        }

        fun isMouseOver(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
    }

    private inner class ResultButton(
        id: Int,
        x: Int,
        y: Int,
        val recipe: LegacyGunSmithRecipe,
        private val selected: Boolean,
    ) : GuiButton(id, x, y, 94, 16, "") {
        override fun drawButton(mc: net.minecraft.client.Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
            if (!visible) {
                return
            }
            hovered = isMouseOver(mouseX, mouseY)
            mc.textureManager.bindTexture(TEXTURE)
            when {
                selected && hovered -> drawTexturedModalRect(x - 1, y - 1, 52, 229, width + 2, height + 2)
                selected -> drawTexturedModalRect(x, y, 53, 230, width, height)
                hovered -> drawTexturedModalRect(x - 1, y - 1, 52, 211, width + 2, height + 2)
                else -> drawTexturedModalRect(x, y, 53, 212, width, height)
            }
            RenderHelper.enableGUIStandardItemLighting()
            // T20：结果列表也走 3D 预览（失败时回退 2D 图标）
            val rendered3d = TACZGuiModelPreviewRenderer.renderStackPreview(
                recipe.result,
                (x + 9).toFloat(),
                (y + 8).toFloat(),
                9.0f,
            )
            if (!rendered3d) {
                itemRender.renderItemAndEffectIntoGUI(recipe.result, x + 1, y)
            }
            RenderHelper.disableStandardItemLighting()
            // GUI05：名称裁剪到 x+20..x+74，与 x+76 起的数量文本互不侵入；
            // 悬停时该行已有完整物品 tooltip（renderHoveredTooltips 的 renderToolTip）。
            val name = TACZAsciiFontHelper.trimStringToWidth(fontRenderer, recipe.result.displayName, 54)
            TACZAsciiFontHelper.drawString(fontRenderer, name, x + 20, y + 4, 0xFFFFFF)
            if (recipe.result.count > 1) {
                TACZAsciiFontHelper.drawString(fontRenderer, "x${recipe.result.count}", x + 76, y + 4, 0xDDDDDD)
            }
        }

        fun isMouseOver(mouseX: Int, mouseY: Int): Boolean = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height
    }

    private companion object {
        val TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/gun_smith_table.png")
        val SIDE_TEXTURE: ResourceLocation = ResourceLocation(TACZLegacy.MOD_ID, "textures/gui/gun_smith_table_side.png")

        const val TITLE_COLOR: Int = 0x555555
        const val SEARCH_FIELD_ID: Int = 99
        const val BUTTON_FILTER: Int = 1
        const val BUTTON_CRAFT: Int = 2
        const val BUTTON_TYPE_PREV: Int = 3
        const val BUTTON_TYPE_NEXT: Int = 4
        const val BUTTON_RESULT_PREV: Int = 5
        const val BUTTON_RESULT_NEXT: Int = 6
        const val BUTTON_SCALE_UP: Int = 7
        const val BUTTON_SCALE_DOWN: Int = 8
        const val BUTTON_SCALE_RESET: Int = 9
        const val BUTTON_BY_HAND: Int = 10
        const val BUTTON_SELECT_ALL: Int = 11
        const val BUTTON_URL: Int = 12
        const val BUTTON_PACK_PREV: Int = 13
        const val BUTTON_PACK_NEXT: Int = 14
        const val BUTTON_REFIT: Int = 15
        /** 半字号绘制时的换行宽度（对应正常字号下约 122px） */
        const val PACK_INFO_WRAP_WIDTH: Int = 244
        const val BUTTON_TAB_BASE: Int = 1000
        const val BUTTON_RESULT_BASE: Int = 2000
        const val BUTTON_PACK_BASE: Int = 3000
        const val URL_CONFIRM_ID: Int = 77
        const val TABS_PER_PAGE: Int = 7
        const val RESULTS_PER_PAGE: Int = 6
        const val PACKS_PER_PAGE: Int = 7
        const val MAX_INGREDIENTS: Int = 12
    }
}

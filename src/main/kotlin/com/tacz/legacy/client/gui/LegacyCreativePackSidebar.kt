package com.tacz.legacy.client.gui

import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.LegacyBlockItem
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.gui.inventory.GuiContainerCreative
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.texture.TextureManager
import net.minecraft.creativetab.CreativeTabs
import net.minecraft.item.ItemStack
import net.minecraft.util.NonNullList
import net.minecraft.util.ResourceLocation
import net.minecraftforge.client.event.GuiScreenEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.input.Mouse
import java.util.Objects
import javax.annotation.Nullable

/**
 * S6 创造侧栏（上游 CreativePackFilters 的 1.12 等价）：
 * 创造物品栏 TaCZ 标签页左侧按枪包命名空间分组过滤（选中包→item 列表只显示该包内容）。
 *
 * 与上游差异（UPSTREAM-DIFF §12 登记）：
 * - 接入方式：上游 mixin 注入 CreativeModeInventoryScreen 五处；本侧 Accessor mixin 只取
 *   selectedTabIndex/currentScroll 两个私有字段，其余走 Forge GuiScreen 事件。
 * - 皮肤：上游 recipe_book.png 九宫格 tab；本侧简化矩形底+选中亮框（视觉 A 类）。
 * - 内容判定：上游 IBlock 接口；本侧 LegacyBlockItem 实例判定+getBlockId（接口未在本侧定义）。
 * - tooltip：上游框架 Tooltip；本侧自绘（GuiScreen.drawHoveringText 为 protected）。
 */
@SideOnly(Side.CLIENT)
public object LegacyCreativePackSidebar {

    internal const val VISIBLE_PACKS = 3
    internal const val TAB_HEIGHT = 26
    internal const val TAB_SPACING = 29
    internal const val TAB_WIDTH = 32
    internal const val TACZ_TAB_PREFIX = "tacz."   // 1.12.2 CreativeTabs label 原样（"tacz.other"），无 vanilla 翻译键 tab. 前缀

    /** 上游 ALL_PACKS_ICON：assets/tacz/textures/gui/creative_pack_all.png（64x64 整图缩放到 16x16 绘制）。 */
    internal val ALL_PACKS_ICON = ResourceLocation("tacz", "textures/gui/creative_pack_all.png")

    private var sidebar: LegacyCreativePackFilters? = null

    @SubscribeEvent
    public fun onInitGui(event: GuiScreenEvent.InitGuiEvent.Post) {
        val screen = event.gui as? GuiContainerCreative ?: return
        // 每次打开创造界面都是新的 GuiContainerCreative 实例：单例 filters 必须随之重建，
        // 否则 sidebar 仍持有旧 screen（showItems 改旧容器的 itemList，新界面点击无反应）。
        val existing = sidebar
        if (existing == null || !existing.isFor(screen)) {
            sidebar = LegacyCreativePackFilters(screen)
        }
        sidebar?.init(event.buttonList, currentTab(screen))
    }

    @SubscribeEvent
    public fun onDrawScreenPre(event: GuiScreenEvent.DrawScreenEvent.Pre) {
        val screen = event.gui as? GuiContainerCreative ?: return
        sidebar?.updateTab(currentTab(screen), false)
    }

    @SubscribeEvent
    public fun onDrawScreenPost(event: GuiScreenEvent.DrawScreenEvent.Post) {
        val screen = event.gui as? GuiContainerCreative ?: return
        sidebar?.renderTooltips(event.mouseX, event.mouseY)
    }

    @SubscribeEvent
    public fun onMouseInput(event: GuiScreenEvent.MouseInputEvent.Pre) {
        val screen = event.gui as? GuiContainerCreative ?: return
        val wheel = Mouse.getEventDWheel()
        if (wheel != 0 && sidebar?.mouseScrolled(wheel) == true) {
            event.isCanceled = true
        }
    }

    private fun currentTab(screen: GuiContainerCreative): CreativeTabs {
        val index = GuiTabAccess.selectedTabIndex()
        return CreativeTabs.CREATIVE_TAB_ARRAY.getOrNull(index) ?: CreativeTabs.SEARCH
    }

    /** 纯函数：上游 getContentId 等价（content id 决定 namespace 分组）。 */
    public fun getContentId(stack: ItemStack): ResourceLocation {
        val item = stack.item
        if (item is IGun) {
            return item.getGunId(stack)
        }
        if (item is IAmmo) {
            return item.getAmmoId(stack)
        }
        if (item is IAttachment) {
            return item.getAttachmentId(stack)
        }
        if (item is LegacyBlockItem) {
            return item.getBlockId(stack)
        }
        if (item is IAmmoBox) {
            val ammoId = item.getAmmoId(stack)
            if (ammoId != null && ammoId != DefaultAssets.EMPTY_AMMO_ID) {
                return ammoId
            }
        }
        return item.registryName ?: ResourceLocation("minecraft", "unknown")
    }

    /** 纯函数：上游 groupItems 等价（保留全部 NBT 变体，LinkedHashMap 保序）。 */
    public fun groupItems(items: Collection<ItemStack>): Map<String, MutableList<ItemStack>> {
        val groups = LinkedHashMap<String, MutableList<ItemStack>>()
        for (stack in items) {
            if (!stack.isEmpty) {
                groups.getOrPut(getContentId(stack).namespace) { mutableListOf() }.add(stack.copy())
            }
        }
        return groups
    }
}

/**
 * selectedTabIndex/currentScroll 的反射访问。
 * 两次活验崩溃教训：
 * 1. mixinbooter-11.17 的 Mixin 0.8 不支持接口 static @Accessor（运行时 NoSuchMethodError
 *    getSelectedTabIndex$tacz_$md$...）；mixin 方案作废。
 * 2. ReflectionHelper.findField 不做运行时重映射，SRG/MCP 双名直查在生产 SRG 环境下
 *    NoSuchFieldException。必须用 ObfuscationReflectionHelper（内部 Remapper deobf SRG 名，
 *    dev 环境自动映射回 MCP 名）。传入 srgName（field_XXXXX_X），static 字段传 screen 亦可
 *    （Field.get 对 static 字段忽略 instance）。
 */
@SideOnly(Side.CLIENT)
internal object GuiTabAccess {
    private fun selectedTabIndexStatic(): Int {
        val screen = Minecraft.getMinecraft().currentScreen as? GuiContainerCreative
        return runCatching {
            net.minecraftforge.fml.common.ObfuscationReflectionHelper.getPrivateValue<Int, GuiContainerCreative?>(
                GuiContainerCreative::class.java, screen, "field_147058_w",
            )
        }.getOrNull() ?: CreativeTabs.INVENTORY.index
    }

    internal fun selectedTabIndex(): Int = selectedTabIndexStatic()

    internal fun currentScroll(): Float {
        val screen = Minecraft.getMinecraft().currentScreen as? GuiContainerCreative ?: return 0f
        return runCatching {
            net.minecraftforge.fml.common.ObfuscationReflectionHelper.getPrivateValue<Float, GuiContainerCreative?>(
                GuiContainerCreative::class.java, screen, "field_147067_x",
            )
        }.getOrNull() ?: 0f
    }

    internal fun setCurrentScroll(value: Float) {
        val screen = Minecraft.getMinecraft().currentScreen as? GuiContainerCreative ?: return
        runCatching {
            net.minecraftforge.fml.common.ObfuscationReflectionHelper.setPrivateValue(
                GuiContainerCreative::class.java, screen, value, "field_147067_x",
            )
        }
    }
}

/** 核心逻辑（上游 CreativePackFilters 等价）。 */
@SideOnly(Side.CLIENT)
internal class LegacyCreativePackFilters(private val screen: GuiContainerCreative) {

    private val selections = HashMap<Int, String?>()
    private val buttons = ArrayList<PackFilterButton>()
    private var previousButton: ArrowButton? = null
    private var nextButton: ArrowButton? = null
    private var currentTab: CreativeTabs? = null
    private var lastSnapshot: Any? = null
    private var packScroll = 0
    private var options: List<LegacyCreativePackFilters.FilterOption> = emptyList()

    /** 当前 filters 绑定的界面实例（GuiContainerCreative 每次打开都重建，见 onInitGui）。 */
    internal fun isFor(candidate: GuiScreen): Boolean = screen === candidate

    public fun init(buttonList: MutableList<GuiButton>, tab: CreativeTabs?) {
        buttons.clear()
        for (i in 0..LegacyCreativePackSidebar.VISIBLE_PACKS) {
            val button = PackFilterButton(BUTTON_BASE_ID + i)
            buttons.add(button)
            buttonList.add(button)
        }
        previousButton = ArrowButton(PREV_BUTTON_ID, "▲", -1)
        nextButton = ArrowButton(NEXT_BUTTON_ID, "▼", 1)
        buttonList.add(previousButton!!)
        buttonList.add(nextButton!!)
        layout()
        updateTab(tab, true)
    }

    private fun layout() {
        val left = screen.guiLeft - 28
        val top = screen.guiTop + 11
        for ((i, button) in buttons.withIndex()) {
            button.x = left
            button.y = top + LegacyCreativePackSidebar.TAB_SPACING * i
        }
        previousButton?.let {
            it.x = screen.guiLeft - 24
            it.y = screen.guiTop - 3
        }
        nextButton?.let {
            it.x = screen.guiLeft - 24
            it.y = screen.guiTop + 127
        }
    }

    public fun updateTab(tab: CreativeTabs?, force: Boolean) {
        if (!LegacyConfigManager.client.renderCreativePackSidebar) {
            if (currentTab == tab) {
                showItems(null)
            }
            selections.clear()
            hideWidgets()
            return
        }
        val label = tab?.getTabLabel() ?: return hideWidgets()
        if (!label.startsWith(LegacyCreativePackSidebar.TACZ_TAB_PREFIX)) {
            return hideWidgets()
        }
        val tabIndex = tab.index
        val snapshot = TACZGunPackRuntimeRegistry.currentSnapshotForJava()
        if (!force && currentTab == tab && lastSnapshot === snapshot) {
            return
        }
        if (currentTab != tab) {
            packScroll = 0
        }
        currentTab = tab
        lastSnapshot = snapshot

        val source = NonNullList.create<ItemStack>()
        tab.displayAllRelevantItems(source)
        val newOptions = ArrayList<FilterOption>()
        newOptions.add(FilterOption(null, i18n("gui.tacz.creative_pack_filter.all"), ItemStack.EMPTY, LegacyCreativePackSidebar.ALL_PACKS_ICON, source.map { it.copy() }))
        val packInfos = snapshot.packInfos
        LegacyCreativePackSidebar.groupItems(source).forEach { (namespace, items) ->
            val info = packInfos[namespace]
            val name = if (info == null || info.name.isBlank() || info.name == "custom.tacz.error.no_name") {
                namespace
            } else {
                resolveName(info.name)
            }
            var logo: ResourceLocation? = info?.logoResource(namespace)
            if (logo != null && !resourceExists(logo)) {
                logo = null
            }
            val option = FilterOption(namespace, name, items.first().copy(), logo, items)
            if (namespace == "tacz") {
                newOptions.add(1, option)
            } else {
                newOptions.add(option)
            }
        }
        selections[tabIndex]?.let { selected ->
            if (newOptions.none { it.namespace == selected }) {
                selections.remove(tabIndex)
            }
        }
        options = newOptions
        packScroll = packScroll.coerceIn(0, maxScroll())
        updateButtons()
        applyFilter()
    }

    private fun hideWidgets() {
        currentTab = null
        lastSnapshot = null
        buttons.forEach { it.setOption(null) }
        previousButton?.let { it.visible = false; it.enabled = false }
        nextButton?.let { it.visible = false; it.enabled = false }
    }

    private fun maxScroll(): Int {
        return maxOf(0, options.size - 1 - LegacyCreativePackSidebar.VISIBLE_PACKS)
    }

    private fun updateButtons() {
        if (options.isEmpty()) {
            return
        }
        buttons[0].setOption(options[0])
        for (i in 1 until buttons.size) {
            val optionIndex = packScroll + i
            buttons[i].setOption(if (optionIndex < options.size) options[optionIndex] else null)
        }
        val maxScroll = maxScroll()
        previousButton?.let {
            it.visible = maxScroll > 0
            it.enabled = packScroll > 0
        }
        nextButton?.let {
            it.visible = maxScroll > 0
            it.enabled = packScroll < maxScroll
        }
    }

    internal fun select(option: FilterOption) {
        val tabIndex = currentTab?.index ?: return
        if (option.namespace == null) {
            selections.remove(tabIndex)
        } else {
            selections[tabIndex] = option.namespace
        }
        applyFilter()
    }

    private fun applyFilter() {
        if (options.isEmpty()) {
            return
        }
        val selected = selections[currentTab?.index ?: return]
        val option = options.firstOrNull { it.namespace == selected } ?: options[0]
        showItems(option.items)
    }

    private fun showItems(items: List<ItemStack>?) {
        val container = screen.inventorySlots as? GuiContainerCreative.ContainerCreative ?: return
        container.itemList.clear()
        if (items != null) {
            items.forEach { container.itemList.add(it.copy()) }
        } else {
            currentTab?.displayAllRelevantItems(container.itemList)
        }
        GuiTabAccess.setCurrentScroll(0f)
        container.scrollTo(0f)
    }

    public fun mouseScrolled(wheel: Int): Boolean {
        if (!LegacyConfigManager.client.renderCreativePackSidebar || currentTab == null || wheel == 0) {
            return false
        }
        val mc = Minecraft.getMinecraft()
        val x = screen.guiLeft - 28
        val y = screen.guiTop + 11
        val mouseX = Mouse.getEventX() * screen.width / mc.displayWidth
        val mouseY = screen.height - Mouse.getEventY() * screen.height / mc.displayHeight - 1
        if (mouseX >= x && mouseX < x + LegacyCreativePackSidebar.TAB_WIDTH &&
            mouseY >= y && mouseY < y + LegacyCreativePackSidebar.TAB_SPACING * LegacyCreativePackSidebar.VISIBLE_PACKS + LegacyCreativePackSidebar.TAB_HEIGHT
        ) {
            scrollPacks(if (wheel > 0) -1 else 1)
            return true
        }
        return false
    }

    private fun scrollPacks(delta: Int) {
        packScroll = (packScroll + delta).coerceIn(0, maxScroll())
        updateButtons()
    }

    public fun renderTooltips(mouseX: Int, mouseY: Int) {
        for (button in buttons) {
            if (button.option != null && button.isMouseOverRaw(mouseX, mouseY)) {
                drawTooltip(listOf(button.option!!.name), mouseX, mouseY)
                return
            }
        }
        // GUI06：翻页箭头补提示（上游 CreativePackFilters 标准提示语义）
        previousButton?.let { b ->
            if (b.visible && b.enabled && mouseX >= b.x && mouseX < b.x + b.width && mouseY >= b.y && mouseY < b.y + b.height) {
                drawTooltip(listOf(i18n("gui.tacz.creative_pack_filter.scroll_previous")), mouseX, mouseY)
                return
            }
        }
        nextButton?.let { b ->
            if (b.visible && b.enabled && mouseX >= b.x && mouseX < b.x + b.width && mouseY >= b.y && mouseY < b.y + b.height) {
                drawTooltip(listOf(i18n("gui.tacz.creative_pack_filter.scroll_next")), mouseX, mouseY)
            }
        }
    }

    private fun drawTooltip(lines: List<String>, mouseX: Int, mouseY: Int) {
        val font = Minecraft.getMinecraft().fontRenderer
        val screen = Minecraft.getMinecraft().currentScreen
        val screenWidth = screen?.width ?: 480
        val screenHeight = screen?.height ?: 320
        // GUI06：超长包名按最大宽换行（上游 Tooltip 自带换行），并把整框钳制在屏幕内。
        val wrapped = lines.flatMap { font.listFormattedStringToWidth(it, 200).toList() }
        val textWidth = wrapped.maxOf { font.getStringWidth(it) }
        var x = mouseX + 12
        var y = mouseY - 12
        val height = wrapped.size * (font.FONT_HEIGHT + 2) + 4
        val width = textWidth + 8
        drawRect(x - 3, y - 3, x + width - 3, y + height - 3, 0xF0100010.toInt())
        drawRect(x - 2, y - 2, x + width - 2, y + height - 4, 0xF0100010.toInt())
        drawRect(x - 3, y - 3, x + width - 4, y + height - 4, 0x505000FF)
        drawRect(x - 3, y - 3, x + width - 4, y + height - 4, 0x5028007F)
        if (x + width > screenWidth - 2) {
            x = (screenWidth - width - 2).coerceAtLeast(2)
        }
        if (y + height > screenHeight - 2) {
            y = (screenHeight - height - 2).coerceAtLeast(2)
        }
        if (y < 2) {
            y = 2
        }
        var ty = y
        for (line in wrapped) {
            font.drawStringWithShadow(line, x.toFloat(), ty.toFloat(), 0xFFFFFF)
            ty += font.FONT_HEIGHT + 2
        }
    }

    private fun drawRect(left: Int, top: Int, right: Int, bottom: Int, color: Int) {
        GuiScreen.drawRect(left, top, right, bottom, color)
    }

    private fun resolveName(key: String): String {
        return if (key.startsWith("custom.") || key.startsWith("item.") || key.startsWith("block.") || key.startsWith("gui.")) {
            i18n(key)
        } else {
            key
        }
    }

    private fun resourceExists(location: ResourceLocation): Boolean {
        return runCatching {
            Minecraft.getMinecraft().resourceManager.getResource(location) != null
        }.getOrDefault(false)
    }

    /** 一个过滤选项（上游 FilterOption record）。 */
    internal class FilterOption(
        @field:Nullable @Nullable val namespace: String?,
        val name: String,
        val icon: ItemStack,
        @field:Nullable @Nullable val logo: ResourceLocation?,
        val items: List<ItemStack>,
    )

    /** 侧栏过滤按钮：自定义绘制（底色+logo/icon+选中亮框），点击经 mousePressed。 */
    internal inner class PackFilterButton(id: Int) :
        GuiButton(id, 0, 0, LegacyCreativePackSidebar.TAB_WIDTH, LegacyCreativePackSidebar.TAB_HEIGHT, "") {

        @Nullable
        var option: FilterOption? = null
            private set

        fun setOption(option: FilterOption?) {
            this.option = option
            visible = option != null
            enabled = option != null
        }

        override fun mousePressed(mc: Minecraft, mouseX: Int, mouseY: Int): Boolean {
            if (enabled && visible && isMouseOverRaw(mouseX, mouseY)) {
                option?.let { select(it) }
                playPressSound(mc.soundHandler)
                return true
            }
            return false
        }

        override fun drawButton(mc: Minecraft, mouseX: Int, mouseY: Int, partialTicks: Float) {
            if (option == null) {
                return
            }
            val selected = Objects.equals(option!!.namespace, selections[currentTab?.index])
            drawRect(x, y, x + width, y + height, if (selected) 0xC8C8C8C8.toInt() else 0x80505050.toInt())
            drawRect(x, y, x + width, y + 1, if (selected) 0xFFFFFFFF.toInt() else 0xFF909090.toInt())
            drawRect(x, y, x + 1, y + height, if (selected) 0xFFFFFFFF.toInt() else 0xFF909090.toInt())
            drawRect(x + width - 1, y, x + width, y + height, 0xFF303030.toInt())
            drawRect(x, y + height - 1, x + width, y + height, 0xFF303030.toInt())
            val logo = option!!.logo
            if (logo != null) {
                drawLogo(logo, x + 8, y + 5)
            } else if (!option!!.icon.isEmpty) {
                mc.renderItem.renderItemAndEffectIntoGUI(option!!.icon, x + 8, y + 5)
            }
        }

        fun isMouseOverRaw(mouseX: Int, mouseY: Int): Boolean {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height
        }
    }

    /** 方向按钮（▲/▼ 滚动包列表，默认皮肤）。 */
    internal inner class ArrowButton(id: Int, text: String, private val delta: Int) :
        GuiButton(id, 0, 0, 20, 12, text) {
        override fun mousePressed(mc: Minecraft, mouseX: Int, mouseY: Int): Boolean {
            if (enabled && visible && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height) {
                scrollPacks(delta)
                playPressSound(mc.soundHandler)
                return true
            }
            return false
        }
    }

    private fun drawLogo(location: ResourceLocation, x: Int, y: Int) {
        val textureManager: TextureManager = Minecraft.getMinecraft().textureManager
        GlStateManager.enableBlend()
        GlStateManager.color(1f, 1f, 1f, 1f)
        textureManager.bindTexture(location)
        GuiScreen.drawModalRectWithCustomSizedTexture(x, y, 0f, 0f, 16, 16, 16f, 16f)
        GlStateManager.disableBlend()
    }

    public companion object {
        private const val BUTTON_BASE_ID = 3900
        private const val PREV_BUTTON_ID = 3998
        private const val NEXT_BUTTON_ID = 3999

        private fun i18n(key: String): String {
            return net.minecraft.client.resources.I18n.format(key)
        }
    }
}

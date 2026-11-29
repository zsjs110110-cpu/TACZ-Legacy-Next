package com.tacz.legacy.integration.jei.query

import com.tacz.legacy.integration.jei.query.LegacyJeiQueryDataBuilder.MAX_GUN_SHOW_COUNT
import mezz.jei.api.IGuiHelper
import mezz.jei.api.gui.IDrawable
import mezz.jei.api.gui.IRecipeLayout
import mezz.jei.api.ingredients.IIngredients
import mezz.jei.api.ingredients.VanillaTypes
import mezz.jei.api.recipe.IRecipeCategory
import mezz.jei.api.recipe.IRecipeWrapper
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.I18n
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation

/**
 * S5.1：JEI 四向查询分类（配件↔枪、枪↔弹药），布局与文案逐项对齐上游 1.2.0 的
 * `compat/jei/category` 四类（JEI 15 → 4.x API 适配）。
 *
 * 槽位坐标、背景尺寸、分页文字的位置全部照抄上游；差异只在 API 形态
 * （IRecipeLayoutBuilder+Role → slots.init+set，draw(entry,guiGraphics) → wrapper.drawInfo）。
 */

// ==================== 配件 → 枪（上游 AttachmentQueryCategory）====================

public class LegacyAttachmentQueryWrapper(
    public val entry: LegacyAttachmentQueryEntry,
) : IRecipeWrapper {

    override fun getIngredients(ingredients: IIngredients) {
        ingredients.setOutput(VanillaTypes.ITEM, entry.attachmentStack)
        val gunLists = entry.allowGunStacks.map { listOf(it) }.toMutableList()
        if (entry.extraAllowGunStacks.isNotEmpty()) {
            gunLists.add(entry.extraAllowGunStacks)
        }
        ingredients.setInputLists(VanillaTypes.ITEM, gunLists)
    }

    /** 上游 draw：extra 非空时在 (128,134) 画“更多...”。 */
    override fun drawInfo(
        minecraft: Minecraft,
        recipeWidth: Int,
        recipeHeight: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (entry.extraAllowGunStacks.isEmpty()) {
            return
        }
        val font = minecraft.fontRenderer
        val text = I18n.format("jei.tacz.attachment_query.more")
        font.drawString(text, 128, 134, 0x555555)
    }
}

public class LegacyAttachmentQueryCategory(
    private val guiHelper: IGuiHelper,
) : IRecipeCategory<LegacyAttachmentQueryWrapper> {

    private val background: IDrawable = guiHelper.createBlankDrawable(WIDTH, HEIGHT)
    private val slotDraw: IDrawable = guiHelper.slotDrawable
    private val icon: IDrawable? = LegacyJeiQueryIcons.attachmentQueryIcon(guiHelper)

    override fun getUid(): String = UID

    override fun getTitle(): String = I18n.format("jei.tacz.attachment_query.title")

    override fun getModName(): String = MOD_NAME

    override fun getBackground(): IDrawable = background

    override fun getIcon(): IDrawable? = icon

    override fun setRecipe(
        layout: IRecipeLayout,
        wrapper: LegacyAttachmentQueryWrapper,
        ingredients: IIngredients,
    ) {
        val slots = layout.itemStacks
        val frame = guiHelper.slotDrawable
        // 配件在正中央（上游 (72,0) OUTPUT）
        slots.init(OUTPUT_SLOT, false, 72, 0)
        slots.setBackground(OUTPUT_SLOT, frame)
        slots.set(OUTPUT_SLOT, wrapper.entry.attachmentStack)
        // 枪械逐行画，每行 9 个（上游 (col*18, 20+row*18) INPUT）
        val guns = wrapper.entry.allowGunStacks
        for (i in guns.indices) {
            val slot = OUTPUT_SLOT + 1 + i
            slots.init(slot, true, (i % GUNS_PER_ROW) * 18, 20 + (i / GUNS_PER_ROW) * 18)
            slots.setBackground(slot, frame)
            slots.set(slot, guns[i])
        }
        // 超出 60 把：最后一格为轮播物品（上游 extraAllowGunStacks）
        if (wrapper.entry.extraAllowGunStacks.isNotEmpty()) {
            val slot = OUTPUT_SLOT + 1 + guns.size
            val x = (guns.size % GUNS_PER_ROW) * 18
            val y = 20 + (guns.size / GUNS_PER_ROW) * 18
            slots.init(slot, true, x, y)
            slots.setBackground(slot, frame)
            slots.set(slot, wrapper.entry.extraAllowGunStacks)
        }
    }

    public companion object {
        public const val UID: String = "tacz.attachment_query"
        private const val MOD_NAME = "TaCZ-Legacy"
        private const val WIDTH = 160
        private const val HEIGHT = 145
        private const val OUTPUT_SLOT = 0
        private const val GUNS_PER_ROW = 9
    }
}

// ==================== 枪 → 配件（上游 GunAttachmentQueryCategory）====================

public class LegacyGunAttachmentQueryWrapper(
    public val entry: LegacyGunAttachmentQueryEntry,
) : IRecipeWrapper {

    override fun getIngredients(ingredients: IIngredients) {
        ingredients.setOutput(VanillaTypes.ITEM, entry.gunStack)
        ingredients.setInputLists(VanillaTypes.ITEM, entry.attachmentStacks.map { listOf(it) })
    }

    /** 上游 draw：分组标题（类型+总数）居中 y22；多页时页码 y145。 */
    override fun drawInfo(
        minecraft: Minecraft,
        recipeWidth: Int,
        recipeHeight: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        val font = minecraft.fontRenderer
        val typeName = I18n.format("tacz.type.${entry.attachmentType.serializedName}.name")
        val groupTitle = I18n.format("jei.tacz.gun_attachment_query.group", typeName, entry.totalAttachmentCount)
        font.drawString(groupTitle, (((WIDTH - font.getStringWidth(groupTitle)) / 2).toFloat()).toInt(), 22, 0x555555)
        if (entry.pageCount > 1) {
            val page = I18n.format("jei.tacz.gun_attachment_query.page", entry.pageNumber, entry.pageCount)
            font.drawString(page, (((WIDTH - font.getStringWidth(page)) / 2).toFloat()).toInt(), 145, 0x555555)
        }
    }

    private companion object {
        private const val WIDTH = 162
    }
}

public class LegacyGunAttachmentQueryCategory(
    private val guiHelper: IGuiHelper,
) : IRecipeCategory<LegacyGunAttachmentQueryWrapper> {

    private val background: IDrawable = guiHelper.createBlankDrawable(WIDTH, HEIGHT)
    private val icon: IDrawable? = LegacyJeiQueryIcons.gunAttachmentQueryIcon(guiHelper)

    override fun getUid(): String = UID

    override fun getTitle(): String = I18n.format("jei.tacz.gun_attachment_query.title")

    override fun getModName(): String = MOD_NAME

    override fun getBackground(): IDrawable = background

    override fun getIcon(): IDrawable? = icon

    override fun setRecipe(
        layout: IRecipeLayout,
        wrapper: LegacyGunAttachmentQueryWrapper,
        ingredients: IIngredients,
    ) {
        val slots = layout.itemStacks
        val frame = guiHelper.slotDrawable
        // 枪作为输出（上游 (73,1)）
        slots.init(OUTPUT_SLOT, false, 73, 1)
        slots.setBackground(OUTPUT_SLOT, frame)
        slots.set(OUTPUT_SLOT, wrapper.entry.gunStack)
        // 配件 9 列（上游 (1+col*18, 35+row*18)）
        val stacks = wrapper.entry.attachmentStacks
        for (i in stacks.indices) {
            val slot = OUTPUT_SLOT + 1 + i
            slots.init(slot, true, 1 + (i % COLUMNS) * 18, 35 + (i / COLUMNS) * 18)
            slots.setBackground(slot, frame)
            slots.set(slot, stacks[i])
        }
    }

    public companion object {
        public const val UID: String = "tacz.gun_attachment_query"
        private const val MOD_NAME = "TaCZ-Legacy"
        private const val WIDTH = 162
        private const val HEIGHT = 156
        private const val OUTPUT_SLOT = 0
        private const val COLUMNS = 9
    }
}

// ==================== 枪 → 弹药（上游 GunAmmoQueryCategory）====================

public class LegacyGunAmmoQueryWrapper(
    public val entry: LegacyGunAmmoQueryEntry,
) : IRecipeWrapper {

    override fun getIngredients(ingredients: IIngredients) {
        ingredients.setOutput(VanillaTypes.ITEM, entry.gunStack)
        ingredients.setInput(VanillaTypes.ITEM, entry.ammoStack)
    }

    /** 上游 draw：“使用弹药”标签居中 y24。 */
    override fun drawInfo(
        minecraft: Minecraft,
        recipeWidth: Int,
        recipeHeight: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        val font = minecraft.fontRenderer
        val label = I18n.format("jei.tacz.gun_ammo_query.ammo")
        font.drawString(label, (((WIDTH - font.getStringWidth(label)) / 2).toFloat()).toInt(), 24, 0x555555)
    }

    private companion object {
        private const val WIDTH = 162
    }
}

public class LegacyGunAmmoQueryCategory(
    private val guiHelper: IGuiHelper,
) : IRecipeCategory<LegacyGunAmmoQueryWrapper> {

    private val background: IDrawable = guiHelper.createBlankDrawable(WIDTH, HEIGHT)
    private val icon: IDrawable? = LegacyJeiQueryIcons.gunAmmoQueryIcon(guiHelper)

    override fun getUid(): String = UID

    override fun getTitle(): String = I18n.format("jei.tacz.gun_ammo_query.title")

    override fun getModName(): String = MOD_NAME

    override fun getBackground(): IDrawable = background

    override fun getIcon(): IDrawable? = icon

    override fun setRecipe(
        layout: IRecipeLayout,
        wrapper: LegacyGunAmmoQueryWrapper,
        ingredients: IIngredients,
    ) {
        val slots = layout.itemStacks
        val frame = guiHelper.slotDrawable
        // 枪 (73,1) OUTPUT；弹药 (73,39) INPUT（上游同坐标）
        slots.init(OUTPUT_SLOT, false, 73, 1)
        slots.setBackground(OUTPUT_SLOT, frame)
        slots.set(OUTPUT_SLOT, wrapper.entry.gunStack)
        slots.init(OUTPUT_SLOT + 1, true, 73, 39)
        slots.setBackground(OUTPUT_SLOT + 1, frame)
        slots.set(OUTPUT_SLOT + 1, wrapper.entry.ammoStack)
    }

    public companion object {
        public const val UID: String = "tacz.gun_ammo_query"
        private const val MOD_NAME = "TaCZ-Legacy"
        private const val WIDTH = 162
        private const val HEIGHT = 58
        private const val OUTPUT_SLOT = 0
    }
}

// ==================== 弹药 → 枪（上游 AmmoQueryCategory）====================

public class LegacyAmmoQueryWrapper(
    public val entry: LegacyAmmoQueryEntry,
) : IRecipeWrapper {

    override fun getIngredients(ingredients: IIngredients) {
        ingredients.setOutput(VanillaTypes.ITEM, entry.ammoStack)
        ingredients.setInputLists(VanillaTypes.ITEM, entry.gunStacks.map { listOf(it) })
    }

    /** 上游 draw：“适用枪械（N）”居中 y22；多页时页码 y145。 */
    override fun drawInfo(
        minecraft: Minecraft,
        recipeWidth: Int,
        recipeHeight: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        val font = minecraft.fontRenderer
        val gunsLabel = I18n.format("jei.tacz.ammo_query.guns", entry.totalGunCount)
        font.drawString(gunsLabel, (((WIDTH - font.getStringWidth(gunsLabel)) / 2).toFloat()).toInt(), 22, 0x555555)
        if (entry.pageCount > 1) {
            val page = I18n.format("jei.tacz.ammo_query.page", entry.pageNumber, entry.pageCount)
            font.drawString(page, (((WIDTH - font.getStringWidth(page)) / 2).toFloat()).toInt(), 145, 0x555555)
        }
    }

    private companion object {
        private const val WIDTH = 162
    }
}

public class LegacyAmmoQueryCategory(
    private val guiHelper: IGuiHelper,
) : IRecipeCategory<LegacyAmmoQueryWrapper> {

    private val background: IDrawable = guiHelper.createBlankDrawable(WIDTH, HEIGHT)
    private val icon: IDrawable? = LegacyJeiQueryIcons.ammoQueryIcon(guiHelper)

    override fun getUid(): String = UID

    override fun getTitle(): String = I18n.format("jei.tacz.ammo_query.title")

    override fun getModName(): String = MOD_NAME

    override fun getBackground(): IDrawable = background

    override fun getIcon(): IDrawable? = icon

    override fun setRecipe(
        layout: IRecipeLayout,
        wrapper: LegacyAmmoQueryWrapper,
        ingredients: IIngredients,
    ) {
        val slots = layout.itemStacks
        val frame = guiHelper.slotDrawable
        // 弹药作为输出（上游 (73,1)）
        slots.init(OUTPUT_SLOT, false, 73, 1)
        slots.setBackground(OUTPUT_SLOT, frame)
        slots.set(OUTPUT_SLOT, wrapper.entry.ammoStack)
        // 枪 9 列（上游 (1+col*18, 35+row*18)）
        val guns = wrapper.entry.gunStacks
        for (i in guns.indices) {
            val slot = OUTPUT_SLOT + 1 + i
            slots.init(slot, true, 1 + (i % COLUMNS) * 18, 35 + (i / COLUMNS) * 18)
            slots.setBackground(slot, frame)
            slots.set(slot, guns[i])
        }
    }

    public companion object {
        public const val UID: String = "tacz.ammo_query"
        private const val MOD_NAME = "TaCZ-Legacy"
        private const val WIDTH = 162
        private const val HEIGHT = 156
        private const val OUTPUT_SLOT = 0
        private const val COLUMNS = 9
    }
}

/**
 * 四分类的图标（上游用 ModCreativeTabs 各 tab 的 iconItem；本侧用
 * [com.tacz.legacy.common.registry.LegacyCreativeTabs] 的对应 tab 图标，
 * 也就是首个枪/配件/弹药——与 JEI 15 的 createDrawableIngredient 等价）。
 */
internal object LegacyJeiQueryIcons {
    internal fun attachmentQueryIcon(guiHelper: IGuiHelper): IDrawable? =
        iconOf(guiHelper) { com.tacz.legacy.common.registry.LegacyCreativeTabs.ATTACHMENT_SCOPE }

    internal fun gunAttachmentQueryIcon(guiHelper: IGuiHelper): IDrawable? =
        iconOf(guiHelper) { com.tacz.legacy.common.registry.LegacyCreativeTabs.GUN_RIFLE }

    internal fun gunAmmoQueryIcon(guiHelper: IGuiHelper): IDrawable? =
        iconOf(guiHelper) { com.tacz.legacy.common.registry.LegacyCreativeTabs.GUN_RIFLE }

    internal fun ammoQueryIcon(guiHelper: IGuiHelper): IDrawable? =
        iconOf(guiHelper) { com.tacz.legacy.common.registry.LegacyCreativeTabs.AMMO }

    private fun iconOf(guiHelper: IGuiHelper, tab: () -> net.minecraft.creativetab.CreativeTabs): IDrawable? =
        try {
            val iconStack = tab().icon
            guiHelper.createDrawableIngredient(iconStack)
        } catch (e: Exception) {
            null
        }
}

/** 上游 MAX_GUN_SHOW_COUNT 的引用入口（数据层实现分割；此处仅保常量一致性编译检查）。 */
@Suppress("unused")
private const val MAX_GUN_SHOW_COUNT_CHECK: Int = MAX_GUN_SHOW_COUNT

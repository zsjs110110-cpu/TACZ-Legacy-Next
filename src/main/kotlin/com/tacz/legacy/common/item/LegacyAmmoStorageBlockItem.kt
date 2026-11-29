package com.tacz.legacy.common.item

import com.tacz.legacy.common.block.LegacyBlocks
import com.tacz.legacy.common.inventory.LegacyAmmoStorageInventory
import net.minecraft.client.resources.I18n
import net.minecraft.client.util.ITooltipFlag
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.text.TextFormatting
import net.minecraft.world.World
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * S5.3 审计 §22 补齐：弹药库方块物品（上游 AmmoStorageBlockItem 的 1.12 等价）。
 *
 * 上游 getTooltipImage 自定义 TooltipComponent（图标+名称+数量，最多 5 条+余量行）；
 * 1.12 无 TooltipComponent 系统 → 文本行等价（A 类，UPSTREAM-DIFF §10）。
 * 名称颜色：金=yellow、钻石=aqua（上游 getName withStyle）。
 */
internal class LegacyAmmoStorageBlockItem(block: net.minecraft.block.Block) : LegacyBlockItem(block) {

    override fun getItemStackDisplayName(stack: ItemStack): String {
        val name = super.getItemStackDisplayName(stack)
        return when (block) {
            LegacyBlocks.AMMO_STORAGE_GOLD -> "${TextFormatting.YELLOW}$name${TextFormatting.RESET}"
            LegacyBlocks.AMMO_STORAGE_DIAMOND -> "${TextFormatting.AQUA}$name${TextFormatting.RESET}"
            else -> name
        }
    }

    @SideOnly(Side.CLIENT)
    override fun addInformation(stack: ItemStack, worldIn: World?, tooltip: MutableList<String>, flagIn: ITooltipFlag) {
        super.addInformation(stack, worldIn, tooltip, flagIn)
        tooltip.add("${TextFormatting.GRAY}${I18n.format("tooltip.tacz.ammo_storage.description")}")
        tooltip.add("${TextFormatting.GRAY}${I18n.format("tooltip.tacz.ammo_storage.description.extra")}")
        val merged = mergedEntries(stack)
        if (merged.isEmpty()) {
            return
        }
        val displayed = minOf(MAX_TOOLTIP_ITEMS, merged.size)
        for (i in 0 until displayed) {
            val entry = merged[i]
            tooltip.add(
                "${TextFormatting.GRAY}${entry.sample.displayName} " +
                    I18n.format("tooltip.tacz.ammo_box.count", entry.count),
            )
        }
        if (merged.size > displayed) {
            tooltip.add("${TextFormatting.ITALIC}${I18n.format("container.shulkerBox.more", merged.size - displayed)}")
        }
    }

    private class Entry(val sample: ItemStack, var count: Long)

    private fun mergedEntries(stack: ItemStack): List<Entry> {
        val blockTag = stack.tagCompound?.getCompoundTag("BlockEntityTag") ?: return emptyList()
        if (!blockTag.hasKey("Entries", 9)) {
            return emptyList()
        }
        val list = blockTag.getTagList("Entries", 10)
        val merged = ArrayList<Entry>()
        for (i in 0 until list.tagCount()) {
            val entryTag = list.getCompoundTagAt(i)
            if (!entryTag.hasKey("Stack", 10)) {
                continue
            }
            val sample = ItemStack(entryTag.getCompoundTag("Stack"))
            val count = entryTag.getLong("Count")
            if (sample.isEmpty || count <= 0) {
                continue
            }
            val existing = merged.firstOrNull {
                LegacyAmmoStorageInventory.isSameItemSameTags(it.sample, sample)
            }
            if (existing != null) {
                existing.count = saturatedAdd(existing.count, count)
            } else {
                merged.add(Entry(LegacyAmmoStorageInventory.copyWithCount(sample, 1), count))
            }
        }
        return merged
    }

    private companion object {
        private const val MAX_TOOLTIP_ITEMS: Int = 5

        private fun saturatedAdd(left: Long, right: Long): Long =
            if (left > Long.MAX_VALUE - right) Long.MAX_VALUE else left + right
    }
}
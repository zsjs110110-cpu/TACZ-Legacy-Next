package com.tacz.legacy.common.item

import net.minecraft.entity.player.EntityPlayer
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.inventory.Container
import net.minecraft.inventory.InventoryCrafting
import net.minecraft.item.EnumDyeColor
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * S5.3 审计 §22 补齐：弹药库升级配方（BlockEntityTag 保留）与挂板染色配方（混色算法）。
 */
class LegacyS5RecipeTest {

    companion object {
        @BeforeClass
        @JvmStatic
        fun setUp() {
            Bootstrap.register()
        }

        private fun grid(width: Int, height: Int): InventoryCrafting {
            val dummy = object : Container() {
                override fun canInteractWith(player: EntityPlayer): Boolean = true
            }
            return InventoryCrafting(dummy, width, height)
        }

        private fun storageStack(item: net.minecraft.item.Item, withEntries: Boolean): ItemStack {
            val stack = ItemStack(item)
            if (withEntries) {
                val entry = NBTTagCompound()
                entry.setByte("Slot", 0)
                val sample = NBTTagCompound()
                sample.setString("id", "minecraft:diamond")
                sample.setByte("Count", 1)
                entry.setTag("Stack", sample)
                entry.setLong("Count", 1234L)
                val list = NBTTagList()
                list.appendTag(entry)
                val blockTag = NBTTagCompound()
                blockTag.setTag("Entries", list)
                val tag = NBTTagCompound()
                tag.setTag("BlockEntityTag", blockTag)
                stack.tagCompound = tag
            }
            return stack
        }
    }

    // ==================== 升级配方 ====================

    @Test
    fun `升级配方 3x3 中心加八材料`() {
        val recipe = LegacyAmmoStorageUpgradeRecipe(LegacyItems.AMMO_STORAGE, Items.GOLD_INGOT, LegacyItems.AMMO_STORAGE_GOLD)
        val inv = grid(3, 3)
        for (slot in 0 until 9) {
            inv.setInventorySlotContents(slot, if (slot == 4) storageStack(LegacyItems.AMMO_STORAGE, false) else ItemStack(Items.GOLD_INGOT))
        }
        assertTrue(recipe.matches(inv, null))
        assertEquals(LegacyItems.AMMO_STORAGE_GOLD, recipe.getCraftingResult(inv).item)
        // 2x2 放不下。
        assertFalse(recipe.canFit(2, 2))
        assertTrue(recipe.canFit(3, 3))
    }

    @Test
    fun `升级配方缺材料或错中心不匹配`() {
        val recipe = LegacyAmmoStorageUpgradeRecipe(LegacyItems.AMMO_STORAGE, Items.GOLD_INGOT, LegacyItems.AMMO_STORAGE_GOLD)
        val inv = grid(3, 3)
        for (slot in 0 until 9) {
            inv.setInventorySlotContents(slot, if (slot == 4) storageStack(LegacyItems.AMMO_STORAGE, false) else ItemStack(Items.GOLD_INGOT))
        }
        inv.setInventorySlotContents(0, ItemStack.EMPTY)
        assertFalse(recipe.matches(inv, null))
        inv.setInventorySlotContents(0, ItemStack(Items.GOLD_INGOT))
        inv.setInventorySlotContents(4, storageStack(LegacyItems.AMMO_STORAGE_GOLD, false))
        assertFalse(recipe.matches(inv, null))
    }

    @Test
    fun `升级保留 BlockEntityTag 库存`() {
        val recipe = LegacyAmmoStorageUpgradeRecipe(LegacyItems.AMMO_STORAGE_GOLD, Items.DIAMOND, LegacyItems.AMMO_STORAGE_DIAMOND)
        val inv = grid(3, 3)
        for (slot in 0 until 9) {
            inv.setInventorySlotContents(slot, if (slot == 4) storageStack(LegacyItems.AMMO_STORAGE_GOLD, true) else ItemStack(Items.DIAMOND))
        }
        assertTrue(recipe.matches(inv, null))
        val result = recipe.getCraftingResult(inv)
        assertEquals(LegacyItems.AMMO_STORAGE_DIAMOND, result.item)
        val entries = result.tagCompound!!.getCompoundTag("BlockEntityTag").getTagList("Entries", 10)
        assertEquals(1, entries.tagCount())
        assertEquals(1234L, entries.getCompoundTagAt(0).getLong("Count"))
        // 无库存输入 → 结果不带 BlockEntityTag。
        inv.setInventorySlotContents(4, storageStack(LegacyItems.AMMO_STORAGE_GOLD, false))
        val plain = recipe.getCraftingResult(inv)
        assertTrue(plain.tagCompound == null || !plain.tagCompound!!.hasKey("BlockEntityTag"))
    }

    // ==================== 染色配方 ====================

    @Test
    fun `染色配方一板多染料无形匹配`() {
        val recipe = LegacyGunPegboardDyeRecipe()
        val inv = grid(3, 3)
        inv.setInventorySlotContents(0, ItemStack(LegacyItems.GUN_PEGBOARD))
        inv.setInventorySlotContents(4, ItemStack(Items.DYE, 1, EnumDyeColor.RED.dyeDamage))
        assertTrue(recipe.matches(inv, null))
        // 发光板同样可染。
        inv.setInventorySlotContents(0, ItemStack(LegacyItems.GLOW_GUN_PEGBOARD))
        assertTrue(recipe.matches(inv, null))
        // 两块板不匹配。
        inv.setInventorySlotContents(1, ItemStack(LegacyItems.GUN_PEGBOARD))
        assertFalse(recipe.matches(inv, null))
        // 板+非染料不匹配。
        inv.setInventorySlotContents(1, ItemStack(Items.DIAMOND))
        assertFalse(recipe.matches(inv, null))
        // 只有染料不匹配。
        inv.setInventorySlotContents(0, ItemStack.EMPTY)
        inv.setInventorySlotContents(1, ItemStack.EMPTY)
        assertFalse(recipe.matches(inv, null))
        assertTrue(recipe.canFit(1, 2))
        assertFalse(recipe.canFit(1, 1))
    }

    @Test
    fun `染色单染料保留原色亮度且输出一个`() {
        val recipe = LegacyGunPegboardDyeRecipe()
        val inv = grid(2, 2)
        val board = ItemStack(LegacyItems.GUN_PEGBOARD)
        board.count = 5
        inv.setInventorySlotContents(0, board)
        inv.setInventorySlotContents(1, ItemStack(Items.DYE, 1, EnumDyeColor.RED.dyeDamage))
        val result = recipe.getCraftingResult(inv)
        assertEquals(LegacyItems.GUN_PEGBOARD, result.item)
        assertEquals(1, result.count)
        val color = LegacyGunPegboardItem.getColor(result)
        assertTrue(color >= 0)
        // 1.12 RecipesArmorDyes：单染料=原色（均值×平均最大/实际最大=原通道）。
        assertEquals(EnumDyeColor.RED.colorValue, color)
    }

    @Test
    fun `染色已有色与染料按原版亮度均值混合`() {
        val recipe = LegacyGunPegboardDyeRecipe()
        val inv = grid(2, 2)
        val board = ItemStack(LegacyItems.GUN_PEGBOARD)
        LegacyGunPegboardItem.setColor(board, 0xFFFFFF)
        inv.setInventorySlotContents(0, board)
        inv.setInventorySlotContents(1, ItemStack(Items.DYE, 1, EnumDyeColor.BLACK.dyeDamage))
        val result = recipe.getCraftingResult(inv)
        val black = EnumDyeColor.BLACK.colorValue
        // 独立算术期望（1.12 RecipesArmorDyes L87-130）：通道均值 × 平均最大通道 / 实际最大通道。
        val rAvg = (255 + (black shr 16 and 255)) / 2
        val gAvg = (255 + (black shr 8 and 255)) / 2
        val bAvg = (255 + (black and 255)) / 2
        val avgMax = (255 + maxOf(black shr 16 and 255, black shr 8 and 255, black and 255)) / 2
        val actualMax = maxOf(rAvg, gAvg, bAvg)
        val r = (rAvg * avgMax.toFloat() / actualMax).toInt()
        val g = (gAvg * avgMax.toFloat() / actualMax).toInt()
        val b = (bAvg * avgMax.toFloat() / actualMax).toInt()
        assertEquals((r shl 16) or (g shl 8) or b, LegacyGunPegboardItem.getColor(result))
    }
}
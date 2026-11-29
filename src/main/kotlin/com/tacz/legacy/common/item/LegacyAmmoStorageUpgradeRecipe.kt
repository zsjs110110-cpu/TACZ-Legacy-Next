package com.tacz.legacy.common.item

import net.minecraft.init.Items
import net.minecraft.inventory.InventoryCrafting
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.IRecipe
import net.minecraft.item.crafting.Ingredient
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.NonNullList
import net.minecraft.world.World

/**
 * S5.3 审计 §22 补齐：弹药库升级配方（上游 AmmoStorageUpgradeRecipe 的 1.12 等价）。
 *
 * 3x3：中心=低阶弹药库，其余 8 格=材料（铁→金用金锭，金→钻石用钻石）。
 * 结果携带中心输入的 BlockEntityTag（库存随升级保留，上游 assemble 同语义）。
 */
internal class LegacyAmmoStorageUpgradeRecipe(
    private val from: Item,
    private val material: Item,
    private val to: Item,
) : LegacyCustomRecipe() {

    override fun matches(inv: InventoryCrafting, world: World?): Boolean {
        if (inv.width != 3 || inv.height != 3) {
            return false
        }
        for (slot in 0 until inv.sizeInventory) {
            val stack = inv.getStackInSlot(slot)
            if (slot == 4) {
                if (stack.item != from) {
                    return false
                }
            } else if (stack.item != material) {
                return false
            }
        }
        return true
    }

    override fun getCraftingResult(inv: InventoryCrafting): ItemStack {
        val result = ItemStack(to)
        val blockTag = inv.getStackInSlot(4).tagCompound?.getCompoundTag("BlockEntityTag")
        if (blockTag != null && !blockTag.isEmpty) {
            val tag = result.tagCompound ?: NBTTagCompound().also { result.tagCompound = it }
            tag.setTag("BlockEntityTag", blockTag.copy())
        }
        return result
    }

    override fun canFit(width: Int, height: Int): Boolean = width >= 3 && height >= 3

    override fun getRecipeOutput(): ItemStack = ItemStack(to)

    override fun getIngredients(): NonNullList<Ingredient> =
        NonNullList.withSize(9, Ingredient.fromItems(material)).apply {
            this[4] = Ingredient.fromItems(from)
        }

    companion object {
        internal fun registerAll() {
            val registry = net.minecraftforge.fml.common.registry.ForgeRegistries.RECIPES
            registry.register(
                LegacyAmmoStorageUpgradeRecipe(LegacyItems.AMMO_STORAGE, Items.GOLD_INGOT, LegacyItems.AMMO_STORAGE_GOLD)
                    .setRegistryName(net.minecraft.util.ResourceLocation("tacz", "ammo_storage_upgrade_gold")),
            )
            registry.register(
                LegacyAmmoStorageUpgradeRecipe(LegacyItems.AMMO_STORAGE_GOLD, Items.DIAMOND, LegacyItems.AMMO_STORAGE_DIAMOND)
                    .setRegistryName(net.minecraft.util.ResourceLocation("tacz", "ammo_storage_upgrade_diamond")),
            )
        }
    }
}
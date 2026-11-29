package com.tacz.legacy.common.item

import net.minecraft.init.Items
import net.minecraft.inventory.InventoryCrafting
import net.minecraft.item.ItemDye
import net.minecraft.item.ItemStack
import net.minecraft.item.crafting.IRecipe
import net.minecraft.item.crafting.Ingredient
import net.minecraft.util.NonNullList
import net.minecraft.world.World

/**
 * S5.3 审计 §22 补齐：挂板染色配方（上游 GunPegboardDyeRecipe 的 1.12 等价）。
 *
 * 无形：1 块挂板（普通/发光均可）+ 任意数量染料。混色算法=1.12 原版皮革染色
 * （RecipesArmorDyes L84-130：各通道取均值，再乘"平均最大通道亮度/实际最大通道"——
 * 保留输入平均亮度而不是把最亮通道硬拉到 255）；输出 count 固定 1。
 * 上游 DyeableLeatherItem.dyeArmor 的 1.12 等价（A 类：颜色键 PegboardColor 而非 display.color）。
 */
internal class LegacyGunPegboardDyeRecipe : LegacyCustomRecipe() {

    override fun matches(inv: InventoryCrafting, world: World?): Boolean {
        var pegboard = false
        var dye = false
        for (slot in 0 until inv.sizeInventory) {
            val stack = inv.getStackInSlot(slot)
            if (stack.isEmpty) {
                continue
            }
            when {
                stack.item is LegacyGunPegboardItem -> {
                    if (pegboard) {
                        return false
                    }
                    pegboard = true
                }
                stack.item is ItemDye -> dye = true
                else -> return false
            }
        }
        return pegboard && dye
    }

    override fun getCraftingResult(inv: InventoryCrafting): ItemStack {
        var pegboard = ItemStack.EMPTY
        val dyeColors = ArrayList<Int>()
        for (slot in 0 until inv.sizeInventory) {
            val stack = inv.getStackInSlot(slot)
            if (stack.isEmpty) {
                continue
            }
            when {
                stack.item is LegacyGunPegboardItem && pegboard.isEmpty -> pegboard = stack
                stack.item is ItemDye -> dyeColors.add(net.minecraft.item.EnumDyeColor.byDyeDamage(stack.itemDamage).colorValue)
                else -> return ItemStack.EMPTY
            }
        }
        if (pegboard.isEmpty || dyeColors.isEmpty()) {
            return ItemStack.EMPTY
        }
        val result = pegboard.copy()
        result.count = 1
        var r = 0
        var g = 0
        var b = 0
        var maxSum = 0
        var count = 0
        val existing = LegacyGunPegboardItem.getColor(pegboard)
        if (existing >= 0) {
            val er = existing shr 16 and 255
            val eg = existing shr 8 and 255
            val eb = existing and 255
            r += er
            g += eg
            b += eb
            maxSum += maxOf(er, eg, eb)
            count++
        }
        for (color in dyeColors) {
            val dr = color shr 16 and 255
            val dg = color shr 8 and 255
            val db = color and 255
            r += dr
            g += dg
            b += db
            maxSum += maxOf(dr, dg, db)
            count++
        }
        // 1.12 RecipesArmorDyes L123-130：通道均值 × (平均最大通道 / 实际最大通道)。
        val avgR = r / count
        val avgG = g / count
        val avgB = b / count
        val avgMax = maxSum / count
        val actualMax = maxOf(avgR, avgG, avgB)
        val mixedR = if (actualMax > 0) (avgR * avgMax.toFloat() / actualMax).toInt() else 0
        val mixedG = if (actualMax > 0) (avgG * avgMax.toFloat() / actualMax).toInt() else 0
        val mixedB = if (actualMax > 0) (avgB * avgMax.toFloat() / actualMax).toInt() else 0
        LegacyGunPegboardItem.setColor(result, (mixedR shl 16) or (mixedG shl 8) or mixedB)
        return result
    }

    override fun canFit(width: Int, height: Int): Boolean = width * height >= 2

    override fun getRecipeOutput(): ItemStack = ItemStack(LegacyItems.GUN_PEGBOARD)

    override fun getIngredients(): NonNullList<Ingredient> = NonNullList.from(
        Ingredient.EMPTY,
        Ingredient.fromItems(LegacyItems.GUN_PEGBOARD),
        Ingredient.fromItems(Items.DYE),
    )

    companion object {
        internal fun registerAll() {
            net.minecraftforge.fml.common.registry.ForgeRegistries.RECIPES.register(
                LegacyGunPegboardDyeRecipe()
                    .setRegistryName(net.minecraft.util.ResourceLocation("tacz", "gun_pegboard_dye")),
            )
        }
    }
}
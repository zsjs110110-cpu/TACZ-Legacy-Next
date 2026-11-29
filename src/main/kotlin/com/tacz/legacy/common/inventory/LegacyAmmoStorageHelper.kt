package com.tacz.legacy.common.inventory

import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import javax.annotation.Nullable

/** S5.3：弹药库判定的纯函数集合（上游 AmmoStorageHelper 的 1.12.2 等价）。 */
internal object LegacyAmmoStorageHelper {

    fun isValidAmmo(stack: ItemStack): Boolean {
        if (stack.isEmpty || stack.item !is IAmmo) {
            return false
        }
        val ammoId = (stack.item as IAmmo).getAmmoId(stack) ?: return false
        return TACZGunPackRuntimeRegistry.getSnapshot().ammos.containsKey(ammoId)
    }

    @Nullable
    fun getAmmoId(stack: ItemStack): ResourceLocation? {
        val item = stack.item
        return if (item is IAmmo) item.getAmmoId(stack) else null
    }

    fun getSort(stack: ItemStack): Int {
        val id = getAmmoId(stack) ?: return Int.MAX_VALUE
        return TACZGunPackRuntimeRegistry.getSnapshot().ammos[id]?.sort ?: Int.MAX_VALUE
    }

    fun getStackSize(stack: ItemStack): Int {
        val id = getAmmoId(stack) ?: return stack.maxStackSize
        return TACZGunPackRuntimeRegistry.getSnapshot().ammos[id]?.stackSize ?: stack.maxStackSize
    }

    fun createAmmoStack(ammoId: ResourceLocation, count: Int): ItemStack {
        val stack = ItemStack(LegacyItems.AMMO)
        LegacyItems.AMMO.setAmmoId(stack, ammoId)
        stack.count = count
        return stack
    }
}

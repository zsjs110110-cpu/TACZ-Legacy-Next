package com.tacz.legacy.common.item

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraftforge.items.CapabilityItemHandler
import net.minecraftforge.items.IItemHandler
import net.minecraftforge.items.IItemHandlerModifiable
import net.minecraftforge.items.ItemHandlerHelper
import kotlin.math.min

/**
 * 枪械主动卸弹结算。对齐上游 1.2.0 `util/GunAmmoUnloadHelper`：
 * - 按数量卸出弹匣（-1 = 清空）并可选择同时卸出闭膛枪的膛内一发；
 * - 创造/无限供弹、fuel 供弹不返还实体弹药；
 * - 有虚拟备弹时返还虚拟备弹；
 * - 否则优先填满背包里匹配弹种的普通弹药盒，再交给背包，剩余掉落。
 *
 * 与上游一致：结算失败（弹药定义缺失、背包直读、客户端）时不改枪内弹药，避免凭空吞弹。
 */
public object LegacyGunAmmoUnload {
    @JvmStatic
    public fun unloadAmmo(
        shooter: EntityLivingBase,
        stack: ItemStack,
        iGun: IGun,
        gunData: GunCombatData,
        unloadBarrel: Boolean,
        amount: Int,
    ): Int {
        if (amount < -1 || shooter.world.isRemote || iGun.useInventoryAmmo(stack)) {
            return 0
        }
        val currentAmmo = iGun.getCurrentAmmoCount(stack).coerceAtLeast(0)
        val magazineAmmo = if (amount == -1) currentAmmo else min(currentAmmo, amount)
        val chambered = unloadBarrel &&
            gunData.boltType != BoltType.OPEN_BOLT &&
            iGun.hasBulletInBarrel(stack)
        val unloaded = magazineAmmo + if (chambered) 1 else 0
        if (unloaded == 0) {
            return 0
        }

        val needCheckAmmo = IGunOperator.fromLivingEntity(shooter).needCheckAmmo()
        val returnAmmo = needCheckAmmo && !gunData.isReloadInfinite && !gunData.reloadType.equals("fuel", ignoreCase = true)
        val dummyAmmo = iGun.useDummyAmmo(stack)
        val ammoId = gunData.ammoId
        val ammoStackSize = ammoId?.let { id ->
            TACZGunPackRuntimeRegistry.getSnapshot().ammos[id]?.stackSize ?: 1
        } ?: 1
        // 普通弹药缺少定义时不执行卸弹，避免清空后无法生成返还物品（对齐上游）。
        if (returnAmmo && !dummyAmmo && (ammoId == null || ammoStackSize <= 0)) {
            return 0
        }

        if (magazineAmmo > 0) {
            iGun.setCurrentAmmoCount(stack, currentAmmo - magazineAmmo)
        }
        if (chambered) {
            iGun.setBulletInBarrel(stack, false)
        }
        if (!returnAmmo) {
            return unloaded
        }
        if (dummyAmmo) {
            (stack.item as? ModernKineticGunItem)?.addDummyAmmoAmount(stack, unloaded)
            return unloaded
        }

        var remaining = returnToAmmoBoxes(shooter, ammoId!!, ammoStackSize, unloaded)
        giveAmmoToShooter(shooter, ammoId, ammoStackSize, remaining)
        return unloaded
    }

    /** 先填背包里匹配弹种的普通（非创造）弹药盒；返回未能放下的数量。 */
    private fun returnToAmmoBoxes(
        shooter: EntityLivingBase,
        ammoId: net.minecraft.util.ResourceLocation,
        ammoStackSize: Int,
        amount: Int,
    ): Int {
        var remaining = amount
        if (shooter is EntityPlayer) {
            val inventory = shooter.inventory
            for (slot in 0 until inventory.sizeInventory) {
                if (remaining <= 0) break
                val boxStack = inventory.getStackInSlot(slot)
                if (boxStack.isEmpty) continue
                val box = boxStack.item as? IAmmoBox ?: continue
                val accepted = acceptAmmo(box, boxStack, ammoId, ammoStackSize, remaining)
                if (accepted > 0) {
                    inventory.setInventorySlotContents(slot, boxStack)
                    remaining -= accepted
                }
            }
            return remaining
        }
        val handler = shooter.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null) as? IItemHandlerModifiable
            ?: return remaining
        for (slot in 0 until handler.slots) {
            if (remaining <= 0) break
            val boxStack = handler.getStackInSlot(slot)
            if (boxStack.isEmpty) continue
            val box = boxStack.item as? IAmmoBox ?: continue
            val accepted = acceptAmmo(box, boxStack, ammoId, ammoStackSize, remaining)
            if (accepted > 0) {
                handler.setStackInSlot(slot, boxStack)
                remaining -= accepted
            }
        }
        return remaining
    }

    private fun acceptAmmo(
        box: IAmmoBox,
        boxStack: ItemStack,
        ammoId: net.minecraft.util.ResourceLocation,
        ammoStackSize: Int,
        amount: Int,
    ): Int {
        if (box.isCreative(boxStack) || box.isAllTypeCreative(boxStack)) {
            return 0
        }
        if (box.getAmmoId(boxStack) != ammoId) {
            return 0
        }
        val current = box.getAmmoCount(boxStack)
        // 异常负数计数不能作为返还目标，剩余弹药继续交给背包或掉落。
        if (current < 0) {
            return 0
        }
        val capacity = ammoStackSize.toLong() *
            LegacyConfigManager.server.ammoBoxStackSize *
            (box.getAmmoLevel(boxStack) + 1L)
        val space = (min(capacity, Int.MAX_VALUE.toLong()) - current).coerceAtLeast(0L)
        val accepted = min(space, amount.toLong()).toInt()
        if (accepted > 0) {
            box.setAmmoCount(boxStack, current + accepted)
        }
        return accepted
    }

    /** 按弹药堆叠上限分批交给玩家背包；非玩家塞入能力或掉落。返回未能放下的数量。 */
    private fun giveAmmoToShooter(
        shooter: EntityLivingBase,
        ammoId: net.minecraft.util.ResourceLocation,
        ammoStackSize: Int,
        amount: Int,
    ): Int {
        var remaining = amount
        val handler: IItemHandler? = shooter.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null)
        while (remaining > 0) {
            val count = min(remaining, ammoStackSize)
            val ammoStack = ItemStack(LegacyItems.AMMO, count)
            (LegacyItems.AMMO as IAmmo).setAmmoId(ammoStack, ammoId)
            if (shooter is EntityPlayer) {
                ItemHandlerHelper.giveItemToPlayer(shooter, ammoStack)
                remaining -= count
            } else {
                val overflow = if (handler == null) ammoStack else ItemHandlerHelper.insertItemStacked(handler, ammoStack, false)
                if (!overflow.isEmpty) {
                    shooter.entityDropItem(overflow, 0f)
                }
                remaining -= count
            }
        }
        return remaining
    }
}

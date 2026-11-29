package com.tacz.legacy.common.block.entity

import com.tacz.legacy.common.block.LegacyAmmoStorageBlock
import com.tacz.legacy.common.inventory.LegacyAmmoStorageHelper
import com.tacz.legacy.common.inventory.LegacyAmmoStorageInventory
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.EnumFacing
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World
import net.minecraftforge.common.capabilities.Capability
import net.minecraftforge.items.CapabilityItemHandler
import net.minecraftforge.items.IItemHandler

/**
 * S5.3：弹药库方块实体（上游 AmmoStorageBlockEntity 的 1.12.2 等价）。
 *
 * 内容只随打开的菜单同步给在线查看者，从不走方块实体/chunk 同步通道；
 * 外部自动化（漏斗等）通过 Forge IItemHandler capability 以只读+定槽语义访问。
 */
public class AmmoStorageTileEntity : TileEntity() {

    public val inventory: LegacyAmmoStorageInventory = LegacyAmmoStorageInventory(
        types = MAX_AMMO_TYPES,
        capacityStacks = { getCapacityStacks() },
        validator = LegacyAmmoStorageHelper::isValidAmmo,
        stackSizeOf = LegacyAmmoStorageHelper::getStackSize,
        onChanged = { onInventoryChanged() },
    )

    private val itemHandler: IItemHandler = inventory

    /** Forge mod TE 默认 shouldRefresh=oldState != newState（任何 property 变化都重建 TE）——
     * 弹药库 FACING 旋转（同块 setblock replace）会清空库存。同块保留 TE。 */
    override fun shouldRefresh(world: World, pos: BlockPos, oldState: IBlockState, newState: IBlockState): Boolean =
        oldState.block != newState.block

    public fun insertAmmo(stack: ItemStack, simulate: Boolean): Int = inventory.insert(stack, simulate)

    public fun extractAmmo(sample: ItemStack, count: Int, simulate: Boolean): ItemStack =
        inventory.extract(sample, count, simulate)

    /** 按 id 提取：同 id 不同 NBT 的条目永不合并返回。 */
    public fun extractAmmo(ammoId: ResourceLocation, count: Int, simulate: Boolean): ItemStack {
        for (content in inventory.getContents()) {
            if (ammoId == LegacyAmmoStorageHelper.getAmmoId(content.sample)) {
                return inventory.extract(content.sample, count, simulate)
            }
        }
        return ItemStack.EMPTY
    }

    public fun moveAmmoToInventory(
        target: net.minecraft.inventory.IInventory,
        targetSlots: Int,
        sample: ItemStack,
        count: Int,
    ): Int = inventory.moveToInventory(target, targetSlots, sample, count)

    public fun getInventoryRevision(): Long = inventory.getRevision()

    public fun getUsedStacks(): Long = inventory.getUsedStacks()

    public fun getRemainingCapacity(sample: ItemStack): Long = inventory.getRemainingCapacity(sample)

    public fun getComparatorSignal(): Int = inventory.getComparatorSignal()

    public fun stillValid(player: EntityPlayer): Boolean {
        if (world == null || world.getTileEntity(pos) !== this) {
            return false
        }
        val d = player.getDistanceSq(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5)
        return d <= 64.0
    }

    public fun getCapacityStacks(): Int {
        val block = blockType
        return if (block is LegacyAmmoStorageBlock) {
            block.getCapacityStacks()
        } else {
            LegacyAmmoStorageBlock.IRON_CAPACITY_STACKS
        }
    }

    override fun readFromNBT(tag: NBTTagCompound) {
        super.readFromNBT(tag)
        if (tag.hasKey("Entries", 9)) {
            inventory.load(tag.getTagList("Entries", 10))
        }
    }

    override fun writeToNBT(tag: NBTTagCompound): NBTTagCompound {
        val result = super.writeToNBT(tag)
        result.setTag("Entries", inventory.save())
        return result
    }

    override fun hasCapability(capability: Capability<*>, facing: EnumFacing?): Boolean =
        !isInvalid && (capability === CapabilityItemHandler.ITEM_HANDLER_CAPABILITY || super.hasCapability(capability, facing))

    override fun <T> getCapability(capability: Capability<T>, facing: EnumFacing?): T? =
        if (!isInvalid && capability === CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) {
            @Suppress("UNCHECKED_CAST")
            itemHandler as T
        } else {
            super.getCapability(capability, facing)
        }

    private fun onInventoryChanged() {
        markDirty()
        if (world != null && !world.isRemote) {
            world.updateComparatorOutputLevel(pos, blockType)
        }
        // 内容只发给打开菜单的查看者，绝不经方块实体/chunk 同步。
    }

    public companion object {
        public const val MAX_AMMO_TYPES: Int = 27
    }
}

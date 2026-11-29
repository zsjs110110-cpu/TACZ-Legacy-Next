package com.tacz.legacy.common.block.entity

import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import com.tacz.legacy.common.block.LegacyGunDisplayCaseSlotHelper
import net.minecraft.block.state.IBlockState
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import net.minecraft.network.play.server.SPacketUpdateTileEntity
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World

/**
 * 展示柜（上游 com.tacz.guns.block.entity.GunDisplayCaseBlockEntity 的 1.12 等价）。
 * 4x4=16 槽；柜面物品渲染走 [com.tacz.legacy.client.renderer.block.GunDisplayCaseTileEntityRenderer]。
 * 上游 DisplayGunSlot 增量渲染身份（changed/transformed revision）在 1.12 简化为整板计数。
 */
public class GunDisplayCaseTileEntity : TileEntity() {
    public companion object {
        public const val GRID_SIZE: Int = 4
        public const val SLOT_COUNT: Int = GRID_SIZE * GRID_SIZE
        private const val ITEMS_TAG = "Items"
        private const val SLOT_TAG = "Slot"
        private const val ITEM_TAG = "Item"
        private const val ROTATIONS_TAG = "Rotations"
    }

    private val items: Array<ItemStack> = Array(SLOT_COUNT) { ItemStack.EMPTY }
    private val rotations: ByteArray = ByteArray(SLOT_COUNT)

    /** 四连接（LEFT/RIGHT/UP/DOWN，上游 blockstate 四 bool 的 1.12 TE 化——meta 4 bit 装不下）。 */
    private val connections: BooleanArray = BooleanArray(4)

    public fun isConnected(index: Int): Boolean = index in 0..3 && connections[index]

    /** Forge mod TE 默认 shouldRefresh=oldState != newState（任何 property 变化都重建 TE）——
     * 展示柜 LOCKED 翻转（toggle BFS 的 setBlockState）会清空连接/物品。同块保留 TE。 */
    override fun shouldRefresh(world: World, pos: BlockPos, oldState: IBlockState, newState: IBlockState): Boolean =
        oldState.block != newState.block

    /** 写连接（有变化时 markDirty+同步）。 */
    public fun setConnection(index: Int, connected: Boolean) {
        if (index !in 0..3 || connections[index] == connected) {
            return
        }
        connections[index] = connected
        markDirty()
        val state = world?.getBlockState(pos)
        if (state != null) {
            world!!.notifyBlockUpdate(pos, state, state, 3)
        }
    }

    /** 整板渲染修订号（上游 DisplayGunSlot 逐槽 revision 的 1.12 简化）。 */
    public var renderRevision: Int = 0
        private set

    public fun getItem(slot: Int): ItemStack = if (isValidSlot(slot)) items[slot] else ItemStack.EMPTY

    public fun getRotation(slot: Int): Int = if (isValidSlot(slot)) rotations[slot].toInt() and 7 else 0

    public fun getGridSize(): Int = GRID_SIZE

    /** 展示柜始终恒满亮度渲染（上游 isDisplayGlowing=true）。 */
    public fun isDisplayGlowing(): Boolean = true

    public fun getSlotFacing(slot: Int): EnumFacing = facingOf()

    public fun setItem(slot: Int, stack: ItemStack): Boolean {
        if (!isValidSlot(slot) || !items[slot].isEmpty) {
            return false
        }
        val stored = stack.copy()
        stored.count = 1
        items[slot] = stored
        rotations[slot] = 0
        renderRevision++
        update()
        return true
    }

    public fun rotateItem(slot: Int): Boolean {
        if (!isValidSlot(slot) || items[slot].isEmpty) {
            return false
        }
        rotations[slot] = ((rotations[slot] + 1) and 7).toByte()
        renderRevision++
        update()
        return true
    }

    public fun removeItem(slot: Int): Boolean {
        if (!isValidSlot(slot) || items[slot].isEmpty) {
            return false
        }
        items[slot] = ItemStack.EMPTY
        rotations[slot] = 0
        renderRevision++
        update()
        return true
    }

    public fun dropItem(slot: Int): Boolean {
        if (!isValidSlot(slot) || items[slot].isEmpty || world == null) {
            return false
        }
        val facing = facingOf()
        val dropPos = pos.offset(facing)
        net.minecraft.inventory.InventoryHelper.spawnItemStack(
            world, dropPos.getX().toDouble(), dropPos.getY().toDouble(), dropPos.getZ().toDouble(), items[slot],
        )
        items[slot] = ItemStack.EMPTY
        rotations[slot] = 0
        renderRevision++
        update()
        return true
    }

    public fun dropAllItems() {
        if (world == null) {
            return
        }
        val facing = facingOf()
        for (i in 0 until SLOT_COUNT) {
            if (!items[i].isEmpty) {
                val dropPos = pos.offset(facing)
                net.minecraft.inventory.InventoryHelper.spawnItemStack(
                    world, dropPos.getX().toDouble(), dropPos.getY().toDouble(), dropPos.getZ().toDouble(), items[i],
                )
                items[i] = ItemStack.EMPTY
                rotations[i] = 0
            }
        }
        renderRevision++
        update()
    }

    private fun facingOf(): EnumFacing {
        val state: IBlockState? = world?.getBlockState(pos)
        return if (state != null && state.block is LegacyGunDisplayCaseBlock) {
            state.getValue(LegacyGunDisplayCaseBlock.FACING)
        } else {
            EnumFacing.NORTH
        }
    }

    private fun update() {
        markDirty()
        val state = world?.getBlockState(pos)
        if (state != null) {
            world!!.notifyBlockUpdate(pos, state, state, 3)
        }
    }

    override fun readFromNBT(tag: NBTTagCompound) {
        super.readFromNBT(tag)
        for (i in items.indices) {
            items[i] = ItemStack.EMPTY
            rotations[i] = 0
        }
        if (tag.hasKey(ITEMS_TAG, 9)) {
            val list = tag.getTagList(ITEMS_TAG, 10)
            for (i in 0 until list.tagCount()) {
                val entry = list.getCompoundTagAt(i)
                val slot = entry.getByte(SLOT_TAG).toInt() and 255
                if (isValidSlot(slot) && entry.hasKey(ITEM_TAG, 10)) {
                    items[slot] = ItemStack(entry.getCompoundTag(ITEM_TAG))
                }
            }
        }
        if (tag.hasKey(ROTATIONS_TAG, 7)) {
            val saved = tag.getByteArray(ROTATIONS_TAG)
            System.arraycopy(saved, 0, rotations, 0, kotlin.math.min(saved.size, rotations.size))
        }
        connections[0] = tag.getBoolean("ConnectedLeft")
        connections[1] = tag.getBoolean("ConnectedRight")
        connections[2] = tag.getBoolean("ConnectedUp")
        connections[3] = tag.getBoolean("ConnectedDown")
        renderRevision++
    }

    override fun writeToNBT(tag: NBTTagCompound): NBTTagCompound {
        super.writeToNBT(tag)
        val list = NBTTagList()
        for (i in items.indices) {
            if (!items[i].isEmpty) {
                val entry = NBTTagCompound()
                entry.setByte(SLOT_TAG, i.toByte())
                val stackTag = NBTTagCompound()
                items[i].writeToNBT(stackTag)
                entry.setTag(ITEM_TAG, stackTag)
                list.appendTag(entry)
            }
        }
        tag.setTag(ITEMS_TAG, list)
        tag.setByteArray(ROTATIONS_TAG, rotations)
        tag.setBoolean("ConnectedLeft", connections[0])
        tag.setBoolean("ConnectedRight", connections[1])
        tag.setBoolean("ConnectedUp", connections[2])
        tag.setBoolean("ConnectedDown", connections[3])
        return tag
    }

    override fun getUpdateTag(): NBTTagCompound = writeToNBT(NBTTagCompound())

    override fun getUpdatePacket(): SPacketUpdateTileEntity =
        SPacketUpdateTileEntity(pos, 0, updateTag ?: NBTTagCompound())

    override fun onDataPacket(net: net.minecraft.network.NetworkManager, pkt: SPacketUpdateTileEntity) {
        readFromNBT(pkt.nbtCompound)
    }

    override fun getRenderBoundingBox(): AxisAlignedBB =
        AxisAlignedBB(
            (pos.x - 2).toDouble(), (pos.y - 2).toDouble(), (pos.z - 2).toDouble(),
            (pos.x + 3).toDouble(), (pos.y + 3).toDouble(), (pos.z + 3).toDouble(),
        )

    private fun isValidSlot(slot: Int): Boolean = slot in 0 until SLOT_COUNT
}

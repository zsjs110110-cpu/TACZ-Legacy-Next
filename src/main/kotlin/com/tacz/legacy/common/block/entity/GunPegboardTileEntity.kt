package com.tacz.legacy.common.block.entity

import com.tacz.legacy.common.block.LegacyGunPegboardBlock
import com.tacz.legacy.common.block.LegacyGunPegboardSlotHelper
import net.minecraft.block.state.IBlockState
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import net.minecraft.network.play.server.SPacketUpdateTileEntity
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World

/**
 * 挂板（上游 com.tacz.guns.block.entity.GunPegboardBlockEntity 的 1.12 等价）。
 *
 * 32 槽（主面 0-15+折面 16-31，折面仅转角板有效）+ 每槽 8 档旋转 + 板面染色。
 * 结构方块镜像复制时（load 检测 SHAPE 左右互换）镜像槽位列与旋转方向。
 */
public class GunPegboardTileEntity : TileEntity() {
    private val items: Array<ItemStack?> = arrayOfNulls(LegacyGunPegboardSlotHelper.SLOT_COUNT)
    private val rotations: ByteArray = ByteArray(LegacyGunPegboardSlotHelper.SLOT_COUNT)
    private var color: Int = -1
    private var inheritedColor: Boolean = false
    /** 渲染槽位代数（物品或旋转变化时递增；上游 DisplayGunSlot 的 revision 语义简化为整板计数）。 */
    private var renderRevision: Int = 0

    public fun getGridSize(): Int = LegacyGunPegboardSlotHelper.GRID_SIZE

    /** Forge mod TE 默认 shouldRefresh=oldState != newState（任何 property 变化都重建 TE）——
     * 挂板 SHAPE（转角推导）/DYED 派生态变化会清空物品/染色。同块保留 TE。 */
    override fun shouldRefresh(world: World, pos: BlockPos, oldState: IBlockState, newState: IBlockState): Boolean =
        oldState.block != newState.block

    public fun getItem(slot: Int): ItemStack? {
        if (slot < 0 || slot >= items.size) {
            return null
        }
        if (world != null && !LegacyGunPegboardSlotHelper.isSlotActive(world.getBlockState(pos), slot)) {
            return null
        }
        return items[slot]
    }

    /** 放置物品（上游：槽必须为空；拷贝 count=1；旋转清零）。返回是否成功。 */
    public fun setItem(slot: Int, stack: ItemStack): Boolean {
        if (slot < 0 || slot >= items.size) {
            return false
        }
        if (world != null && !LegacyGunPegboardSlotHelper.isSlotActive(world.getBlockState(pos), slot)) {
            return false
        }
        if (items[slot] != null) {
            return false
        }
        items[slot] = stack.copy().also { it.count = 1 }
        rotations[slot] = 0
        renderRevision++
        update()
        return true
    }

    /** 整体替换（上游 setItems：全部槽位合法才一次性放入）。 */
    public fun setItems(stacks: List<ItemStack?>) {
        if (stacks.size > items.size) {
            return
        }
        val state = world?.getBlockState(pos)
        for ((slot, stack) in stacks.withIndex()) {
            if (stack == null || stack.isEmpty) {
                continue
            }
            if (state != null && !LegacyGunPegboardSlotHelper.isSlotActive(state, slot)) {
                return
            }
            if (items[slot] != null) {
                return
            }
        }
        for ((slot, stack) in stacks.withIndex()) {
            if (stack != null && !stack.isEmpty) {
                items[slot] = stack.copy().also { it.count = 1 }
                rotations[slot] = 0
            }
        }
        renderRevision++
        update()
    }

    /** 旋转物品（上游 rotateItem：每点一下 +1 mod 8）。 */
    public fun rotateItem(slot: Int) {
        if (slot < 0 || slot >= items.size || items[slot] == null) {
            return
        }
        rotations[slot] = ((rotations[slot].toInt() + 1) and 7).toByte()
        renderRevision++
        update()
    }

    public fun getRotation(slot: Int): Int {
        if (slot < 0 || slot >= rotations.size) {
            return 0
        }
        return rotations[slot].toInt() and 7
    }

    /** 取下物品（返回拷贝并清槽）。 */
    public fun removeItem(slot: Int): ItemStack? {
        if (slot < 0 || slot >= items.size) {
            return null
        }
        val stack = items[slot] ?: return null
        items[slot] = null
        rotations[slot] = 0
        renderRevision++
        update()
        return stack
    }

    /** 弹出物品（往槽位板面朝向弹出，服务端）。 */
    public fun dropItem(slot: Int) {
        if (world == null || world!!.isRemote) {
            return
        }
        val stack = items[slot] ?: return
        items[slot] = null
        rotations[slot] = 0
        renderRevision++
        val state = world!!.getBlockState(pos)
        val facing = if (state.block is LegacyGunPegboardBlock) {
            LegacyGunPegboardSlotHelper.getSlotFacing(state, slot)
        } else {
            state.getValue(LegacyGunPegboardBlock.FACING)
        }
        val center = Vec3d(pos.x + 0.5 + facing.getXOffset() * 0.5, pos.y + 0.5, pos.z + 0.5 + facing.getZOffset() * 0.5)
        val entityStack = net.minecraft.entity.item.EntityItem(
            world!!,
            center.x, center.y, center.z,
            stack,
        )
        entityStack.motionX = facing.getXOffset() * 0.12
        entityStack.motionY = 0.15
        entityStack.motionZ = facing.getZOffset() * 0.12
        world!!.spawnEntity(entityStack)
        update()
    }

    /** 逐槽弹落全部物品（破坏时）。 */
    public fun dropAllItems() {
        if (world == null || world!!.isRemote) {
            return
        }
        for (slot in items.indices) {
            val stack = items[slot] ?: continue
            items[slot] = null
            rotations[slot] = 0
            val state = world!!.getBlockState(pos)
            val facing = if (state.block is LegacyGunPegboardBlock) {
                LegacyGunPegboardSlotHelper.getSlotFacing(state, slot)
            } else {
                EnumFacing.NORTH
            }
            val entityStack = net.minecraft.entity.item.EntityItem(
                world!!,
                pos.x + 0.5 + facing.getXOffset() * 0.5,
                pos.y + 0.5,
                pos.z + 0.5 + facing.getZOffset() * 0.5,
                stack,
            )
            entityStack.motionX = facing.getXOffset() * 0.12
            entityStack.motionY = 0.15
            entityStack.motionZ = facing.getZOffset() * 0.12
            world!!.spawnEntity(entityStack)
        }
        renderRevision++
        update()
    }

    /** 板面染色（上游 setColor：normalize 0xFFFFFF/-1；1.12 染色态不进 blockstate/meta，直接 NBT+同步）。 */
    public fun setColor(color: Int, inherited: Boolean) {
        var newColor = color
        if (newColor != -1) {
            newColor = newColor and 0xFFFFFF
        }
        this.color = newColor
        this.inheritedColor = inherited && newColor >= 0
        update()
    }

    public fun getColor(): Int = color

    public fun isInheritedColor(): Boolean = inheritedColor

    /** 掉落物恢复时（Block.getDrops）只保留非继承色。 */
    public fun getColorForDrop(): Int = if (inheritedColor) -1 else color

    /**
     * 方块状态变化（FACING/SHAPE）：遍历槽，失效槽位（槽不活跃，含直板↔转角切换的第二面）服务端弹落。
     */
    public fun onBlockStateChanged(oldState: IBlockState, newState: IBlockState) {
        if (world == null || world!!.isRemote) {
            return
        }
        for (slot in items.indices) {
            val stack = items[slot] ?: continue
            val oldActive = LegacyGunPegboardSlotHelper.isSlotActive(oldState, slot)
            val newActive = LegacyGunPegboardSlotHelper.isSlotActive(newState, slot)
            if (oldActive && !newActive) {
                dropItem(slot)
            }
        }
    }

    /** 渲染代数（TESR 观察变化；上游 DisplayGunSlot.revision 的简化）。 */
    public fun getRenderRevision(): Int = renderRevision

    private fun update() {
        markDirty()
        if (world != null && !world!!.isRemote) {
            val state = world!!.getBlockState(pos)
            world!!.notifyBlockUpdate(pos, state, state, 3)
        }
    }

    override fun readFromNBT(tag: NBTTagCompound) {
        super.readFromNBT(tag)
        val savedShapeName = tag.getString("SlotShape")
        java.util.Arrays.fill(items, null)
        java.util.Arrays.fill(rotations, 0.toByte())
        color = if (tag.hasKey("Color", 99)) tag.getInteger("Color") else -1
        if (color != -1) {
            color = color and 0xFFFFFF
        }
        inheritedColor = tag.getBoolean("InheritedColor")
        // 物品列表
        if (tag.hasKey("Items")) {
            val list = tag.getTagList("Items", 10)
            for (i in 0 until list.tagCount()) {
                val entry = list.getCompoundTagAt(i)
                val slot = entry.getByte("Slot").toInt()
                if (slot in items.indices) {
                    items[slot] = ItemStack(entry.getCompoundTag("Stack"))
                    rotations[slot] = if (entry.hasKey("Rotation", 99)) entry.getByte("Rotation").toInt().toByte() else 0.toByte()
                }
            }
        }
        // 结构镜像（上游：load 时 SHAPE 与 savedShape 左右互换 → 每面板槽位列镜像+旋转取反）。
        if (savedShapeName.isNotEmpty()) {
            val currentShapeName = worldOrShapeName()
            if (currentShapeName.isNotEmpty() && currentShapeName != savedShapeName) {
                val saved = com.tacz.legacy.common.block.LegacyPegboardShape.byName(savedShapeName)
                val current = com.tacz.legacy.common.block.LegacyPegboardShape.byName(currentShapeName)
                val swappedLeftRight = (saved == com.tacz.legacy.common.block.LegacyPegboardShape.CORNER_LEFT &&
                    current == com.tacz.legacy.common.block.LegacyPegboardShape.CORNER_RIGHT) ||
                    (saved == com.tacz.legacy.common.block.LegacyPegboardShape.CORNER_RIGHT &&
                        current == com.tacz.legacy.common.block.LegacyPegboardShape.CORNER_LEFT)
                if (swappedLeftRight) {
                    mirrorSlots()
                }
            }
        }
        renderRevision++
    }

    /** 结构方块复制时方块状态可能尚未下发（world 为空的场景）：暂存形状名，等 setBlockState 到达。 */
    private var pendingShapeName: String? = null

    private fun worldOrShapeName(): String {
        val state = world?.getBlockState(pos)
        if (state != null && state.block is LegacyGunPegboardBlock) {
            return state.getValue(LegacyGunPegboardBlock.SHAPE).getName()
        }
        return pendingShapeName ?: ""
    }

    /** 左右镜像每面板的槽位列（mirroredSlot = slot - slot%4 + (3 - slot%4)），旋转取反。 */
    private fun mirrorSlots() {
        for (slot in items.indices) {
            val mirrored = slot - slot % 4 + (3 - slot % 4)
            if (mirrored <= slot) {
                continue
            }
            val tmpItem = items[slot]
            items[slot] = items[mirrored]
            items[mirrored] = tmpItem
            val tmpRot = rotations[slot]
            rotations[slot] = ((rotations[mirrored].toInt() * -1) and 7).toByte()
            rotations[mirrored] = ((tmpRot.toInt() * -1) and 7).toByte()
        }
    }

    override fun writeToNBT(tag: NBTTagCompound): NBTTagCompound {
        super.writeToNBT(tag)
        val list = NBTTagList()
        for (slot in items.indices) {
            val stack = items[slot] ?: continue
            val entry = NBTTagCompound()
            entry.setByte("Slot", slot.toByte())
            val stackTag = NBTTagCompound()
            stack.writeToNBT(stackTag)
            entry.setTag("Stack", stackTag)
            entry.setByte("Rotation", rotations[slot])
            list.appendTag(entry)
        }
        tag.setTag("Items", list)
        tag.setInteger("Color", color)
        tag.setBoolean("InheritedColor", inheritedColor)
        // 方块状态形状（客户端可能尚未收到新状态，故在完整 NBT 记录；同步包不带）。
        val state = world?.getBlockState(pos)
        if (state != null && state.block is LegacyGunPegboardBlock) {
            tag.setString("SlotShape", state.getValue(LegacyGunPegboardBlock.SHAPE).getName())
        }
        return tag
    }

    /** 客户端同步（1.12：description packet = getUpdateTag，剔除 SlotShape——客户端可能还没收到新方块状态）。 */
    override fun getUpdateTag(): NBTTagCompound {
        val tag = NBTTagCompound()
        writeToNBT(tag)
        tag.removeTag("SlotShape")
        return tag
    }

    override fun getUpdatePacket(): SPacketUpdateTileEntity? =
        SPacketUpdateTileEntity(pos, 0, updateTag ?: getUpdateTag())

    /** 渲染包围盒（上游：折面+物品伸出，放宽 2 格）。 */
    override fun getRenderBoundingBox(): AxisAlignedBB =
        AxisAlignedBB(
            pos.x - 2.0, pos.y - 2.0, pos.z - 2.0,
            pos.x + 3.0, pos.y + 3.0, pos.z + 3.0,
        )

    /** 上游 getUpdatePacket 数据不含 SlotShape；1.12 onDataPacket 直接 readFromNBT（忽略 pending 逻辑）。 */
    override fun onDataPacket(net: net.minecraft.network.NetworkManager, pkt: SPacketUpdateTileEntity) {
        handleUpdateTag(pkt.nbtCompound)
    }

    override fun handleUpdateTag(tag: NBTTagCompound) {
        val previousColor = color
        readFromNBT(tag)
        val clientWorld = world
        if (color != previousColor && clientWorld?.isRemote == true) {
            // The block state is unchanged, so the tile update must invalidate the baked face.
            clientWorld.markBlockRangeForRenderUpdate(pos, pos)
        }
    }

    /** 方块状态到位（结构方块放置后）补充形状信息，供 load 镜像判定（上游 setBlockState 语义的 1.12 等价）。 */
    public fun setBlockStateArrived(state: IBlockState) {
        if (state.block is LegacyGunPegboardBlock) {
            pendingShapeName = state.getValue(LegacyGunPegboardBlock.SHAPE).getName()
        }
        // 状态变化后检查失效槽位（服务端）。
        onBlockStateChanged(state, state)
    }

    public fun stillValid(posOther: BlockPos): Boolean {
        val w = world ?: return false
        return !isInvalid && w.getTileEntity(pos) === this && pos.distanceSq(posOther) <= 64.0 * 64.0
    }
}

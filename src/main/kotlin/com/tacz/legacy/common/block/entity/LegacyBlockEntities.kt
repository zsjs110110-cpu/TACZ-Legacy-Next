package com.tacz.legacy.common.block.entity

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.registry.GameRegistry

internal object LegacyBlockEntities {
    private var registered: Boolean = false

    internal fun registerAll(): Unit {
        if (registered) {
            return
        }
        GameRegistry.registerTileEntity(GunSmithTableTileEntity::class.java, ResourceLocation(TACZLegacy.MOD_ID, "gun_smith_table"))
        GameRegistry.registerTileEntity(TargetTileEntity::class.java, ResourceLocation(TACZLegacy.MOD_ID, "target"))
        GameRegistry.registerTileEntity(StatueTileEntity::class.java, ResourceLocation(TACZLegacy.MOD_ID, "statue"))
        GameRegistry.registerTileEntity(AmmoStorageTileEntity::class.java, ResourceLocation(TACZLegacy.MOD_ID, "ammo_storage"))
        // S5.3 批次二：挂板（普通+发光共用 TE）。
        GameRegistry.registerTileEntity(GunPegboardTileEntity::class.java, ResourceLocation(TACZLegacy.MOD_ID, "gun_pegboard"))
        GameRegistry.registerTileEntity(GunDisplayCaseTileEntity::class.java, ResourceLocation(TACZLegacy.MOD_ID, "gun_display_case"))
        registered = true
    }
}

internal class GunSmithTableTileEntity : TileEntity() {
    internal var blockId: ResourceLocation = DefaultAssets.DEFAULT_BLOCK_ID

    /**
     * 多方块结构的版本。0（或字段缺失）表示旧存档的单方块工作台：
     * 不检查附属部位、不因结构残缺而拆除。新放置完成后由方块设为 1。
     */
    internal var structureVersion: Int = 0

    /**
     * 实际生效的工作台 ID。
     * 未在枪包中定义的 ID（例如没有任何枪包使用的 tacz:workbench_b，或已卸载枪包的工作台）
     * 会回退到可用的默认工作台，避免方块不可见、GUI 为空。
     */
    internal fun resolvedBlockId(): ResourceLocation = resolveWorkbenchBlockId(blockId)

    internal companion object {
        internal fun resolveWorkbenchBlockId(
            id: ResourceLocation,
            snapshot: TACZRuntimeSnapshot = TACZGunPackRuntimeRegistry.getSnapshot(),
        ): ResourceLocation {
            if (snapshot.blocks.containsKey(id)) {
                return id
            }
            return TACZGunPackPresentation.sortedBlocksForItem(snapshot, id).firstOrNull()?.id
                ?: DefaultAssets.DEFAULT_BLOCK_ID
        }
    }

    override fun readFromNBT(compound: NBTTagCompound): Unit {
        super.readFromNBT(compound)
        if (compound.hasKey("BlockId")) {
            blockId = ResourceLocation(compound.getString("BlockId"))
        }
        if (compound.hasKey("StructureVersion")) {
            structureVersion = compound.getInteger("StructureVersion")
        }
    }

    override fun writeToNBT(compound: NBTTagCompound): NBTTagCompound {
        val tag = super.writeToNBT(compound)
        tag.setString("BlockId", blockId.toString())
        tag.setInteger("StructureVersion", structureVersion)
        return tag
    }

    /** 模型最大占 2x2 格且可向任一水平方向延伸；默认的 1 格渲染范围会让模型在主方块出屏时被提前剔除 */
    override fun getRenderBoundingBox(): net.minecraft.util.math.AxisAlignedBB =
        net.minecraft.util.math.AxisAlignedBB(pos.add(-1, 0, -1), pos.add(2, 2, 2))

    override fun getUpdateTag(): NBTTagCompound = writeToNBT(NBTTagCompound())

    override fun getUpdatePacket(): net.minecraft.network.play.server.SPacketUpdateTileEntity =
        net.minecraft.network.play.server.SPacketUpdateTileEntity(pos, 0, updateTag)

    override fun onDataPacket(net: net.minecraft.network.NetworkManager, pkt: net.minecraft.network.play.server.SPacketUpdateTileEntity) {
        readFromNBT(pkt.nbtCompound)
    }
}

internal class TargetTileEntity : TileEntity(), net.minecraft.util.ITickable {
    internal var triggered: Boolean = false

    /** 倒下动画角度（度）。0=站立，90=完全倒下。 */
    @JvmField internal var rot: Float = 0f
    @JvmField internal var oRot: Float = 0f

    /** 站姿；命中后为 false（倒下），100 tick 后复位。 */
    @JvmField internal var stand: Boolean = true
    @JvmField internal var power: Int = 0

    /** 命名靶子要显示的玩家头颅（只存名字，客户端异步解析皮肤）。 */
    @JvmField internal var ownerName: String? = null

    internal fun trigger(): Unit {
        triggered = true
        stand = false
        markDirty()
    }

    internal fun reset(): Unit {
        triggered = false
        stand = true
        power = 0
        markDirty()
    }

    override fun update(): Unit {
        if (world == null || !world.isRemote) {
            return
        }
        // stand 直接取方块状态：触发时服务端改的是 blockstate（meta 8），
        // 不依赖 TE 数据包到达顺序；rot 动画据此推进。
        val state = world.getBlockState(pos)
        if (state.block is com.tacz.legacy.common.block.LegacyTargetBlock) {
            stand = state.getValue(com.tacz.legacy.common.block.LegacyTargetBlock.STAND)
        }
        oRot = rot
        rot = com.tacz.legacy.common.block.TargetLogic.nextRot(rot, stand)
    }

    override fun readFromNBT(compound: NBTTagCompound): Unit {
        super.readFromNBT(compound)
        triggered = compound.getBoolean("Triggered")
        stand = if (compound.hasKey("Stand")) compound.getBoolean("Stand") else !triggered
        power = compound.getInteger("Power")
        ownerName = if (compound.hasKey("Owner")) compound.getString("Owner") else null
        rot = compound.getFloat("Rot")
    }

    override fun writeToNBT(compound: NBTTagCompound): NBTTagCompound {
        val tag = super.writeToNBT(compound)
        tag.setBoolean("Triggered", triggered)
        tag.setBoolean("Stand", stand)
        tag.setInteger("Power", power)
        ownerName?.let { tag.setString("Owner", it) }
        tag.setFloat("Rot", rot)
        return tag
    }

    override fun getUpdateTag(): NBTTagCompound = writeToNBT(NBTTagCompound())

    override fun getUpdatePacket(): net.minecraft.network.play.server.SPacketUpdateTileEntity =
        net.minecraft.network.play.server.SPacketUpdateTileEntity(pos, 0, updateTag)

    override fun onDataPacket(net: net.minecraft.network.NetworkManager, pkt: net.minecraft.network.play.server.SPacketUpdateTileEntity) {
        readFromNBT(pkt.nbtCompound)
    }

    override fun getRenderBoundingBox(): net.minecraft.util.math.AxisAlignedBB =
        net.minecraft.util.math.AxisAlignedBB(pos.add(-2, 0, -2), pos.add(2, 2, 2))
}

internal class StatueTileEntity : TileEntity(), net.minecraft.util.ITickable {
    internal var storedItem: ItemStack = ItemStack.EMPTY

    /** 旧单格存档迁移只跑一次。 */
    private var migrationChecked: Boolean = false

    internal fun store(stack: ItemStack): Unit {
        storedItem = stack.copy()
        markDirty()
    }

    internal fun clear(): Unit {
        storedItem = ItemStack.EMPTY
        markDirty()
    }

    override fun update(): Unit {
        if (world == null || world.isRemote || migrationChecked) {
            return
        }
        migrationChecked = true
        // 旧存档（双格改造前）只有下半格：惰性补上半，避免方块悬空且不可见。
        val state = world.getBlockState(pos)
        val block = state.block as? com.tacz.legacy.common.block.LegacyStatueBlock ?: return
        if (state.getValue(com.tacz.legacy.common.block.LegacyStatueBlock.HALF) !=
            net.minecraft.block.BlockDoublePlant.EnumBlockHalf.LOWER
        ) {
            return
        }
        val above = pos.up()
        val aboveState = world.getBlockState(above)
        if (aboveState.block !== block && aboveState.block.isReplaceable(world, above)) {
            world.setBlockState(
                above,
                state.withProperty(
                    com.tacz.legacy.common.block.LegacyStatueBlock.HALF,
                    net.minecraft.block.BlockDoublePlant.EnumBlockHalf.UPPER,
                ),
                3,
            )
        }
    }

    override fun readFromNBT(compound: NBTTagCompound): Unit {
        super.readFromNBT(compound)
        storedItem = if (compound.hasKey("StoredItem")) {
            ItemStack(compound.getCompoundTag("StoredItem"))
        } else {
            ItemStack.EMPTY
        }
    }

    override fun writeToNBT(compound: NBTTagCompound): NBTTagCompound {
        val tag = super.writeToNBT(compound)
        if (!storedItem.isEmpty) {
            tag.setTag("StoredItem", storedItem.writeToNBT(NBTTagCompound()))
        }
        return tag
    }

    override fun getUpdateTag(): NBTTagCompound = writeToNBT(NBTTagCompound())

    override fun getUpdatePacket(): net.minecraft.network.play.server.SPacketUpdateTileEntity =
        net.minecraft.network.play.server.SPacketUpdateTileEntity(pos, 0, updateTag)

    override fun onDataPacket(net: net.minecraft.network.NetworkManager, pkt: net.minecraft.network.play.server.SPacketUpdateTileEntity) {
        readFromNBT(pkt.nbtCompound)
    }

    override fun getRenderBoundingBox(): net.minecraft.util.math.AxisAlignedBB =
        net.minecraft.util.math.AxisAlignedBB(pos.add(-2, 0, -2), pos.add(2, 2, 2))
}

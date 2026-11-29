@file:Suppress("DEPRECATION")

package com.tacz.legacy.common.block

import com.tacz.legacy.common.block.entity.GunPegboardTileEntity
import net.minecraft.block.SoundType
import net.minecraft.block.material.Material
import net.minecraft.block.properties.PropertyBool
import net.minecraft.block.properties.PropertyDirection
import net.minecraft.block.properties.PropertyEnum
import net.minecraft.block.state.BlockStateContainer
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.init.SoundEvents
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumHand
import net.minecraft.util.SoundCategory
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d
import net.minecraft.world.IBlockAccess
import net.minecraft.world.World

/**
 * 挂板（上游 com.tacz.guns.block.GunPegboardBlock 的 1.12 等价）。
 *
 * 4x4 主面+可转角折面；点击放枪/旋转；板面可染色。
 * 普通板与发光板共用（发光差异只影响模型资源，随 S7 换包）。
 */
internal open class LegacyGunPegboardBlock(
    registryPath: String,
    /** 是否发光板（仅影响模型资源选择）。 */
    public val glowing: Boolean,
) : LegacyBaseBlock(registryPath, Material.WOOD, SoundType.WOOD) {
    init {
        // 上游 strength(5.0F, 6.0F)；发光板 lightLevel=10。
        setHardness(5.0f)
        setResistance(6.0f)
    }

    public companion object {
        public val FACING: PropertyDirection = PropertyDirection.create("facing", EnumFacing.Plane.HORIZONTAL)
        public val SHAPE: PropertyEnum<LegacyPegboardShape> = PropertyEnum.create("shape", LegacyPegboardShape::class.java)

        /** unlisted 染色属性（-1=未染色；定义在 common 层供 client 渲染消费，meta 4bit 装不下）。 */
        public val PEGBOARD_COLOR: net.minecraftforge.common.property.IUnlistedProperty<Int> = PegboardColorProperty()

        private fun plateBox(facing: EnumFacing): AxisAlignedBB {
            val t = LegacyGunPegboardSlotHelper.PLATE_THICKNESS
            return when (facing) {
                EnumFacing.NORTH -> AxisAlignedBB(0.0, 0.0, 1.0 - t, 1.0, 1.0, 1.0)
                EnumFacing.SOUTH -> AxisAlignedBB(0.0, 0.0, 0.0, 1.0, 1.0, t)
                EnumFacing.WEST -> AxisAlignedBB(1.0 - t, 0.0, 0.0, 1.0, 1.0, 1.0)
                else -> AxisAlignedBB(0.0, 0.0, 0.0, t, 1.0, 1.0)
            }
        }
    }

    init {
        defaultState = blockState.baseState
            .withProperty(FACING, EnumFacing.NORTH)
            .withProperty(SHAPE, LegacyPegboardShape.STRAIGHT)
    }

    override fun createBlockState(): BlockStateContainer =
        net.minecraftforge.common.property.ExtendedBlockState(this, arrayOf(FACING, SHAPE), arrayOf(PEGBOARD_COLOR))

    /**
     * S6 F17 染色视觉：渲染期把 TE.color 填入 unlisted COLOR 属性
     * （client 侧 PegboardDyeBakedModel 按 COLOR>=0 切 dyed 模型，BlockColors 按 COLOR 给 tintIndex 0 上色）。
     */
    override fun getExtendedState(state: IBlockState, world: IBlockAccess, pos: BlockPos): IBlockState {
        val extended = super.getExtendedState(state, world, pos)
        val color = (world.getTileEntity(pos) as? GunPegboardTileEntity)?.getColor() ?: -1
        if (color < 0) {
            return extended
        }
        return (extended as net.minecraftforge.common.property.IExtendedBlockState)
            .withProperty(PEGBOARD_COLOR, color)
    }

    /** 简单 unlisted 整数属性（装箱类型，同展示柜 UnlistedBoolean 教训）。 */
    private class PegboardColorProperty : net.minecraftforge.common.property.IUnlistedProperty<Int> {
        override fun getName(): String = "pegboard_color"

        override fun getType(): Class<Int> = java.lang.Integer::class.java as Class<Int>

        override fun isValid(value: Int?): Boolean = true

        override fun valueToString(value: Int?): String = value?.toString() ?: "null"
    }

    /** meta 4bit：facing(2)+shape(2)。染色 DYED 不进 meta（1.12 装不下）——由 TE.color 派生（UPSTREAM-DIFF §10）。 */
    override fun getStateFromMeta(meta: Int): IBlockState {
        val facing = EnumFacing.byHorizontalIndex(meta and 3)
        val shape = LegacyPegboardShape.entries[(meta shr 2) and 3]
        return defaultState.withProperty(FACING, facing).withProperty(SHAPE, shape)
    }

    override fun getMetaFromState(state: IBlockState): Int {
        val facing = state.getValue(FACING).horizontalIndex
        return facing or (state.getValue(SHAPE).ordinal shl 2)
    }

    override fun withRotation(state: IBlockState, rot: net.minecraft.util.Rotation): IBlockState =
        state.withProperty(FACING, rot.rotate(state.getValue(FACING)))

    override fun withMirror(state: IBlockState, mirrorIn: net.minecraft.util.Mirror): IBlockState {
        var newState = state
        when (state.getValue(SHAPE)) {
            LegacyPegboardShape.CORNER_LEFT -> newState = newState.withProperty(SHAPE, LegacyPegboardShape.CORNER_RIGHT)
            LegacyPegboardShape.CORNER_RIGHT -> newState = newState.withProperty(SHAPE, LegacyPegboardShape.CORNER_LEFT)
            else -> {}
        }
        return newState.withProperty(FACING, mirrorIn.mirror(state.getValue(FACING)))
    }

    /** 放置形态推导（上游 getStateForPlacement 逐行等价：点已有挂板面=延续放置；点顶/底=玩家反向；点侧=clickedFace）。
     * FACING 语义与上游一致 = 板面显示法向（NORTH 板在方块南端）。 */
    override fun getStateForPlacement(
        world: World,
        pos: BlockPos,
        facing: EnumFacing,
        hitX: Float,
        hitY: Float,
        hitZ: Float,
        meta: Int,
        placer: net.minecraft.entity.EntityLivingBase,
        hand: EnumHand?,
    ): IBlockState {
        val clickedState = world.getBlockState(pos.offset(facing.getOpposite()))
        val targetFacing: EnumFacing
        if (clickedState.block is LegacyGunPegboardBlock) {
            var boardFacing = clickedState.getValue(FACING)
            val boardShape = clickedState.getValue(SHAPE)
            if (boardShape != LegacyPegboardShape.STRAIGHT && facing == boardShape.getCornerFacing(boardFacing)) {
                boardFacing = facing
            }
            val playerFacing = placer.getHorizontalFacing()
            // 水平视线正对板面时延续朝向，沿板面看时按玩家朝向放置垂直板（上游原语义）。
            targetFacing = if (playerFacing.axis == boardFacing.axis) boardFacing else playerFacing.opposite
        } else if (facing.axis == EnumFacing.Axis.Y) {
            targetFacing = placer.getHorizontalFacing().opposite
        } else {
            targetFacing = facing
        }
        var state = defaultState.withProperty(FACING, targetFacing)
        state = computeConnectedShape(world, pos, state)
        return state
    }

    /** 上游 getConnectedShape：正前方（显示法向）邻板的朝向形成折角，且另一侧无同朝向直板 → CORNER_*。 */
    private fun computeConnectedShape(world: World, pos: BlockPos, state: IBlockState): IBlockState {
        val facing = state.getValue(FACING)
        val front = world.getBlockState(pos.offset(facing))
        if (front.block is LegacyGunPegboardBlock) {
            val otherFacing = front.getValue(FACING)
            if (otherFacing == facing.rotateYCCW() && !hasStraightConnection(world, pos.offset(facing.rotateY()), facing)) {
                return state.withProperty(SHAPE, LegacyPegboardShape.CORNER_LEFT)
            }
            if (otherFacing == facing.rotateY() && !hasStraightConnection(world, pos.offset(facing.rotateYCCW()), facing)) {
                return state.withProperty(SHAPE, LegacyPegboardShape.CORNER_RIGHT)
            }
        }
        return state
    }

    private fun hasStraightConnection(world: World, pos: BlockPos, facing: EnumFacing): Boolean {
        val neighbor = world.getBlockState(pos)
        return neighbor.block is LegacyGunPegboardBlock && neighbor.getValue(FACING) == facing
    }

    /** 邻居变化重算 SHAPE（上游 updateShape）。 */
    override fun neighborChanged(state: IBlockState, world: World, pos: BlockPos, blockId: net.minecraft.block.Block, fromPos: BlockPos) {
        if (world.isRemote) {
            return
        }
        val newShape = computeConnectedShape(world, pos, state).getValue(SHAPE)
        if (newShape != state.getValue(SHAPE)) {
            val newState = state.withProperty(SHAPE, newShape)
            world.setBlockState(pos, newState, 3)
            val te = world.getTileEntity(pos)
            if (te is GunPegboardTileEntity) {
                te.onBlockStateChanged(state, newState)
                te.setBlockStateArrived(newState)
            }
        }
    }

    /** TE 状态随方块状态（结构方块等 setBlock 通道）到位。 */
    override fun onBlockAdded(world: World, pos: BlockPos, state: IBlockState) {
        val te = world.getTileEntity(pos)
        if (te is GunPegboardTileEntity) {
            te.setBlockStateArrived(state)
        }
    }

    override fun createNewTileEntity(worldIn: World, meta: Int): net.minecraft.tileentity.TileEntity = GunPegboardTileEntity()

    /** 交互：潜行/本板物品→PASS；点空槽+可放物品→放；点有物品→旋转。 */
    override fun onBlockActivated(
        worldIn: World,
        pos: BlockPos,
        state: IBlockState,
        playerIn: EntityPlayer,
        hand: EnumHand,
        facing: EnumFacing,
        hitX: Float,
        hitY: Float,
        hitZ: Float,
    ): Boolean {
        if (playerIn.isSneaking) {
            return false
        }
        val held = playerIn.getHeldItem(hand)
        if (held.item is net.minecraft.item.ItemBlock && (held.item as net.minecraft.item.ItemBlock).block is LegacyGunPegboardBlock) {
            return false
        }
        // 点击换算槽位（hitVec = 方块原点 + 局部坐标）。
        val hitVec = Vec3d(pos.x + hitX.toDouble(), pos.y + hitY.toDouble(), pos.z + hitZ.toDouble())
        val slot = LegacyGunPegboardSlotHelper.getSlot(state, pos, hitVec)
        if (slot < 0) {
            return false
        }
        val te = worldIn.getTileEntity(pos) as? GunPegboardTileEntity ?: return false
        if (worldIn.isRemote) {
            // 客户端：已命中有效槽位即消费本次点击（预测放/转），服务端权威。
            return true
        }
        val current = te.getItem(slot)
        if (current == null) {
            if (com.tacz.legacy.common.item.LegacyGunPegboardItemConfigRead.canPlace(held)) {
                // G12：只有真正放入成功才扣物品，且创造模式不扣（上游创造放置不消耗手持数）。
                if (te.setItem(slot, held)) {
                    (playerIn as? EntityPlayerMP)?.let {
                        registryName?.let { id ->
                            com.tacz.legacy.common.advancement.DisplayGunPlacedTrigger.get().trigger(it, id, held)
                        }
                    }
                    if (!playerIn.capabilities.isCreativeMode) {
                        held.shrink(1)
                    }
                    worldIn.playSound(
                        null as EntityPlayer?, pos,
                        SoundEvents.ENTITY_ITEMFRAME_ADD_ITEM, SoundCategory.BLOCKS,
                        1.0f, 1.0f,
                    )
                }
            }
        } else {
            te.rotateItem(slot)
            worldIn.playSound(
                null as EntityPlayer?, pos,
                SoundEvents.ENTITY_ITEMFRAME_ROTATE_ITEM, SoundCategory.BLOCKS,
                1.0f, 1.0f,
            )
        }
        return true
    }

    /** 破坏：弹落全部物品。 */
    override fun breakBlock(world: World, pos: BlockPos, state: IBlockState) {
        val te = world.getTileEntity(pos)
        if (te is GunPegboardTileEntity) {
            te.dropAllItems()
        }
        super.breakBlock(world, pos, state)
    }

    // 推迟到 harvestBlock 后再移除，确保 getDrops 能读取 TE；槽内物品仍由 breakBlock 掉落。
    override fun removedByPlayer(
        state: IBlockState,
        world: World,
        pos: BlockPos,
        player: EntityPlayer,
        willHarvest: Boolean,
    ): Boolean {
        if (willHarvest) {
            return true
        }
        return super.removedByPlayer(state, world, pos, player, willHarvest)
    }

    override fun harvestBlock(
        worldIn: World,
        player: EntityPlayer,
        pos: BlockPos,
        state: IBlockState,
        te: net.minecraft.tileentity.TileEntity?,
        stack: ItemStack,
    ) {
        super.harvestBlock(worldIn, player, pos, state, te, stack)
        worldIn.setBlockToAir(pos)
    }

    override fun getDrops(world: IBlockAccess, pos: BlockPos, state: IBlockState, fortune: Int): MutableList<ItemStack> {
        val drops = super.getDrops(world, pos, state, fortune)
        // 上游 getDrops：染色时把 color 写进掉落物（继承色不写）；1.12 染色态由 TE.color 派生。
        val color = (world.getTileEntity(pos) as? GunPegboardTileEntity)?.getColorForDrop() ?: -1
        if (color >= 0) {
            for (drop in drops) {
                drop.setTagInfo("PegboardColor", net.minecraft.nbt.NBTTagInt(color))
            }
        }
        return drops
    }

    /** 中键取物保留当前有效颜色，包括继承色。 */
    override fun getPickBlock(
        state: IBlockState,
        target: RayTraceResult,
        world: World,
        pos: BlockPos,
        player: EntityPlayer,
    ): ItemStack {
        val stack = super.getPickBlock(state, target, world, pos, player)
        val color = (world.getTileEntity(pos) as? GunPegboardTileEntity)?.getColor() ?: -1
        if (color >= 0) {
            stack.setTagInfo("PegboardColor", net.minecraft.nbt.NBTTagInt(color))
        }
        return stack
    }

    /** 板面薄片碰撞（上游 VoxelShape：FACING=显示法向，板在法向反侧；NORTH 板 z∈[13/16,1]）。 */
    override fun getBoundingBox(state: IBlockState, source: IBlockAccess, pos: BlockPos): AxisAlignedBB {
        val facing = state.getValue(FACING)
        val shape = state.getValue(SHAPE)
        val base = plateBox(facing)
        if (shape == LegacyPegboardShape.STRAIGHT) {
            return base
        }
        return base.union(plateBox(shape.getCornerFacing(facing)))
    }

    override fun collisionRayTrace(
        state: IBlockState,
        world: World,
        pos: BlockPos,
        start: Vec3d,
        end: Vec3d,
    ): RayTraceResult? {
        val facing = state.getValue(FACING)
        val shape = state.getValue(SHAPE)
        val main = rayTrace(pos, start, end, plateBox(facing))
        if (shape == LegacyPegboardShape.STRAIGHT) {
            return main
        }
        val corner = rayTrace(pos, start, end, plateBox(shape.getCornerFacing(facing)))
        if (main == null) return corner
        if (corner == null) return main
        return if (start.squareDistanceTo(main.hitVec) <= start.squareDistanceTo(corner.hitVec)) main else corner
    }

    override fun getPushReaction(state: IBlockState): net.minecraft.block.material.EnumPushReaction =
        net.minecraft.block.material.EnumPushReaction.DESTROY

    override fun getLightValue(state: IBlockState): Int = if (glowing) 10 else super.getLightValue(state)

    /** 板厚碰撞不能挡住整个方块（点击穿透到墙面）。 */
    override fun isFullCube(state: IBlockState): Boolean = false

    override fun isOpaqueCube(state: IBlockState): Boolean = false
}

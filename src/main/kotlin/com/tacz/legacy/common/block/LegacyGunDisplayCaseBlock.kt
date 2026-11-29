@file:Suppress("DEPRECATION")

package com.tacz.legacy.common.block

import com.tacz.legacy.common.block.entity.GunDisplayCaseTileEntity
import com.tacz.legacy.common.item.LegacyGunPegboardItemConfigRead
import net.minecraft.block.SoundType
import net.minecraft.block.material.Material
import net.minecraft.block.properties.PropertyBool
import net.minecraft.block.properties.PropertyDirection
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
import net.minecraft.util.math.Vec3d
import net.minecraft.world.IBlockAccess
import net.minecraft.world.World
import java.util.ArrayDeque
import java.util.HashSet
import java.util.Random

/**
 * 展示柜（上游 com.tacz.guns.block.GunDisplayCaseBlock 的 1.12 等价）。
 *
 * 4x4=16 槽玻璃柜；默认锁定（玻璃面挡点击），shift 空手点击整组翻转 LOCKED（拼接墙一键开锁）；
 * 未锁时点柜面放枪/旋转。
 *
 * **1.12 适配（UPSTREAM-DIFF §10）**：1.12.2 方块 meta 只有 4 bit，装不下 facing(2)+locked(1)+四连接(4)，
 * 故四连接 bool 移入 TileEntity（NBT+同步包），blockstate 只留 FACING+LOCKED；
 * 上游"点已有展示柜 BFS 收集 forceConnected"简化为邻居属性级联（拼接墙传播等价）。
 */
internal class LegacyGunDisplayCaseBlock(
    registryPath: String,
) : LegacyBaseBlock(registryPath, Material.GLASS, SoundType.GLASS) {
    init {
        // 上游 strength(0.5F, 1200.0F)。
        setHardness(0.5f)
        setResistance(1200.0f)
    }

    public companion object {
        public val FACING: PropertyDirection = PropertyDirection.create("facing", EnumFacing.Plane.HORIZONTAL)
        public val LOCKED: PropertyBool = PropertyBool.create("locked")
        /** 整组开锁/连接 BFS 上限（上游 MAX_GROUP_TOGGLE）。 */
        public const val MAX_GROUP_TOGGLE: Int = 512

        // LOCKED：整柜 12/16 深玻璃盒（四向）。
        private val NORTH_LOCKED = AxisAlignedBB(0.0, 0.0, 4.0 / 16.0, 1.0, 1.0, 1.0)
        private val SOUTH_LOCKED = AxisAlignedBB(0.0, 0.0, 0.0, 1.0, 1.0, 12.0 / 16.0)
        private val WEST_LOCKED = AxisAlignedBB(4.0 / 16.0, 0.0, 0.0, 1.0, 1.0, 1.0)
        private val EAST_LOCKED = AxisAlignedBB(0.0, 0.0, 0.0, 12.0 / 16.0, 1.0, 1.0)

        // 背板（OUTLINE 与 OPEN 碰撞的公共部分，厚 3/16）。
        private val NORTH_BACK = AxisAlignedBB(0.0, 0.0, 13.0 / 16.0, 1.0, 1.0, 1.0)
        private val SOUTH_BACK = AxisAlignedBB(0.0, 0.0, 0.0, 1.0, 1.0, 3.0 / 16.0)
        private val WEST_BACK = AxisAlignedBB(13.0 / 16.0, 0.0, 0.0, 1.0, 1.0, 1.0)
        private val EAST_BACK = AxisAlignedBB(0.0, 0.0, 0.0, 3.0 / 16.0, 1.0, 1.0)

        /** OPEN 碰撞=背板+四边框条（上游 open 形态四向逐盒写出）。 */
        private fun openBoxes(facing: EnumFacing): List<AxisAlignedBB> {
            val t = 12.0 / 16.0
            val back: AxisAlignedBB
            val frame: List<AxisAlignedBB>
            when (facing) {
                EnumFacing.NORTH -> {
                    back = NORTH_BACK
                    frame = listOf(
                        AxisAlignedBB(0.0, 0.0, 4.0 / 16.0, 1.0 / 16.0, 1.0, 1.0),
                        AxisAlignedBB(15.0 / 16.0, 0.0, 4.0 / 16.0, 1.0, 1.0, 1.0),
                        AxisAlignedBB(0.0, 0.0, 4.0 / 16.0, 1.0, 1.0 / 16.0, 1.0),
                        AxisAlignedBB(0.0, 15.0 / 16.0, 4.0 / 16.0, 1.0, 1.0, 1.0),
                    )
                }
                EnumFacing.SOUTH -> {
                    back = SOUTH_BACK
                    frame = listOf(
                        AxisAlignedBB(0.0, 0.0, 0.0, 1.0 / 16.0, 1.0, t),
                        AxisAlignedBB(15.0 / 16.0, 0.0, 0.0, 1.0, 1.0, t),
                        AxisAlignedBB(0.0, 0.0, 0.0, 1.0, 1.0 / 16.0, t),
                        AxisAlignedBB(0.0, 15.0 / 16.0, 0.0, 1.0, 1.0, t),
                    )
                }
                EnumFacing.WEST -> {
                    back = WEST_BACK
                    frame = listOf(
                        AxisAlignedBB(4.0 / 16.0, 0.0, 0.0, 1.0, 1.0, 1.0 / 16.0),
                        AxisAlignedBB(4.0 / 16.0, 0.0, 15.0 / 16.0, 1.0, 1.0, 1.0),
                        AxisAlignedBB(4.0 / 16.0, 0.0, 0.0, 1.0, 1.0 / 16.0, 1.0),
                        AxisAlignedBB(4.0 / 16.0, 15.0 / 16.0, 0.0, 1.0, 1.0, 1.0),
                    )
                }
                else -> {
                    back = EAST_BACK
                    frame = listOf(
                        AxisAlignedBB(0.0, 0.0, 0.0, t, 1.0, 1.0 / 16.0),
                        AxisAlignedBB(0.0, 0.0, 15.0 / 16.0, t, 1.0, 1.0),
                        AxisAlignedBB(0.0, 0.0, 0.0, t, 1.0 / 16.0, 1.0),
                        AxisAlignedBB(0.0, 15.0 / 16.0, 0.0, t, 1.0, 1.0),
                    )
                }
            }
            return listOf(back) + frame
        }

        /** 上游 propertyForDirection 的方向→连接属性语义（1.12 移入 TE 的字段语义）。 */
        internal fun connectionIndex(facing: EnumFacing, direction: EnumFacing): Int {
            if (direction == EnumFacing.UP) {
                return 2
            }
            if (direction == EnumFacing.DOWN) {
                return 3
            }
            if (direction == facing.rotateYCCW()) {
                return 0 // LEFT
            }
            if (direction == facing.rotateY()) {
                return 1 // RIGHT
            }
            return -1
        }

        private fun leftOf(facing: EnumFacing): EnumFacing = facing.rotateYCCW()

        private fun rightOf(facing: EnumFacing): EnumFacing = facing.rotateY()
    }

    init {
        defaultState = blockState.baseState
            .withProperty(FACING, EnumFacing.NORTH)
            .withProperty(LOCKED, true)
    }

    // S7 换包工程：连接数据在 TileEntity（meta 4bit 预算，S5 审计 F1），
    // 渲染期经 getExtendedState 暴露 unlisted 属性（LegacyDisplayCaseConnection.baked 模型消费）。
    override fun createBlockState(): BlockStateContainer =
        net.minecraftforge.common.property.ExtendedBlockState(
            this,
            arrayOf(FACING, LOCKED),
            arrayOf(
                LegacyDisplayCaseConnectionProperties.CONNECTED_LEFT,
                LegacyDisplayCaseConnectionProperties.CONNECTED_RIGHT,
                LegacyDisplayCaseConnectionProperties.CONNECTED_UP,
                LegacyDisplayCaseConnectionProperties.CONNECTED_DOWN,
            ),
        )

    override fun getExtendedState(state: IBlockState, world: IBlockAccess, pos: BlockPos): IBlockState {
        val extended = super.getExtendedState(state, world, pos)
            as? net.minecraftforge.common.property.IExtendedBlockState
            ?: return state
        val facing = state.getValue(FACING)
        val left = connected(world, pos, facing.rotateYCCW())
        val right = connected(world, pos, facing.rotateY())
        val up = connected(world, pos, EnumFacing.UP)
        val down = connected(world, pos, EnumFacing.DOWN)
        return extended
            .withProperty(LegacyDisplayCaseConnectionProperties.CONNECTED_LEFT, left)
            .withProperty(LegacyDisplayCaseConnectionProperties.CONNECTED_RIGHT, right)
            .withProperty(LegacyDisplayCaseConnectionProperties.CONNECTED_UP, up)
            .withProperty(LegacyDisplayCaseConnectionProperties.CONNECTED_DOWN, down)
    }

    /** 渲染期连接判定：优先 TE 持久连接（S5 移入 TE 的四 bool），无 TE 时按"邻是同朝向柜"动态推导。 */
    private fun connected(world: IBlockAccess, pos: BlockPos, direction: EnumFacing): Boolean {
        val neighborPos = pos.offset(direction)
        val neighborState = world.getBlockState(neighborPos)
        if (!connectsTo(state0(world, pos), neighborState)) {
            return false
        }
        val index = connectionIndex(facing0(world, pos), direction)
        val te = world.getTileEntity(pos) as? GunDisplayCaseTileEntity
        return te?.isConnected(index) ?: true
    }

    private fun state0(world: IBlockAccess, pos: BlockPos): IBlockState = world.getBlockState(pos)

    private fun facing0(world: IBlockAccess, pos: BlockPos): EnumFacing = state0(world, pos).getValue(FACING)

    override fun getStateFromMeta(meta: Int): IBlockState {
        val facing = EnumFacing.byHorizontalIndex(meta and 3)
        var state = defaultState.withProperty(FACING, facing)
        if (meta and 4 != 0) {
            state = state.withProperty(LOCKED, false)
        }
        return state
    }

    override fun getMetaFromState(state: IBlockState): Int {
        var meta = state.getValue(FACING).horizontalIndex
        if (!state.getValue(LOCKED)) {
            meta = meta or 4
        }
        return meta
    }

    /** 放置朝向：点已有展示柜=延续其朝向；点顶/底=玩家反向；点侧=clickedFace。 */
    private fun placementFacing(world: World, pos: BlockPos, facing: EnumFacing, placer: net.minecraft.entity.EntityLivingBase): EnumFacing {
        val clickedState = world.getBlockState(pos.offset(facing.getOpposite()))
        if (clickedState.block is LegacyGunDisplayCaseBlock) {
            return clickedState.getValue(FACING)
        }
        return if (facing.axis == EnumFacing.Axis.Y) {
            placer.getHorizontalFacing().getOpposite()
        } else {
            facing
        }
    }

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
        // 连接推导推迟到 onBlockAdded（TE 已创建；shift 放置不解锁不连接）。
        val facingValue = placementFacing(world, pos, facing, placer)
        var state = defaultState.withProperty(FACING, facingValue)
        if (placer.isSneaking) {
            state = state.withProperty(LOCKED, true)
        }
        return state
    }

    /** 邻居变化：TE 连接 true 但邻居不再是同朝向展示柜 → 断开（上游 updateShape）。 */
    override fun neighborChanged(state: IBlockState, world: World, pos: BlockPos, blockId: net.minecraft.block.Block, fromPos: BlockPos) {
        if (world.isRemote) {
            return
        }
        val facing = state.getValue(FACING)
        val direction = facingOfNeighborDelta(pos, fromPos) ?: return
        val index = connectionIndex(facing, direction)
        if (index < 0) {
            return
        }
        val te = world.getTileEntity(pos) as? GunDisplayCaseTileEntity ?: return
        if (te.isConnected(index) && !connectsTo(state, world.getBlockState(fromPos))) {
            te.setConnection(index, false)
        }
    }

    private fun facingOfNeighborDelta(pos: BlockPos, fromPos: BlockPos): EnumFacing? {
        for (direction in EnumFacing.values()) {
            if (pos.offset(direction) == fromPos) {
                return direction
            }
        }
        return null
    }

    /** 放置后连接推导（上游 getStateForPlacement.updateConnections + onPlace.syncConnectedNeighbors）。
     * 1.12 的 onBlockAdded 早于 TE 创建，故玩家放置走 onBlockPlacedBy（此时 TE 已就绪）；
     * **shift 放置不连接**（上游 isSecondaryUseActive 提前返回，独立柜不进组）。 */
    override fun onBlockPlacedBy(
        world: World,
        pos: BlockPos,
        state: IBlockState,
        placer: net.minecraft.entity.EntityLivingBase,
        stack: ItemStack,
    ) {
        super.onBlockPlacedBy(world, pos, state, placer, stack)
        if (world.isRemote || placer.isSneaking) {
            return
        }
        val te = world.getTileEntity(pos) as? GunDisplayCaseTileEntity ?: return
        val facing = state.getValue(FACING)
        for (direction in arrayOf(leftOf(facing), rightOf(facing), EnumFacing.UP, EnumFacing.DOWN)) {
            val index = connectionIndex(facing, direction)
            if (index >= 0 && connectsTo(state, world.getBlockState(pos.offset(direction)))) {
                te.setConnection(index, true)
                syncConnectedNeighbor(world, pos, state, direction)
            }
        }
    }

    /** 非玩家放置通道（/setblock、结构方块）：TE 延迟就绪，下一 tick 只把**已有**连接同步给邻居
     * （上游 onPlace.syncConnectedNeighbors 语义），不新建连接（上游 /setblock 默认四连接全 false）。 */
    override fun onBlockAdded(world: World, pos: BlockPos, state: IBlockState) {
        if (world.isRemote) {
            return
        }
        world.scheduleUpdate(pos, this, 1)
    }

    override fun updateTick(world: World, pos: BlockPos, state: IBlockState, random: Random) {
        if (world.isRemote) {
            return
        }
        val te = world.getTileEntity(pos) as? GunDisplayCaseTileEntity ?: return
        val facing = state.getValue(FACING)
        for (direction in arrayOf(leftOf(facing), rightOf(facing), EnumFacing.UP, EnumFacing.DOWN)) {
            val index = connectionIndex(facing, direction)
            if (index >= 0 && te.isConnected(index)) {
                syncConnectedNeighbor(world, pos, state, direction)
            }
        }
    }

    override fun createNewTileEntity(worldIn: World, meta: Int): net.minecraft.tileentity.TileEntity =
        GunDisplayCaseTileEntity()

    /** 交互：shift 主手非枪=整组翻转 LOCKED；锁定=空手/持枪吞点击；未锁=柜面放枪/旋转。 */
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
        val held = playerIn.getHeldItem(hand)
        val holdingGun = held.item is com.tacz.legacy.api.item.IGun
        if (playerIn.isSneaking) {
            if (playerIn.getHeldItemMainhand().item is com.tacz.legacy.api.item.IGun) {
                return false
            }
            toggleLockFromInteraction(worldIn, pos, state)
            return true
        }
        if (state.getValue(LOCKED)) {
            // 空手/持枪吞点击（sidedSuccess），其他物品 PASS（让物品自己用）。
            return held.isEmpty || holdingGun
        }
        val hitVec = Vec3d(pos.x + hitX.toDouble(), pos.y + hitY.toDouble(), pos.z + hitZ.toDouble())
        val slot = LegacyGunDisplayCaseSlotHelper.getSlot(state, pos, hitVec)
        if (slot < 0) {
            return false
        }
        val te = worldIn.getTileEntity(pos) as? GunDisplayCaseTileEntity ?: return false
        if (worldIn.isRemote) {
            return true
        }
        val stored = te.getItem(slot)
        if (stored.isEmpty) {
            if (!held.isEmpty && LegacyGunPegboardItemConfigRead.canPlace(held) && te.setItem(slot, held)) {
                (playerIn as? EntityPlayerMP)?.let {
                    registryName?.let { id ->
                        com.tacz.legacy.common.advancement.DisplayGunPlacedTrigger.get().trigger(it, id, held)
                    }
                }
                if (!playerIn.capabilities.isCreativeMode) {
                    held.shrink(1)
                }
                worldIn.playSound(null as EntityPlayer?, pos, SoundEvents.ENTITY_ITEMFRAME_ADD_ITEM, SoundCategory.BLOCKS, 1.0f, 1.0f)
                return true
            }
            return held.isEmpty
        }
        if (te.rotateItem(slot)) {
            worldIn.playSound(null as EntityPlayer?, pos, SoundEvents.ENTITY_ITEMFRAME_ROTATE_ITEM, SoundCategory.BLOCKS, 1.0f, 1.0f)
            return true
        }
        return false
    }

    /** OUTLINE：锁定=整盒；开锁=背板。 */
    override fun getBoundingBox(state: IBlockState, source: IBlockAccess, pos: BlockPos): AxisAlignedBB {
        if (state.getValue(LOCKED)) {
            return when (state.getValue(FACING)) {
                EnumFacing.SOUTH -> SOUTH_LOCKED
                EnumFacing.WEST -> WEST_LOCKED
                EnumFacing.EAST -> EAST_LOCKED
                else -> NORTH_LOCKED
            }
        }
        return when (state.getValue(FACING)) {
            EnumFacing.SOUTH -> SOUTH_BACK
            EnumFacing.WEST -> WEST_BACK
            EnumFacing.EAST -> EAST_BACK
            else -> NORTH_BACK
        }
    }

    /** 碰撞：锁定=整盒；开锁=背板+四边框条。 */
    override fun addCollisionBoxToList(
        state: IBlockState,
        worldIn: World,
        pos: BlockPos,
        entityBox: AxisAlignedBB,
        collidingBoxes: MutableList<AxisAlignedBB>,
        entityIn: net.minecraft.entity.Entity?,
        isActualState: Boolean,
    ) {
        if (state.getValue(LOCKED)) {
            addCollisionBoxToList(pos, entityBox, collidingBoxes, getBoundingBox(state, worldIn, pos))
            return
        }
        for (box in openBoxes(state.getValue(FACING))) {
            addCollisionBoxToList(pos, entityBox, collidingBoxes, box)
        }
    }

    override fun breakBlock(world: World, pos: BlockPos, state: IBlockState) {
        val te = world.getTileEntity(pos)
        if (te is GunDisplayCaseTileEntity) {
            te.dropAllItems()
        }
        super.breakBlock(world, pos, state)
    }

    override fun isFullCube(state: IBlockState): Boolean = false

    override fun isOpaqueCube(state: IBlockState): Boolean = false

    /**
     * 占位资源是 block/glass 全立方玻璃（S7 前的暂用模型）。不设半透明层时方块按实心渲染：
     * 玻璃贴图的 alpha 被丢弃、柜内 TESR 物品被整块遮住（审计 §22 F15 活验：柜内枪不可见）。
     * 正式模型随 S7 换入后此 override 仍应保留（玻璃面始终半透明）。
     */
    override fun getRenderLayer(): net.minecraft.util.BlockRenderLayer =
        net.minecraft.util.BlockRenderLayer.TRANSLUCENT

    override fun getPushReaction(state: IBlockState): net.minecraft.block.material.EnumPushReaction =
        net.minecraft.block.material.EnumPushReaction.DESTROY

    /** 上游 syncConnectedNeighbor：把新连接广播给邻居的对应反向连接（TE 字段）。 */
    private fun syncConnectedNeighbor(world: World, pos: BlockPos, state: IBlockState, direction: EnumFacing) {
        val neighborPos = pos.offset(direction)
        val neighborState = world.getBlockState(neighborPos)
        if (!connectsTo(state, neighborState)) {
            return
        }
        val neighborFacing = neighborState.getValue(FACING)
        val neighborIndex = connectionIndex(neighborFacing, direction.getOpposite())
        if (neighborIndex < 0) {
            return
        }
        val neighborTe = world.getTileEntity(neighborPos) as? GunDisplayCaseTileEntity ?: return
        if (!neighborTe.isConnected(neighborIndex)) {
            neighborTe.setConnection(neighborIndex, true)
        }
    }

    /** 整组翻转 LOCKED（toggleLinkedCases BFS ≤512）+音效。 */
    public fun toggleLockFromInteraction(world: World, pos: BlockPos, state: IBlockState) {
        if (world.isRemote) {
            return
        }
        toggleLinkedCases(world, pos, !state.getValue(LOCKED))
        val locked = state.getValue(LOCKED)
        world.playSound(
            null as EntityPlayer?, pos,
            SoundEvents.BLOCK_IRON_DOOR_OPEN, SoundCategory.BLOCKS,
            0.8f, if (locked) 1.1f else 0.9f,
        )
    }

    private fun toggleLinkedCases(world: World, start: BlockPos, locked: Boolean) {
        val startState = world.getBlockState(start)
        if (startState.block !is LegacyGunDisplayCaseBlock) {
            return
        }
        val facing = startState.getValue(FACING)
        val queue = ArrayDeque<BlockPos>()
        val visited = HashSet<BlockPos>()
        queue.add(start)
        while (queue.isNotEmpty() && visited.size < MAX_GROUP_TOGGLE) {
            val pos = queue.removeFirst()
            if (!visited.add(pos)) {
                continue
            }
            val state = world.getBlockState(pos)
            if (state.block !is LegacyGunDisplayCaseBlock || state.getValue(FACING) != facing) {
                continue
            }
            if (state.getValue(LOCKED) != locked) {
                world.setBlockState(pos, state.withProperty(LOCKED, locked), 3)
            }
            queueConnectedCases(world, queue, pos, state)
        }
    }

    /** BFS 沿 TE 连接入队（上游 queueConnectedCases）。 */
    private fun queueConnectedCases(world: World, queue: ArrayDeque<BlockPos>, pos: BlockPos, state: IBlockState) {
        val facing = state.getValue(FACING)
        val tileEntity = world.getTileEntity(pos) as? GunDisplayCaseTileEntity ?: return
        for (direction in arrayOf(leftOf(facing), rightOf(facing), EnumFacing.UP, EnumFacing.DOWN)) {
            val index = connectionIndex(facing, direction)
            if (index >= 0 && tileEntity.isConnected(index)) {
                queue.add(pos.offset(direction))
            }
        }
    }

    private fun connectsTo(state: IBlockState, neighbor: IBlockState): Boolean =
        neighbor.block is LegacyGunDisplayCaseBlock && neighbor.getValue(FACING) == state.getValue(FACING)
}

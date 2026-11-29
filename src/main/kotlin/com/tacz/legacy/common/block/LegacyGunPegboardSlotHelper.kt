package com.tacz.legacy.common.block

import net.minecraft.block.state.IBlockState
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.math.Vec3d

/**
 * 挂板槽位几何（上游 com.tacz.guns.block.GunPegboardSlotHelper 的 1.12 等价）。
 *
 * 板面 3/16 厚，正面 4x4 槽位；转角板两面板每面三列（转角处的列被另一面占用）。
 * 全部纯函数，供方块交互与单测共用。
 */
public object LegacyGunPegboardSlotHelper {
    public const val GRID_SIZE: Int = 4
    public const val SLOTS_PER_FACE: Int = GRID_SIZE * GRID_SIZE
    public const val SLOT_COUNT: Int = SLOTS_PER_FACE * 2
    public const val PLATE_THICKNESS: Double = 3.0 / 16.0
    public const val LINE_OFFSET: Double = 0.004
    public const val LINE_DEPTH: Double = 0.0125

    /** 是否带折面（CORNER_LEFT/CORNER_RIGHT）。 */
    public fun hasCorner(state: IBlockState): Boolean = state.getValue(LegacyGunPegboardBlock.SHAPE) != LegacyPegboardShape.STRAIGHT

    /** 槽位所在板面朝向：slot<16=主面；slot>=16=折面（仅转角板存在）。 */
    public fun getSlotFacing(state: IBlockState, slot: Int): EnumFacing {
        val facing = state.getValue(LegacyGunPegboardBlock.FACING)
        if (slot < SLOTS_PER_FACE) {
            return facing
        }
        val shape = state.getValue(LegacyGunPegboardBlock.SHAPE)
        return shape.getCornerFacing(facing)
    }

    /** 槽位是否有效：直板只有主面槽（0-15）；转角板两面板每面三列（转角列被另一面遮蔽）。 */
    public fun isSlotActive(state: IBlockState, slot: Int): Boolean {
        if (slot < 0 || slot >= SLOT_COUNT) {
            return false
        }
        val shape = state.getValue(LegacyGunPegboardBlock.SHAPE)
        val secondFace = slot >= SLOTS_PER_FACE
        if (shape == LegacyPegboardShape.STRAIGHT) {
            return !secondFace
        }
        val column = slot % GRID_SIZE
        // 上游 blockedColumn = (left == secondFace) ? 0 : GRID_SIZE-1：
        // CORNER_LEFT 主面遮 3 列、折面遮 0 列；CORNER_RIGHT 相反。
        val cornerLeft = shape == LegacyPegboardShape.CORNER_LEFT
        val blockedColumn = if (cornerLeft == secondFace) 0 else GRID_SIZE - 1
        return column != blockedColumn
    }

    /** 点击命中换算槽位；返回 -1=没点在有效槽位上（hitVec 为方块内的世界坐标点）。
     * FACING=显示法向（上游语义）：NORTH 板在 z∈[13/16,1]，depth 从法向反侧量起。 */
    public fun getSlot(state: IBlockState, pos: BlockPos, hitVec: Vec3d): Int {
        var facing = state.getValue(LegacyGunPegboardBlock.FACING)
        val shape = state.getValue(LegacyGunPegboardBlock.SHAPE)
        val x = hitVec.x - pos.x
        val y = hitVec.y - pos.y
        val z = hitVec.z - pos.z
        var faceOffset = 0
        if (shape != LegacyPegboardShape.STRAIGHT) {
            if (!onDisplayFace(facing, x, z)) {
                facing = shape.getCornerFacing(facing)
                if (!onDisplayFace(facing, x, z)) {
                    return -1
                }
                faceOffset = SLOTS_PER_FACE
            }
        }
        // u：板面横向坐标（0..1，上游同映射）。
        val u = when (facing) {
            EnumFacing.SOUTH -> 1.0 - x
            EnumFacing.EAST -> z
            EnumFacing.WEST -> 1.0 - z
            else -> x
        }
        if (u < 0.0 || u >= 1.0 || y < 0.0 || y >= 1.0) {
            return -1
        }
        val column = minOf((u * GRID_SIZE).toInt(), GRID_SIZE - 1)
        val row = minOf((y * GRID_SIZE).toInt(), GRID_SIZE - 1)
        val slot = faceOffset + row * GRID_SIZE + column
        return if (isSlotActive(state, slot)) slot else -1
    }

    /** Resolve the visible display slot from the same block hit used by normal clicks. */
    public fun getDisplaySlot(state: IBlockState, pos: BlockPos, hit: RayTraceResult): Int {
        if (hit.typeOfHit != RayTraceResult.Type.BLOCK || hit.blockPos != pos) return -1
        val slot = getSlot(state, pos, hit.hitVec)
        return if (slot >= 0 && hit.sideHit == getSlotFacing(state, slot)) slot else -1
    }

    /** 上游 onDisplayFace：命中必须贴板面外表面（depth≈3/16），点板背/侧面不算。 */
    private fun onDisplayFace(facing: EnumFacing, x: Double, z: Double): Boolean {
        val depth = when (facing) {
            EnumFacing.SOUTH -> z
            EnumFacing.EAST -> x
            EnumFacing.WEST -> 1.0 - x
            else -> 1.0 - z
        }
        return kotlin.math.abs(depth - PLATE_THICKNESS) < 0.001
    }

    /** 槽位拾取 AABB（上游 getSlotAabb 逐槽薄片：row/col→u/y 区间，贴板面 LINE_DEPTH 厚+inflate 0.002）。 */
    public fun getSlotAabb(state: IBlockState, pos: BlockPos, slot: Int): AxisAlignedBB {
        val row = (slot % SLOTS_PER_FACE) / GRID_SIZE
        val col = slot % GRID_SIZE
        val minU = col / GRID_SIZE.toDouble()
        val maxU = (col + 1) / GRID_SIZE.toDouble()
        val minY = row / GRID_SIZE.toDouble()
        val maxY = (row + 1) / GRID_SIZE.toDouble()
        val facing = getSlotFacing(state, slot)
        val x0: Double
        val x1: Double
        val z0: Double
        val z1: Double
        when (facing) {
            EnumFacing.SOUTH -> {
                x0 = 1.0 - maxU
                x1 = 1.0 - minU
                z0 = PLATE_THICKNESS + LINE_OFFSET
                z1 = PLATE_THICKNESS + LINE_OFFSET + LINE_DEPTH
            }
            EnumFacing.EAST -> {
                x0 = PLATE_THICKNESS + LINE_OFFSET
                x1 = PLATE_THICKNESS + LINE_OFFSET + LINE_DEPTH
                z0 = minU
                z1 = maxU
            }
            EnumFacing.WEST -> {
                x0 = 1.0 - PLATE_THICKNESS - LINE_OFFSET - LINE_DEPTH
                x1 = 1.0 - PLATE_THICKNESS - LINE_OFFSET
                z0 = 1.0 - maxU
                z1 = 1.0 - minU
            }
            else -> {
                x0 = minU
                x1 = maxU
                z0 = 1.0 - PLATE_THICKNESS - LINE_OFFSET - LINE_DEPTH
                z1 = 1.0 - PLATE_THICKNESS - LINE_OFFSET
            }
        }
        return AxisAlignedBB(pos.x + x0, pos.y + minY, pos.z + z0, pos.x + x1, pos.y + maxY, pos.z + z1).grow(0.002)
    }
}

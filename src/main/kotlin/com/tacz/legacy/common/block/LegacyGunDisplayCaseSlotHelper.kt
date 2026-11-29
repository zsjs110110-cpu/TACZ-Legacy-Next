package com.tacz.legacy.common.block

import com.tacz.legacy.common.block.entity.GunDisplayCaseTileEntity
import net.minecraft.block.state.IBlockState
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d

/**
 * 展示柜点击命中换算（上游 com.tacz.guns.block.GunDisplayCaseSlotHelper 的 1.12 等价）。
 * 4x4=16 槽单面；槽位判定只在柜面薄片内生效。
 */
public object LegacyGunDisplayCaseSlotHelper {
    public const val GRID_SIZE: Int = 4
    public const val SLOT_COUNT: Int = GRID_SIZE * GRID_SIZE
    public const val BACK_PANEL_THICKNESS: Double = 3.0 / 16.0
    public const val LINE_OFFSET: Double = 0.004
    public const val LINE_DEPTH: Double = 0.0125

    /** 点击命中换算槽位；返回 -1=没点在有效区域（hitVec 为方块内的世界坐标点）。 */
    public fun getSlot(state: IBlockState, pos: BlockPos, hitVec: Vec3d): Int {
        val facing = state.getValue(LegacyGunDisplayCaseBlock.FACING)
        val x = hitVec.x - pos.x
        val y = hitVec.y - pos.y
        val z = hitVec.z - pos.z
        val u = when (facing) {
            EnumFacing.SOUTH -> 1.0 - x
            EnumFacing.EAST -> z
            EnumFacing.WEST -> 1.0 - z
            else -> x
        }
        if (u < 0.0 || u >= 1.0 || y < 0.0 || y >= 1.0) {
            return -1
        }
        val col = kotlin.math.min((u * GRID_SIZE).toInt(), GRID_SIZE - 1)
        val row = kotlin.math.min((y * GRID_SIZE).toInt(), GRID_SIZE - 1)
        return row * GRID_SIZE + col
    }

    /** 槽格 AABB（拾取/预览薄片，贴柜面）。 */
    public fun getSlotAabb(state: IBlockState, pos: BlockPos, slot: Int): AxisAlignedBB {
        val row = slot / GRID_SIZE
        val col = slot % GRID_SIZE
        val minU = col / GRID_SIZE.toDouble()
        val maxU = (col + 1) / GRID_SIZE.toDouble()
        val minY = row / GRID_SIZE.toDouble()
        val maxY = (row + 1) / GRID_SIZE.toDouble()
        val facing = state.getValue(LegacyGunDisplayCaseBlock.FACING)
        val x0: Double
        val x1: Double
        val z0: Double
        val z1: Double
        when (facing) {
            EnumFacing.SOUTH -> {
                x0 = 1.0 - maxU
                x1 = 1.0 - minU
                z0 = BACK_PANEL_THICKNESS + LINE_OFFSET
                z1 = BACK_PANEL_THICKNESS + LINE_OFFSET + LINE_DEPTH
            }
            EnumFacing.EAST -> {
                x0 = BACK_PANEL_THICKNESS + LINE_OFFSET
                x1 = BACK_PANEL_THICKNESS + LINE_OFFSET + LINE_DEPTH
                z0 = minU
                z1 = maxU
            }
            EnumFacing.WEST -> {
                x0 = 1.0 - BACK_PANEL_THICKNESS - LINE_OFFSET - LINE_DEPTH
                x1 = 1.0 - BACK_PANEL_THICKNESS - LINE_OFFSET
                z0 = 1.0 - maxU
                z1 = 1.0 - minU
            }
            else -> {
                x0 = minU
                x1 = maxU
                z0 = 1.0 - BACK_PANEL_THICKNESS - LINE_OFFSET - LINE_DEPTH
                z1 = 1.0 - BACK_PANEL_THICKNESS - LINE_OFFSET
            }
        }
        return AxisAlignedBB(pos.x + x0, pos.y + minY, pos.z + z0, pos.x + x1, pos.y + maxY, pos.z + z1).grow(0.002)
    }
}

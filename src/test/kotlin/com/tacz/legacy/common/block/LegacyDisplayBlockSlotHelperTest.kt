package com.tacz.legacy.common.block

import net.minecraft.init.Bootstrap
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * S5.3：挂板/展示柜槽位几何（上游 GunPegboardSlotHelper / GunDisplayCaseSlotHelper 纯函数等价）。
 *
 * 审计 §22 归一上游 FACING 语义：FACING=板面显示法向，NORTH 板在 z∈[13/16,1]、SOUTH 板在 z∈[0,3/16]；
 * 挂板与展示柜同用 row=y*4（row 0 在底部）；转角 CORNER_LEFT 主面遮 3 列、折面遮 0 列（RIGHT 对称）。
 */
class LegacyDisplayBlockSlotHelperTest {

    companion object {
        @BeforeClass
        @JvmStatic
        fun setUp() {
            Bootstrap.register()
        }

        // lazy：Block 构造会触发 SoundType/SoundEvents clinit，必须晚于 Bootstrap.register()。
        private val pegboard: LegacyGunPegboardBlock by lazy { LegacyGunPegboardBlock("test_pegboard", glowing = false) }
        private val displayCase: LegacyGunDisplayCaseBlock by lazy { LegacyGunDisplayCaseBlock("test_display_case") }

        private fun pegboardState(facing: EnumFacing, shape: LegacyPegboardShape) =
            pegboard.defaultState
                .withProperty(LegacyGunPegboardBlock.FACING, facing)
                .withProperty(LegacyGunPegboardBlock.SHAPE, shape)

        private fun caseState(facing: EnumFacing) =
            displayCase.defaultState.withProperty(LegacyGunDisplayCaseBlock.FACING, facing)

        /** 挂板板面点击点：u/v 为板面网格（0-1），命中贴板面外表面（上游 onDisplayFace |depth-t|<0.001）。 */
        private fun pegHit(facing: EnumFacing, u: Double, v: Double): Vec3d {
            val t = LegacyGunPegboardSlotHelper.PLATE_THICKNESS
            return when (facing) {
                EnumFacing.SOUTH -> Vec3d(1.0 - u, v, t)
                EnumFacing.NORTH -> Vec3d(u, v, 1.0 - t)
                EnumFacing.EAST -> Vec3d(t, v, u)
                EnumFacing.WEST -> Vec3d(1.0 - t, v, 1.0 - u)
                else -> throw IllegalArgumentException()
            }
        }

        /** 展示柜柜面点击点（getSlot 不判深度，只判 u/y 界内）。 */
        private fun caseHit(facing: EnumFacing, u: Double, y: Double): Vec3d {
            val t = LegacyGunDisplayCaseSlotHelper.BACK_PANEL_THICKNESS +
                LegacyGunDisplayCaseSlotHelper.LINE_OFFSET + LegacyGunDisplayCaseSlotHelper.LINE_DEPTH / 2
            return when (facing) {
                EnumFacing.SOUTH -> Vec3d(1.0 - u, y, t)
                EnumFacing.NORTH -> Vec3d(u, y, 1.0 - t)
                EnumFacing.EAST -> Vec3d(t, y, u)
                EnumFacing.WEST -> Vec3d(1.0 - t, y, 1.0 - u)
                else -> throw IllegalArgumentException()
            }
        }
    }

    // ==================== 挂板直板 ====================

    @Test
    fun `挂板直板 16 槽全活且折面 16 槽全死`() {
        val straight = pegboardState(EnumFacing.SOUTH, LegacyPegboardShape.STRAIGHT)
        for (slot in 0 until LegacyGunPegboardSlotHelper.SLOT_COUNT) {
            val secondFace = slot >= LegacyGunPegboardSlotHelper.SLOTS_PER_FACE
            assertEquals(!secondFace, LegacyGunPegboardSlotHelper.isSlotActive(straight, slot))
        }
        assertFalse(LegacyGunPegboardSlotHelper.isSlotActive(straight, -1))
        assertFalse(LegacyGunPegboardSlotHelper.isSlotActive(straight, LegacyGunPegboardSlotHelper.SLOT_COUNT))
    }

    @Test
    fun `挂板转角两面板每面三列`() {
        // 上游 blockedColumn = (left == secondFace) ? 0 : 3：LEFT 主面遮 3、折面遮 0；RIGHT 对称。
        val cornerLeft = pegboardState(EnumFacing.SOUTH, LegacyPegboardShape.CORNER_LEFT)
        for (slot in 0 until LegacyGunPegboardSlotHelper.SLOT_COUNT) {
            val secondFace = slot >= LegacyGunPegboardSlotHelper.SLOTS_PER_FACE
            val column = slot % LegacyGunPegboardSlotHelper.GRID_SIZE
            val blockedColumn = if (!secondFace) 3 else 0
            assertEquals(
                "slot=$slot secondFace=$secondFace",
                column != blockedColumn,
                LegacyGunPegboardSlotHelper.isSlotActive(cornerLeft, slot),
            )
        }
        val cornerRight = pegboardState(EnumFacing.SOUTH, LegacyPegboardShape.CORNER_RIGHT)
        for (slot in 0 until LegacyGunPegboardSlotHelper.SLOT_COUNT) {
            val secondFace = slot >= LegacyGunPegboardSlotHelper.SLOTS_PER_FACE
            val column = slot % LegacyGunPegboardSlotHelper.GRID_SIZE
            val blockedColumn = if (!secondFace) 0 else 3
            assertEquals(
                "slot=$slot secondFace=$secondFace",
                column != blockedColumn,
                LegacyGunPegboardSlotHelper.isSlotActive(cornerRight, slot),
            )
        }
    }

    @Test
    fun `挂板点击命中网格`() {
        val state = pegboardState(EnumFacing.SOUTH, LegacyPegboardShape.STRAIGHT)
        val pos = BlockPos.ORIGIN
        // row=y*4：v=0.125（底）→row 0；u=0.125→col 0→slot 0。
        assertEquals(0, LegacyGunPegboardSlotHelper.getSlot(state, pos, pegHit(EnumFacing.SOUTH, 0.125, 0.125)))
        assertEquals(3, LegacyGunPegboardSlotHelper.getSlot(state, pos, pegHit(EnumFacing.SOUTH, 0.875, 0.125)))
        assertEquals(12, LegacyGunPegboardSlotHelper.getSlot(state, pos, pegHit(EnumFacing.SOUTH, 0.125, 0.875)))
        assertEquals(5, LegacyGunPegboardSlotHelper.getSlot(state, pos, pegHit(EnumFacing.SOUTH, 0.375, 0.375)))
    }

    @Test
    fun `挂板四朝向板面位置与上游一致`() {
        val pos = BlockPos.ORIGIN
        // NORTH 板在 z 大侧（表面 z=1-t）。
        val north = pegboardState(EnumFacing.NORTH, LegacyPegboardShape.STRAIGHT)
        assertEquals(0, LegacyGunPegboardSlotHelper.getSlot(north, pos, pegHit(EnumFacing.NORTH, 0.125, 0.125)))
        // 直板不判深度（上游同）：u/y 界内即命中。
        assertEquals(0, LegacyGunPegboardSlotHelper.getSlot(north, pos, Vec3d(0.125, 0.125, 0.05)))
        // EAST 板在 x 小侧（表面 x=t），u=z。
        val east = pegboardState(EnumFacing.EAST, LegacyPegboardShape.STRAIGHT)
        assertEquals(0, LegacyGunPegboardSlotHelper.getSlot(east, pos, pegHit(EnumFacing.EAST, 0.125, 0.125)))
        // WEST 板在 x 大侧（表面 x=1-t），u=1-z。
        val west = pegboardState(EnumFacing.WEST, LegacyPegboardShape.STRAIGHT)
        assertEquals(3, LegacyGunPegboardSlotHelper.getSlot(west, pos, pegHit(EnumFacing.WEST, 0.875, 0.125)))
    }

    @Test
    fun `挂板北面与南面列镜像`() {
        // SOUTH：u=1-x；NORTH：u=x——同一世界 x 点在两朝向下列镜像（u 参数语义相同，世界坐标不同）。
        val south = pegboardState(EnumFacing.SOUTH, LegacyPegboardShape.STRAIGHT)
        val north = pegboardState(EnumFacing.NORTH, LegacyPegboardShape.STRAIGHT)
        val pos = BlockPos.ORIGIN
        // NORTH：u=0.125（世界 x=0.125）→col 0。
        assertEquals(0, LegacyGunPegboardSlotHelper.getSlot(north, pos, pegHit(EnumFacing.NORTH, 0.125, 0.125)))
        assertEquals(3, LegacyGunPegboardSlotHelper.getSlot(north, pos, pegHit(EnumFacing.NORTH, 0.875, 0.125)))
        // SOUTH 对称（u=1-x）：世界 x=0.125 →u=0.875→col 3；x=0.875→col 0。
        val t = LegacyGunPegboardSlotHelper.PLATE_THICKNESS
        assertEquals(3, LegacyGunPegboardSlotHelper.getSlot(south, pos, Vec3d(0.125, 0.125, t)))
        assertEquals(0, LegacyGunPegboardSlotHelper.getSlot(south, pos, Vec3d(0.875, 0.125, t)))
    }

    @Test
    fun `挂板转角折面命中与遮蔽列拒绝`() {
        val corner = pegboardState(EnumFacing.SOUTH, LegacyPegboardShape.CORNER_LEFT)
        val pos = BlockPos.ORIGIN
        val t = LegacyGunPegboardSlotHelper.PLATE_THICKNESS
        // 折面朝向=EAST（SOUTH.ccw），板在 x∈[0,t]，u=z：z=0.375→col 1，y=0.125→row 0→slot 17。
        assertEquals(17, LegacyGunPegboardSlotHelper.getSlot(corner, pos, Vec3d(t, 0.125, 0.375)))
        // 折面遮 0 列（z∈[0,0.25)）→ -1。
        assertEquals(-1, LegacyGunPegboardSlotHelper.getSlot(corner, pos, Vec3d(t, 0.125, 0.125)))
        // 主面遮 3 列（u∈[0.75,1)→x∈(0,0.25]）→ -1。
        assertEquals(-1, LegacyGunPegboardSlotHelper.getSlot(corner, pos, Vec3d(0.125, 0.125, t)))
        // 主面有效列仍命中：x=0.375→u=0.625→col 2→slot 2。
        assertEquals(2, LegacyGunPegboardSlotHelper.getSlot(corner, pos, Vec3d(0.375, 0.125, t)))
        // 两面板表面都不贴（点在板体之外）→ -1。
        assertEquals(-1, LegacyGunPegboardSlotHelper.getSlot(corner, pos, Vec3d(0.5, 0.5, 0.5)))
    }

    @Test
    fun `挂板逐槽 AABB 贴板面`() {
        val state = pegboardState(EnumFacing.SOUTH, LegacyPegboardShape.STRAIGHT)
        val pos = BlockPos.ORIGIN
        val t = LegacyGunPegboardSlotHelper.PLATE_THICKNESS
        // slot 0（row 0 col 0）：SOUTH u=1-x→x∈[0.75,1]；y∈[0,0.25]；z 贴 t。
        val aabb = LegacyGunPegboardSlotHelper.getSlotAabb(state, pos, 0)
        assertTrue(aabb.minX >= 0.74 && aabb.maxX <= 1.01)
        assertTrue(aabb.minY >= -0.01 && aabb.maxY <= 0.26)
        assertTrue(aabb.minZ >= t - 0.01 && aabb.maxZ <= t + 0.03)
        // slot 15（row 3 col 3）：x∈[0,0.25]，y∈[0.75,1]。
        val last = LegacyGunPegboardSlotHelper.getSlotAabb(state, pos, 15)
        assertTrue(last.maxX <= 0.26 && last.minY >= 0.74)
    }

    // ==================== 展示柜 ====================

    @Test
    fun `展示柜 16 槽网格映射`() {
        // 展示柜 row=y*4（与挂板相反）：y=0.125→row 0（底部）；y=0.875→row 3（顶部）。
        val state = caseState(EnumFacing.SOUTH)
        val pos = BlockPos.ORIGIN
        assertEquals(0, LegacyGunDisplayCaseSlotHelper.getSlot(state, pos, caseHit(EnumFacing.SOUTH, 0.125, 0.125)))
        assertEquals(3, LegacyGunDisplayCaseSlotHelper.getSlot(state, pos, caseHit(EnumFacing.SOUTH, 0.875, 0.125)))
        assertEquals(12, LegacyGunDisplayCaseSlotHelper.getSlot(state, pos, caseHit(EnumFacing.SOUTH, 0.125, 0.875)))
        assertEquals(15, LegacyGunDisplayCaseSlotHelper.getSlot(state, pos, caseHit(EnumFacing.SOUTH, 0.875, 0.875)))
        // 西面：u=1-z，caseHit(WEST,u) 构造 z=1-u 使 getSlot u 透传参数值。
        val west = caseState(EnumFacing.WEST)
        assertEquals(3, LegacyGunDisplayCaseSlotHelper.getSlot(west, pos, caseHit(EnumFacing.WEST, 0.875, 0.125)))
        assertEquals(0, LegacyGunDisplayCaseSlotHelper.getSlot(west, pos, caseHit(EnumFacing.WEST, 0.125, 0.125)))
    }

    @Test
    fun `展示柜越界点无效`() {
        val state = caseState(EnumFacing.SOUTH)
        val pos = BlockPos.ORIGIN
        assertEquals(-1, LegacyGunDisplayCaseSlotHelper.getSlot(state, pos, Vec3d(-0.1, 0.5, 0.2)))
        assertEquals(-1, LegacyGunDisplayCaseSlotHelper.getSlot(state, pos, Vec3d(0.5, 1.5, 0.2)))
        val aabb = LegacyGunDisplayCaseSlotHelper.getSlotAabb(state, pos, 0)
        assertTrue(aabb.maxX > aabb.minX && aabb.maxY > aabb.minY)
        assertFalse(LegacyGunDisplayCaseSlotHelper.getSlotAabb(state, pos, 5).maxX < 0.0)
    }
}

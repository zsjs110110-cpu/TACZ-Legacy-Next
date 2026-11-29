package com.tacz.legacy.common.block

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SUP-04：target / statue / target_minecart 纯逻辑回归。
 *
 * 口径来自上游 TACZ 1.2.0：
 * - TargetBlock.getRedstoneStrength：下半恒 1，上半按命中点离中心距离 15→1 衰减；
 * - TargetBlockEntity.clientTick：站姿每 tick 回 18°，倒下每 tick +45° 且封顶 90°；
 * - TargetRenderer / StatueRenderer / TargetMinecartRenderer 的朝向与浮动变换。
 */
class TargetLogicTest {

    // ------------------------------------------------------------------
    // 红石强度
    // ------------------------------------------------------------------

    @Test
    fun `lower half always outputs one`() {
        assertEquals(1, TargetLogic.redstoneStrength(0.5, 0.5, 0.5, 2, false))
        assertEquals(1, TargetLogic.redstoneStrength(0.0, 0.0, 0.0, 1, false))
    }

    @Test
    fun `upper half center outputs fifteen`() {
        // 命中点在靶心 (0.5, 0.32, 0.5)，任意轴距离均为 0 → percent=1 → 15
        assertEquals(15, TargetLogic.redstoneStrength(0.5, 0.32, 0.5, 2, true))
        assertEquals(15, TargetLogic.redstoneStrength(0.5, 0.32, 0.5, 1, true))
        assertEquals(15, TargetLogic.redstoneStrength(0.5, 0.32, 0.5, 0, true))
    }

    @Test
    fun `upper half edge clamps to one`() {
        // 距离 0.25 及以上 → percent 0 → 仍保底 1
        assertEquals(1, TargetLogic.redstoneStrength(0.0, 0.32, 0.5, 2, true))
        assertEquals(1, TargetLogic.redstoneStrength(0.5, 0.32, 0.0, 1, true))
        assertEquals(1, TargetLogic.redstoneStrength(0.5, 0.0, 0.5, 0, true))
    }

    @Test
    fun `axis selects the upstream max pair`() {
        // Y 轴：max(|x-0.5|, |z-0.5|)；Z 轴：max(|x-0.5|, |y-0.32|)；X 轴：max(|y-0.32|, |z-0.5|)
        // frac=(0.4, 0.32, 0.45)：x=0.1, y=0, z=0.05
        assertEquals(9, TargetLogic.redstoneStrength(0.4, 0.32, 0.45, 1, true)) // Y: max(x,z)=.1 → floor(15*.6)=9
        assertEquals(9, TargetLogic.redstoneStrength(0.4, 0.32, 0.45, 2, true)) // Z: max(x,y)=.1 → 9
        assertEquals(12, TargetLogic.redstoneStrength(0.4, 0.32, 0.45, 0, true)) // X: max(y,z)=.05 → floor(15*.8)=12
    }

    // ------------------------------------------------------------------
    // target 倒下 / 复位
    // ------------------------------------------------------------------

    @Test
    fun `stand pose returns eighteen degrees per tick`() {
        assertEquals(72f, TargetLogic.nextRot(90f, true), 0.0001f)
        assertEquals(0f, TargetLogic.nextRot(18f, true), 0.0001f)
        assertEquals(0f, TargetLogic.nextRot(0f, true), 0.0001f)
    }

    @Test
    fun `knocked pose advances forty five degrees and caps at ninety`() {
        assertEquals(45f, TargetLogic.nextRot(0f, false), 0.0001f)
        assertEquals(90f, TargetLogic.nextRot(45f, false), 0.0001f)
        assertEquals(90f, TargetLogic.nextRot(90f, false), 0.0001f)
    }

    // ------------------------------------------------------------------
    // 朝向 / 浮动 / 靶车
    // ------------------------------------------------------------------

    @Test
    fun `target and statue yaw match upstream transforms`() {
        // target：facing.horizontalIndex * 90；statue：((index+2)%4)*90
        assertEquals(0f, TargetLogic.targetYawDegrees(0), 0.0001f)
        assertEquals(180f, TargetLogic.targetYawDegrees(2), 0.0001f)
        assertEquals(180f, TargetLogic.statueYawDegrees(0), 0.0001f)
        assertEquals(0f, TargetLogic.statueYawDegrees(2), 0.0001f)
        assertEquals(90f, TargetLogic.statueYawDegrees(3), 0.0001f)
    }

    @Test
    fun `statue bob follows sine of half second period`() {
        assertEquals(0.0, TargetLogic.statueBob(0.0), 1.0e-9)
        assertEquals(0.1 * Math.sin(1.0), TargetLogic.statueBob(500.0), 1.0e-9)
        assertEquals(0.1 * Math.sin(2.0), TargetLogic.statueBob(1000.0), 1.0e-9)
        // now/500 = 3π/2 → -0.1
        assertEquals(-0.1, TargetLogic.statueBob(500.0 * 3.0 * Math.PI / 2.0), 1.0e-9)
    }

    @Test
    fun `target upper bone tilts negative and interpolates`() {
        assertEquals(Math.toRadians(-90.0).toFloat(), TargetLogic.targetUpperRadians(1f, 0f, 90f), 1.0e-5f)
        assertEquals(Math.toRadians(-45.0).toFloat(), TargetLogic.targetUpperRadians(0.5f, 0f, 90f), 1.0e-5f)
        assertEquals(0f, TargetLogic.targetUpperRadians(0f, 0f, 90f), 1.0e-5f)
    }

    @Test
    fun `minecart renderer yaw mirrors entity yaw`() {
        assertEquals(180f, TargetLogic.minecartYawDegrees(0f), 0.0001f)
        assertEquals(90f, TargetLogic.minecartYawDegrees(90f), 0.0001f)
    }
}

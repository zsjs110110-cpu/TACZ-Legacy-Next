package com.tacz.legacy.common.entity

import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.Vec3d
import org.junit.Assert.assertEquals
import org.junit.Test

/** SUP-07: pure part of the latency-compensated hitbox. */
class LegacyHitboxHelperTest {
    private val unitBox = AxisAlignedBB(0.0, 0.0, 0.0, 1.0, 1.0, 1.0)

    @Test
    fun `zero velocity keeps the box unchanged`() {
        val box = LegacyHitboxHelper.applyHitboxOffsets(
            unitBox, Vec3d.ZERO, 0.0, 3.0,
            isPlayer = false, hasVehicle = false, isTargetEntity = false,
        )
        assertEquals(0.0, box.minX, 1.0E-9)
        assertEquals(1.0, box.maxX, 1.0E-9)
        assertEquals(0.0, box.minY, 1.0E-9)
        assertEquals(1.0, box.maxY, 1.0E-9)
    }

    @Test
    fun `crouch expansion adds upward height only`() {
        val box = LegacyHitboxHelper.applyHitboxOffsets(
            unitBox, Vec3d.ZERO, 0.0625, 0.0,
            isPlayer = true, hasVehicle = false, isTargetEntity = false,
        )
        assertEquals(0.0, box.minY, 1.0E-9)
        assertEquals(1.0625, box.maxY, 1.0E-9)
    }

    @Test
    fun `velocity expands then shifts the box backward`() {
        val box = LegacyHitboxHelper.applyHitboxOffsets(
            unitBox, Vec3d(2.0, 0.0, 0.0), 0.0, 0.0,
            isPlayer = false, hasVehicle = false, isTargetEntity = false,
        )
        // expandTowards(+2) -> [0,3]; final -5*velocity -> [-10,-7]
        assertEquals(-10.0, box.minX, 1.0E-9)
        assertEquals(-7.0, box.maxX, 1.0E-9)
    }

    @Test
    fun `player offset applies before the final backward shift`() {
        val box = LegacyHitboxHelper.applyHitboxOffsets(
            unitBox, Vec3d(2.0, 0.0, 0.0), 0.0, 3.0,
            isPlayer = true, hasVehicle = false, isTargetEntity = false,
        )
        // [0,3] + 3*2 -> [6,9] - 5*2 -> [-4,-1]
        assertEquals(-4.0, box.minX, 1.0E-9)
        assertEquals(-1.0, box.maxX, 1.0E-9)
    }

    @Test
    fun `vehicle and target extras stack`() {
        val box = LegacyHitboxHelper.applyHitboxOffsets(
            unitBox, Vec3d(2.0, 0.0, 0.0), 0.0, 3.0,
            isPlayer = true, hasVehicle = true, isTargetEntity = false,
        )
        // [0,3] +1.5*2 -> [3,6] +3*2 -> [9,12] -2.5*2 -> [4,7] -5*2 -> [-6,-3]
        assertEquals(-6.0, box.minX, 1.0E-9)
        assertEquals(-3.0, box.maxX, 1.0E-9)
    }
}

package com.tacz.legacy.client.particle

import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.Assert.*
import org.junit.Test

class RenewSmokeAnchorTest {
    private fun assertMatrix(expected: Matrix4f, actual: Matrix4f) {
        for (col in 0..3) for (row in 0..3)
            assertEquals(expected.get(col, row), actual.get(col, row), .0002f)
    }

    @Test fun worldTransformRetainsRotatedNonUniformBoneBasis() {
        val base = Matrix4f().rotateZ(.2f).rotateX(-.3f).rotateY(.7f).translate(3f, 4f, 5f)
        val relative = Matrix4f().translation(2f, 3f, -4f).rotateX(.8f).rotateY(-.4f).scale(2f, 3f, 4f)
        val muzzle = Matrix4f(base).mul(relative)
        val actual = RenewSmokeAnchor.worldMatrix(base, muzzle, 500.0, 4.0, -800.0)!!
        val expected = Matrix4f().translation(500f, 4f, -800f).mul(relative)
        assertMatrix(expected, actual)
        val axis = actual.transformDirection(Vector3f(0f, 0f, -1f))
        val expectedAxis = relative.transformDirection(Vector3f(0f, 0f, -1f))
        assertEquals(expectedAxis.x, axis.x, .0001f)
        assertEquals(expectedAxis.y, axis.y, .0001f)
        assertEquals(expectedAxis.z, axis.z, .0001f)
        assertEquals(4f, axis.length(), .0001f)
    }

    @Test fun localMuzzleOffsetFollowsBoneRatherThanPlayerLook() {
        val bone = Matrix4f().translation(1f, 2f, 3f).rotateY((Math.PI / 2).toFloat()).scale(2f, 3f, 4f)
        val world = RenewSmokeAnchor.worldMatrix(Matrix4f(), bone, 100.0, 10.0, 200.0)!!
        val displaced = Matrix4f(world).translate(0f, 0f, -.5f).getTranslation(Vector3f())
        assertEquals(99f, displaced.x, .0001f)
        assertEquals(12f, displaced.y, .0001f)
        assertEquals(203f, displaced.z, .0001f)
    }

    @Test fun invalidInputsRejectWithoutMutatingValidInputs() {
        val base = Matrix4f().rotateZ(.5f)
        val muzzle = Matrix4f(base).translate(1f, 2f, 3f)
        val baseBefore = Matrix4f(base)
        val muzzleBefore = Matrix4f(muzzle)
        assertNotNull(RenewSmokeAnchor.worldMatrix(base, muzzle, 0.0, 0.0, 0.0))
        assertMatrix(baseBefore, base)
        assertMatrix(muzzleBefore, muzzle)
        assertNull(RenewSmokeAnchor.worldMatrix(Matrix4f().scale(0f), muzzle, 0.0, 0.0, 0.0))
        assertNull(RenewSmokeAnchor.worldMatrix(base, Matrix4f().m00(Float.NaN), 0.0, 0.0, 0.0))
        assertNull(RenewSmokeAnchor.worldMatrix(base, muzzle, Double.POSITIVE_INFINITY, 0.0, 0.0))
        assertNull(RenewSmokeAnchor.worldMatrix(base, muzzle, Double.MAX_VALUE, 0.0, 0.0))
    }
}
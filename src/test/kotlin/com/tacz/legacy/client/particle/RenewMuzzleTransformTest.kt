package com.tacz.legacy.client.particle

import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.Assert.*
import org.junit.Test

class RenewMuzzleTransformTest {
    private fun assertVector(expected: Vector3f, actual: Vector3f, epsilon: Float = .0001f) {
        assertEquals(expected.x, actual.x, epsilon)
        assertEquals(expected.y, actual.y, epsilon)
        assertEquals(expected.z, actual.z, epsilon)
    }

    @Test fun fovScalesLateralOriginAndBasisButNeverDepth() {
        val muzzle = Matrix4f().translation(.3f, -.2f, -2f).rotateY(.4f)
        val result = RenewMuzzleTransform.toWorld(Matrix4f(), muzzle, 0.0, 0.0, 0.0, .5f)!!
        assertVector(Vector3f(.6f, -.4f, -2f), result.getTranslation(Vector3f()))
        val expected = Matrix4f().scaling(2f, 2f, 1f).mul(muzzle)
        for (col in 0..3) for (row in 0..3)
            assertEquals(expected.get(col, row), result.get(col, row), .00001f)
        assertEquals(2f, RenewMuzzleTransform.worldParticleScale(.5f), 0f)
    }

    @Test fun exactWorldViewInvertsRollPitchYawBobAndEyeOffset() {
        // Mirrors 1.12 order, including the camera-space 0.05 forward shift.
        val view = Matrix4f().translate(.01f, -.02f, .05f)
            .rotateZ(.33f).rotateX(-.4f).rotateY(2.1f).translate(0f, -1.62f, 0f)
        val muzzle = Matrix4f().translation(.2f, -.25f, -1.4f).rotateX(.2f).rotateZ(.1f)
        val world = RenewMuzzleTransform.toWorld(view, muzzle, 10.25, 4.125, -8.75, .7f)!!
        val local = Vector3f(.02f, .03f, -.12f)
        val absolute = world.transformPosition(Vector3f(local))
        val rendered = view.transformPosition(absolute.sub(10.25f, 4.125f, -8.75f))
        val expected = Matrix4f().scaling(1f/.7f, 1f/.7f, 1f).mul(muzzle).transformPosition(Vector3f(local))
        assertVector(expected, rendered)
    }

    @Test fun attachmentOffsetUsesAnimatedBoneForwardNotPlayerLook() {
        val muzzle = Matrix4f().translation(1f, 2f, -3f).rotateY((Math.PI/2).toFloat())
        val world = RenewMuzzleTransform.toWorld(Matrix4f(), muzzle, 0.0, 0.0, 0.0, 1f)!!
        val before = world.getTranslation(Vector3f())
        val after = Matrix4f(world).translate(0f, 0f, -.5f).getTranslation(Vector3f())
        assertVector(Vector3f(-.5f, 0f, 0f), after.sub(before))
    }

    @Test fun interpolatedRenderOriginIsPreservedWithoutAdvancingToTickEnd() {
        val previous = 10.0; val current = 14.0; val partial = .25
        val world = RenewMuzzleTransform.toWorld(Matrix4f(), Matrix4f().translation(0f, 1.62f, -1f),
            previous + (current - previous) * partial, 3.0, 0.0, 1f)!!
        assertVector(Vector3f(11f, 4.62f, -1f), world.getTranslation(Vector3f()))
    }

    @Test fun invalidTransformsFailClosedAndMissingFovFallsBackToIdentityScale() {
        assertNull(RenewMuzzleTransform.toWorld(Matrix4f().scale(0f), Matrix4f(), 0.0, 0.0, 0.0, 1f))
        assertNull(RenewMuzzleTransform.toWorld(Matrix4f(), Matrix4f().m30(Float.NaN), 0.0, 0.0, 0.0, 1f))
        assertNull(RenewMuzzleTransform.toWorld(Matrix4f(), Matrix4f(), Double.NaN, 0.0, 0.0, 1f))
        assertEquals(1f, RenewMuzzleTransform.worldParticleScale(Float.NaN), 0f)
        assertEquals(1f, RenewMuzzleTransform.worldParticleScale(0f), 0f)
    }
}
package com.tacz.legacy.client.event

import com.tacz.legacy.util.math.MathUtil
import org.junit.Assert.assertEquals
import org.junit.Test

class FirstPersonFovHooksTest {
    @Test
    fun `resolve item model fov target prefers attachment views fov with zoom wrap`() {
        val resolved = FirstPersonFovHooks.resolveItemModelFovTarget(floatArrayOf(38.0f, 26.0f), 3, 52.0f, 70.0f)

        assertEquals(26.0f, resolved, 1.0e-6f)
    }

    @Test
    fun `resolve item model fov target falls back to gun display fov`() {
        val resolved = FirstPersonFovHooks.resolveItemModelFovTarget(null, 7, 52.0f, 70.0f)

        assertEquals(52.0f, resolved, 1.0e-6f)
    }

    @Test
    fun `resolve item model fov target falls back to original fov when no overrides exist`() {
        val resolved = FirstPersonFovHooks.resolveItemModelFovTarget(null, 0, null, 70.0f)

        assertEquals(70.0f, resolved, 1.0e-6f)
    }

    @Test
    fun `compute magnified world fov uses ease in expo default curve`() {
        // CL02：无曲线时上游默认 easeInExpo —— fovProgress = 2^(10*0.5-10) = 2^-5 = 0.03125
        val expected = MathUtil.magnificationToFov(1.0 + (4.0 - 1.0) * 0.03125, 70.0)
        val resolved = FirstPersonFovHooks.computeMagnifiedWorldFov(70.0f, 4.0f, 0.5f, null)

        assertEquals(expected.toFloat(), resolved, 1.0e-5f)
    }

    @Test
    fun `blend item model fov lerps by curve-adjusted progress`() {
        // CL02：无曲线时 fovProgress = easeInExpo(0.25) = 2^(-7.5) ≈ 0.0055243
        val blended = FirstPersonFovHooks.blendItemModelFov(70.0f, 40.0f, 0.25f, null)

        assertEquals(70.0f + (40.0f - 70.0f) * 0.0055243f, blended, 1.0e-4f)
    }

    @Test
    fun `camera animation multiplier shrinks by sqrt zoom while aiming`() {
        // CL02：上游 GunItemRendererWrapper 1 - p + p/sqrt(zoom)
        assertEquals(1.0f, FirstPersonFovHooks.cameraAnimationMultiplier(0.0f, 4.0f), 1.0e-6f)
        assertEquals(0.5f, FirstPersonFovHooks.cameraAnimationMultiplier(1.0f, 4.0f), 1.0e-6f)
        assertEquals(1.0f, FirstPersonFovHooks.cameraAnimationMultiplier(1.0f, 1.0f), 1.0e-6f)
        assertEquals(0.75f, FirstPersonFovHooks.cameraAnimationMultiplier(0.5f, 4.0f), 1.0e-6f)
    }

    @Test
    fun `camera animation multiplier tolerates non-finite inputs`() {
        assertEquals(1.0f, FirstPersonFovHooks.cameraAnimationMultiplier(Float.NaN, 4.0f), 1.0e-6f)
        assertEquals(1.0f, FirstPersonFovHooks.cameraAnimationMultiplier(1.0f, Float.NaN), 1.0e-6f)
    }
}

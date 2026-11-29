package com.tacz.legacy.client.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * AU02：上游 GunSoundInstance 构造的响度曲线纯数学复现回归。
 * 引擎内实现按同一公式（创建时按监听者距离结算，(v*(1-d/D))²，rolloff=0 禁额外衰减）。
 * 抽取纯函数形态做单测，避免 LWJGL/OpenAL 依赖。
 */
class AttenuationCurveTest {

    /** 与 TACZOpenALSoundEngine.play 内联公式一致的纯函数。 */
    // Calls the production gain function; no duplicate attenuation formula in this test.
    private fun effectiveVolume(volume: Float, listenerX: Double, listenerY: Double, listenerZ: Double,
                                 entityX: Double, entityY: Double, entityZ: Double, maxDistance: Int): Float {
        val d = sqrt(
            (listenerX - entityX) * (listenerX - entityX)
                + (listenerY - entityY) * (listenerY - entityY)
                + (listenerZ - entityZ) * (listenerZ - entityZ),
        ).toFloat()
        return EntitySoundAttenuation.gain(volume, d, maxDistance.toFloat())
    }

    @Test
    fun `at listener position volume stays full (squared identity)`() {
        val v = effectiveVolume(1.0f, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 16)
        assertEquals(1.0f, v, 1e-6f)
    }

    @Test
    fun `half distance gives quarter gain (squared curve)`() {
        // d/D = 0.5 → linear 0.5 → squared 0.25
        val v = effectiveVolume(1.0f, 8.0, 0.0, 0.0, 0.0, 0.0, 0.0, 16)
        assertEquals(0.25f, v, 1e-6f)
    }

    @Test
    fun `at max distance and beyond gain is zero`() {
        val atMax = effectiveVolume(1.0f, 16.0, 0.0, 0.0, 0.0, 0.0, 0.0, 16)
        assertEquals(0.0f, atMax, 1e-6f)
        val beyond = effectiveVolume(1.0f, 64.0, 0.0, 0.0, 0.0, 0.0, 0.0, 16)
        assertEquals(0.0f, beyond, 1e-6f)
    }

    @Test
    fun `volume scales linearly before squaring`() {
        // volume 0.5、d/D=0.5 → (0.5*0.5)² = 0.0625
        val v = effectiveVolume(0.5f, 8.0, 0.0, 0.0, 0.0, 0.0, 0.0, 16)
        assertEquals(0.0625f, v, 1e-6f)
    }

    @Test
    fun `curve is monotonic decreasing with distance`() {
        var previous = 2.0f
        for (step in 0..16) {
            val v = effectiveVolume(1.0f, step.toDouble(), 0.0, 0.0, 0.0, 0.0, 0.0, 16)
            assertTrue("d=$step v=$v 应单调不增", v <= previous + 1e-6f)
            previous = v
        }
    }

    @Test
    fun `max distance below 1 is clamped to 1 (no division blowup)`() {
        val v = effectiveVolume(1.0f, 4.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0)
        assertEquals(0.0f, v, 1e-6f)
    }

    @Test
    fun `nonunit source volume is squared at zero distance`() {
        assertEquals(0.25f, EntitySoundAttenuation.gain(0.5f, 0f, 16f), 1e-6f)
    }

    @Test
    fun `quiet source retains squared volume at quarter distance`() {
        // (0.2 * 0.75)^2, not 0.2 * 0.75^2.
        assertEquals(0.0225f, EntitySoundAttenuation.gain(0.2f, 4f, 16f), 1e-6f)
    }

    @Test
    fun `existing engine source volume clamps remain unchanged`() {
        assertEquals(0f, EntitySoundAttenuation.gain(-0.5f, 0f, 16f), 1e-6f)
        assertEquals(0.25f, EntitySoundAttenuation.gain(2f, 8f, 16f), 1e-6f)
    }
}

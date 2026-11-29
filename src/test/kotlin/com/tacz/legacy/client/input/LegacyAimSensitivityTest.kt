package com.tacz.legacy.client.input

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.atan
import kotlin.math.tan

class LegacyAimSensitivityTest {
    @Test
    fun `hip fire preserves original sensitivity`() {
        assertEquals(1.0, LegacyAimSensitivity.multiplier(70.0, 4.0, 0.0, 1.33, 0.5), 0.0)
    }

    @Test
    fun `both settings affect ADS sensitivity`() {
        val offset = tan(Math.toRadians(35.0)) * 1.33
        val ratio = atan(offset / 4.0) / atan(offset)
        assertEquals(ratio, LegacyAimSensitivity.multiplier(70.0, 4.0, 1.0, 1.33, 1.0), 1e-10)
        assertEquals(ratio * 0.5, LegacyAimSensitivity.multiplier(70.0, 4.0, 1.0, 1.33, 0.5), 1e-10)
        assertEquals(0.75, LegacyAimSensitivity.multiplier(70.0, 1.0, 0.5, 1.33, 0.5), 1e-10)
    }

    @Test
    fun `zero screen distance coefficient uses the center limit`() {
        assertEquals(0.25, LegacyAimSensitivity.multiplier(70.0, 4.0, 1.0, 0.0, 1.0), 1e-10)
    }
}

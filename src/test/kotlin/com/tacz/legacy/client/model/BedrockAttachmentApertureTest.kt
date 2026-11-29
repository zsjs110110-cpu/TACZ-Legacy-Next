package com.tacz.legacy.client.model

import com.tacz.legacy.client.model.functional.ScopeGunDepthMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BedrockAttachmentApertureTest {
    @Test
    fun `aperture stays centered and round in framebuffer pixels`() {
        for ((width, height) in listOf(854 to 480, 1024 to 768, 1920 to 1080)) {
            val aperture = ScopeGunDepthMask.create(0.29f, -0.41f, 80f, width, height)!!
            assertEquals(0.29f, aperture.centerX, 0f)
            assertEquals(-0.41f, aperture.centerY, 0f)
            assertEquals(80f * height / 480f, aperture.radiusX * width / 2f, 0.0001f)
            assertEquals(80f * height / 480f, aperture.radiusY * height / 2f, 0.0001f)
        }
    }

    @Test
    fun `invalid and entirely offscreen apertures do not stamp`() {
        assertNull(ScopeGunDepthMask.create(Float.NaN, 0f, 80f, 854, 480))
        assertNull(ScopeGunDepthMask.create(0f, 0f, 0f, 854, 480))
        assertNull(ScopeGunDepthMask.create(0f, 0f, 80f, 0, 480))
        assertNull(ScopeGunDepthMask.create(2f, 0f, 80f, 854, 480))
    }

    @Test
    fun `retained apertures reset after gun draw without leaking into a nested stencil draw`() {
        val draws = mutableListOf<String>()
        assertFalse(ScopeGunDepthMask.retain { draws += "unscoped" })
        ScopeGunDepthMask(true).use {
            assertTrue(ScopeGunDepthMask.retain { draws += "reset primary" })
            ScopeGunDepthMask(false).use {
                assertFalse(ScopeGunDepthMask.retain { draws += "stencil" })
            }
            assertTrue(ScopeGunDepthMask.retain { draws += "reset overlay" })
            draws += "gun"
        }
        assertEquals(listOf("gun", "reset overlay", "reset primary"), draws)
        assertFalse(ScopeGunDepthMask.retain { draws += "stale" })
    }
}

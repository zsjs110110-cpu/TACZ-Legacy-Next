package com.tacz.legacy.client.resource.pojo.display.attachment

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S4.1 镜片屏幕空间 pass：ScopeLensConfig pojo 默认值/收敛/hasEdgeEffects 与
 * AttachmentDisplay.scope_lens 解析单测。
 */
class ScopeLensConfigTest {

    @Test
    fun `defaults match upstream`() {
        val config = ScopeLensConfig()
        config.init()
        assertEquals(0.05f, config.distortion, 0f)
        assertEquals(0.007f, config.aberration, 0f)
        assertEquals(0.35f, config.edgeWidth, 0f)
        assertEquals(1.0f, config.vignetteStrength, 0f)
        assertEquals(0.35f, config.vignetteWidth, 0f)
        assertEquals("#70AEE8", config.tint)
        assertEquals(0.2f, config.tintStrength, 0f)
        assertEquals(ScopeVisionMode.NORMAL, config.visionMode)
        assertEquals(3.0f, config.visionGain, 0f)
        assertEquals(0.025f, config.visionNoise, 0f)
    }

    @Test
    fun `init clamps out of range values to bounds`() {
        val json = """
            {"distortion": 0.5, "aberration": 0.2, "edge_width": 5.0,
             "vignette_strength": 2.0, "vignette_width": 9.0,
             "tint": "#FF0000", "tint_strength": 0.7,
             "vision_mode": "THERMAL_WHITE_HOT", "vision_gain": 40.0, "vision_noise": 0.9}
        """.trimIndent()
        val config = Gson().fromJson(json, ScopeLensConfig::class.java)
        config.init()
        assertEquals(0.2f, config.distortion, 0f)
        assertEquals(0.03f, config.aberration, 0f)
        assertEquals(2.0f, config.edgeWidth, 0f)
        assertEquals(1.0f, config.vignetteStrength, 0f)
        assertEquals(2.0f, config.vignetteWidth, 0f)
        assertEquals("#FF0000", config.tint)
        assertEquals(0.7f, config.tintStrength, 0f)
        assertEquals(ScopeVisionMode.THERMAL_WHITE_HOT, config.visionMode)
        assertEquals(12.0f, config.visionGain, 0f)
        assertEquals(0.2f, config.visionNoise, 0f)
    }

    @Test
    fun `init restores defaults for non finite values`() {
        val json = """
            {"distortion": "NaN", "aberration": "Infinity"}
        """.trimIndent()
        val config = Gson().fromJson(json, ScopeLensConfig::class.java)
        config.init()
        assertEquals(0.05f, config.distortion, 0f)
        assertEquals(0.007f, config.aberration, 0f)
    }

    @Test
    fun `null vision mode falls back to normal`() {
        val config = ScopeLensConfig()
        val field = ScopeLensConfig::class.java.getDeclaredField("visionMode")
        field.isAccessible = true
        field.set(config, null)
        config.init()
        assertEquals(ScopeVisionMode.NORMAL, config.visionMode)
    }

    @Test
    fun `has edge effects combines distortion and vignette`() {
        val none = ScopeLensConfig()
        none.init()
        // 默认值：edgeWidth>0 且 distortion>0 → true
        assertTrue(none.hasEdgeEffects())

        val jsonNoDistortion = """
            {"distortion": 0.0, "aberration": 0.0, "vignette_strength": 0.0}
        """.trimIndent()
        val noDistortion = Gson().fromJson(jsonNoDistortion, ScopeLensConfig::class.java)
        noDistortion.init()
        assertFalse(noDistortion.hasEdgeEffects())

        val jsonVignetteOnly = """
            {"distortion": 0.0, "aberration": 0.0, "vignette_strength": 0.5, "vignette_width": 0.4}
        """.trimIndent()
        val vignetteOnly = Gson().fromJson(jsonVignetteOnly, ScopeLensConfig::class.java)
        vignetteOnly.init()
        assertTrue(vignetteOnly.hasEdgeEffects())

        val jsonEdgeZero = """
            {"distortion": 0.5, "edge_width": 0.0, "vignette_strength": 1.0, "vignette_width": 0.0}
        """.trimIndent()
        val edgeZero = Gson().fromJson(jsonEdgeZero, ScopeLensConfig::class.java)
        edgeZero.init()
        assertFalse(edgeZero.hasEdgeEffects())
    }

    @Test
    fun `thermal modes are recognized`() {
        assertTrue(ScopeVisionMode.THERMAL_WHITE_HOT.isThermal)
        assertTrue(ScopeVisionMode.THERMAL_BLACK_HOT.isThermal)
        assertTrue(ScopeVisionMode.THERMAL_IRONBOW.isThermal)
        assertFalse(ScopeVisionMode.NORMAL.isThermal)
        assertFalse(ScopeVisionMode.NIGHT_VISION_GREEN.isThermal)
        assertFalse(ScopeVisionMode.NIGHT_VISION_WHITE.isThermal)
    }

    @Test
    fun `attachment display parses scope lens section`() {
        // 只放 scope_lens 段（model/texture 是 ResourceLocation，需 displayGson 适配器，与本测试无关）
        val json = """
            {"scope_lens": {"distortion": 0.1, "vision_mode": "NIGHT_VISION_GREEN"}}
        """.trimIndent()
        val display = Gson().fromJson(json, AttachmentDisplay::class.java)
        display.init()
        val lens = display.scopeLens
        assertNotNull(lens)
        assertEquals(0.1f, lens!!.distortion, 0f)
        assertEquals(ScopeVisionMode.NIGHT_VISION_GREEN, lens.visionMode)
    }

    @Test
    fun `attachment display without scope lens keeps default instance`() {
        val json = """{}"""
        val display = Gson().fromJson(json, AttachmentDisplay::class.java)
        display.init()
        assertNotNull(display.scopeLens)
        assertEquals(0.05f, display.scopeLens!!.distortion, 0f)
    }

    @Test
    fun `attachment display explicit null scope lens restores default`() {
        val json = """{"scope_lens": null}"""
        val display = Gson().fromJson(json, AttachmentDisplay::class.java)
        // Gson 将显式 null 覆盖字段默认值
        assertNull(display.scopeLens)
        display.init()
        assertNotNull(display.scopeLens)
        assertEquals(0.05f, display.scopeLens!!.distortion, 0f)
    }
}

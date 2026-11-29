package com.tacz.legacy.client.resource.pojo.display.gun

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import org.junit.Assert.*
import org.junit.Test

/**
 * CL01: rangefinder schema, clamping and pure projection math.
 */
class RangefinderMathTest {
    private val gson: Gson = GsonBuilder().create()

    @Test
    fun `rangefinder config deserializes all fields`() {
        val json = """{
            "max_distance": 256.0,
            "refresh_tick": 5,
            "show_impact_prediction": true,
            "impact_prediction_color": "#00FFFF",
            "impact_prediction_scale": 2.0
        }"""
        val rangefinder = gson.fromJson(json, Rangefinder::class.java)
        assertEquals(256.0f, rangefinder.maxDistance, 0.001f)
        assertEquals(5, rangefinder.refreshTick)
        assertTrue(rangefinder.isShowImpactPrediction)
        assertEquals(0xFF00FFFF.toInt(), rangefinder.impactPredictionColor)
        assertEquals(2.0f, rangefinder.impactPredictionScale, 0.001f)
    }

    @Test
    fun `rangefinder defaults and clamps match upstream`() {
        val defaults = gson.fromJson("{}", Rangefinder::class.java)
        assertEquals(512.0f, defaults.maxDistance, 0.001f)
        assertEquals(2, defaults.refreshTick)
        assertFalse(defaults.isShowImpactPrediction)
        assertEquals(0xFFFFFFFF.toInt(), defaults.impactPredictionColor)
        assertEquals(1.0f, defaults.impactPredictionScale, 0.001f)

        val clamped = gson.fromJson(
            """{"max_distance": -5, "refresh_tick": 0, "impact_prediction_scale": 0, "impact_prediction_color": "00ff00"}""",
            Rangefinder::class.java
        )
        assertEquals(512.0f, clamped.maxDistance, 0.001f)
        assertEquals(2, clamped.refreshTick)
        assertEquals(1.0f, clamped.impactPredictionScale, 0.001f)
        // 6 位颜色补 #，非法颜色回退白色
        assertEquals(0xFF00FF00.toInt(), clamped.impactPredictionColor)
        val invalid = gson.fromJson("""{"impact_prediction_color": "not-a-color"}""", Rangefinder::class.java)
        assertEquals(0xFFFFFFFF.toInt(), invalid.impactPredictionColor)
    }

    @Test
    fun `text show deserializes rangefinder block`() {
        val textShow = gson.fromJson(
            """{"text": "%rangefinder% M", "rangefinder": {"show_impact_prediction": true, "max_distance": 128}}""",
            TextShow::class.java
        )
        assertEquals("%rangefinder% M", textShow.textKey)
        assertNotNull(textShow.rangefinder)
        assertTrue(textShow.rangefinder.isShowImpactPrediction)
        assertEquals(128.0f, textShow.rangefinder.maxDistance, 0.001f)
        assertNull(gson.fromJson("""{"text": "x"}""", TextShow::class.java).rangefinder)
    }

    @Test
    fun `distance text rounds and zero pads to max distance digits`() {
        assertEquals("007", RangefinderMath.formatDistance(7.4, 512f))
        assertEquals("008", RangefinderMath.formatDistance(7.6, 512f))
        assertEquals("512", RangefinderMath.formatDistance(512.0, 512f))
        assertEquals("1000", RangefinderMath.formatDistance(1000.0, 512f))
        assertEquals("07", RangefinderMath.formatDistance(7.0, 50f))
        assertEquals("---", RangefinderMath.formatDistance(Double.NaN, 512f))
        assertEquals("---", RangefinderMath.formatDistance(-1.0, 512f))
    }

    @Test
    fun `drop integrates gravity and friction`() {
        // 无重力无阻力时水平瞄准不应产生下坠
        assertEquals(0.0, RangefinderMath.calculateDrop(50.0, 0.0, 5.0f, 0.0f, 0.0f), 1.0E-6)
        // 有重力时下坠为负且随距离增大
        val near = RangefinderMath.calculateDrop(20.0, 0.0, 5.0f, 0.05f, 0.01f)
        val far = RangefinderMath.calculateDrop(100.0, 0.0, 5.0f, 0.05f, 0.01f)
        assertTrue(near < 0.0)
        assertTrue(far < near)
        assertTrue(java.lang.Double.isFinite(far))
    }

    @Test
    fun `projection y maps drop into ndc and rejects invalid fov`() {
        val projection = RangefinderMath.projectionY(-0.5, 50.0, 0.5f)
        assertTrue(java.lang.Float.isFinite(projection))
        assertTrue(projection > 0.0f)
        // 下坠越大，投影偏移越大
        val larger = RangefinderMath.projectionY(-1.0, 50.0, 0.5f)
        assertTrue(larger > projection)
        assertTrue(java.lang.Float.isNaN(RangefinderMath.projectionY(-0.5, 50.0, 0.0f)))
        assertTrue(java.lang.Float.isNaN(RangefinderMath.projectionY(Double.NaN, 50.0, 0.5f)))
    }

    @Test
    fun `calibrated local y maps pixels and falls back when degenerate`() {
        // origin=100px, 1 unit=20px, target=160px => 3 local units
        assertEquals(3.0f, RangefinderMath.calibratedLocalY(100f, 120f, 160f, 0.5f), 0.001f)
        // 退化时使用上游 fallback：ndc * 80
        assertEquals(40.0f, RangefinderMath.calibratedLocalY(100f, 100f, 160f, 0.5f), 0.001f)
        // 钳制到 ±1000
        assertEquals(1000.0f, RangefinderMath.calibratedLocalY(0f, 1f, 5000f, 0f), 0.001f)
    }

    @Test
    fun `viewport y converts ndc and clamps text light`() {
        assertEquals(360f, RangefinderMath.viewportY(0f, 0, 720), 0.001f)
        assertEquals(720f, RangefinderMath.viewportY(1f, 0, 720), 0.001f)
        assertEquals(0f, RangefinderMath.viewportY(-1f, 0, 720), 0.001f)
    }
}

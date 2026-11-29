package com.tacz.legacy.client.resource.pojo.display.gun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CL02：AdsCurve 缓动/窗口/clamp 行为测试（上游 AdsCurve 等价移植）。
 *
 * 全部用 Java 反射拿 Ease 枚举逐个求值 —— 枚举是 private 的，但求值语义
 * （0 处为 0、1 处为 1、单调性、窗口外 clamp）是公共行为，可以直接从
 * evaluate(progress) 出口验证。
 */
class AdsCurveTest {
    @Test
    fun linearCurveIdentity() {
        val curve = AdsCurve()
        assertTrue(curve.isValid())
        // 默认 [0,1] LINEAR：evaluate 就是恒等
        assertEquals(0f, curve.evaluate(0f), 0.0001f)
        assertEquals(0.5f, curve.evaluate(0.5f), 0.0001f)
        assertEquals(1f, curve.evaluate(1f), 0.0001f)
    }

    @Test
    fun windowRemapsProgress() {
        // 窗口 [0.2, 1.0]：progress<0.2 全取 0，窗口内线性重映射
        val curve = AdsCurve::class.java.getDeclaredConstructor().newInstance().apply {
            val startField = javaClass.getDeclaredField("start").also { it.isAccessible = true }
            startField.setFloat(this, 0.2f)
        }
        assertTrue(curve.isValid())
        assertEquals(0f, curve.evaluate(0.1f), 0.0001f)
        assertEquals(0.5f, curve.evaluate(0.6f), 0.0001f)
        assertEquals(1f, curve.evaluate(1.0f), 0.0001f)
    }

    @Test
    fun invalidWindowRejected() {
        val curve = AdsCurve::class.java.getDeclaredConstructor().newInstance().apply {
            val endField = javaClass.getDeclaredField("end").also { it.isAccessible = true }
            endField.setFloat(this, 0.5f)
            val startField = javaClass.getDeclaredField("start").also { it.isAccessible = true }
            startField.setFloat(this, 0.6f)
        }
        // start >= end 无效
        assertFalse(curve.isValid())
    }

    @Test
    fun smoothstepMidpoint() {
        // GSON 真实路径：snake_case 序列化名 + smoothstep 求值（3t²-2t³ 中点=0.5）
        val curve = com.google.gson.Gson().fromJson("""{"ease": "smoothstep"}""", AdsCurve::class.java)
        assertTrue(curve.isValid())
        assertEquals(0.5f, curve.evaluate(0.5f), 0.0001f)
        assertEquals(0f, curve.evaluate(0f), 0.0001f)
        assertEquals(1f, curve.evaluate(1f), 0.0001f)
    }

    @Test
    fun easeInExpoDefaultProgress() {
        // ease_in_expo：0 处为 0，其余 2^(10t-10)——首段前冲
        val curve = com.google.gson.Gson().fromJson("""{"ease": "ease_in_expo"}""", AdsCurve::class.java)
        assertEquals(0f, curve.evaluate(0f), 0.0001f)
        assertEquals(0.00390625f, curve.evaluate(0.2f), 0.0001f)
        assertEquals(1f, curve.evaluate(1f), 0.0001f)
    }

    @Test
    fun allEaseNamesDeserialize() {
        // 24 种缓动名全部可反序列化（snake_case 主名）
        val names = listOf(
            "linear", "ease_in_sine", "ease_out_sine", "ease_in_out_sine",
            "ease_in_quad", "ease_out_quad", "ease_in_out_quad",
            "ease_in_cubic", "ease_out_cubic", "ease_in_out_cubic",
            "ease_in_quart", "ease_out_quart", "ease_in_out_quart",
            "ease_in_quint", "ease_out_quint", "ease_in_out_quint",
            "ease_in_expo", "ease_out_expo", "ease_in_out_expo",
            "ease_in_circ", "ease_out_circ", "ease_in_out_circ",
            "ease_in_back", "ease_out_back", "ease_in_out_back", "smoothstep",
        )
        val gson = com.google.gson.Gson()
        for (name in names) {
            val curve = gson.fromJson("""{"ease": "$name"}""", AdsCurve::class.java)
            assertTrue("ease $name should be valid", curve.isValid())
            assertEquals("ease $name at 0", 0f, curve.evaluate(0f), 0.0006f)
            assertEquals("ease $name at 1", 1f, curve.evaluate(1f), 0.0006f)
        }
    }

    @Test
    fun clampedOutsideWindow() {
        // clamp=true（默认）：窗口外截断到 0/1
        val curve = AdsCurve::class.java.getDeclaredConstructor().newInstance().apply {
            val startField = javaClass.getDeclaredField("start").also { it.isAccessible = true }
            startField.setFloat(this, 0.2f)
            val endField = javaClass.getDeclaredField("end").also { it.isAccessible = true }
            endField.setFloat(this, 0.8f)
        }
        assertEquals(0f, curve.evaluate(0.1f), 0.0001f)
        assertEquals(0f, curve.evaluate(-0.5f), 0.0001f)
        assertEquals(1f, curve.evaluate(0.9f), 0.0001f)
        assertEquals(1f, curve.evaluate(1.5f), 0.0001f)
    }
}

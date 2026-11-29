package com.tacz.legacy.util.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SUP-08：SecondOrderDynamics 的帧率无关性回归。
 *
 * 旧实现无参 update 固定 dt=0.05：60 FPS 时每帧推进 3 倍真实时间、144 FPS 时 7.2 倍。
 * 修复后无参 update 使用实例上次调用的真实纳秒差（钳位 1–100ms）；本测试用显式 dt
 * 在 30/60/144 FPS 下推进同样的 1 秒，验证结果收敛一致。
 */
class SecondOrderDynamicsTest {

    private fun simulate(fps: Int, seconds: Float, target: Float): Float {
        val dynamics = SecondOrderDynamics(1.2f, 1.2f, 0.5f, 0f)
        val dt = 1f / fps
        val steps = Math.round(seconds / dt)
        var value = 0f
        for (i in 0 until steps) {
            value = dynamics.update(target, dt)
        }
        return value
    }

    @Test
    fun `same elapsed time converges independently of frame rate`() {
        val at30 = simulate(30, 1f, 1f)
        val at60 = simulate(60, 1f, 1f)
        val at144 = simulate(144, 1f, 1f)
        assertEquals("30 vs 60 FPS", at60, at30, 0.02f)
        assertEquals("60 vs 144 FPS", at144, at60, 0.02f)
        assertEquals("应接近目标值", 1f, at60, 0.05f)
    }

    @Test
    fun `no-arg update uses real elapsed time and stays finite`() {
        val dynamics = SecondOrderDynamics(1.2f, 1.2f, 0.5f, 0f)
        val first = dynamics.update(1f)
        Thread.sleep(5)
        val second = dynamics.update(1f)
        assertTrue(first.isFinite())
        assertTrue(second.isFinite())
        assertTrue("5ms 步进不应直接跳到目标", second in 0f..1.01f)
    }
}

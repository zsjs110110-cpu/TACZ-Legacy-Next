package com.tacz.legacy.client.renderer.scope

import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A05b 多目镜列表捕获（上游 ScopeLensRenderer.LENSES 语义：双目镜瞄具
 * scope_amg_10/hamr/mk5hd/standard_8x/vudu = ocular_scope_N + ocular_sight_N 各自独立
 * center/radius，渲染时逐目镜各画各的镜头效果）。纯 JVM 部分：capture 累积/清空/拒收；
 * GL 渲染循环由游戏内活验覆盖。
 */
class LegacyScopeLensRendererMultiOcularTest {

    private fun config(): ScopeLensConfig = ScopeLensConfig()

    @Test
    fun `multiple oculars accumulate in capture order`() {
        LegacyScopeLensRenderer.beginFrame()
        LegacyScopeLensRenderer.beginAttachmentRender(null, config())
        LegacyScopeLensRenderer.captureOcular(100f, 240f, 60f)
        LegacyScopeLensRenderer.captureOcular(500f, 240f, 30f)
        val oculars = LegacyScopeLensRenderer.debugOculars()
        assertEquals("双目镜按捕获顺序累积（上游 LENSES 列表语义）", 2, oculars.size)
        assertEquals(100f, oculars[0].canvasX, 0f)
        assertEquals(60f, oculars[0].canvasRadius, 0f)
        assertEquals(500f, oculars[1].canvasX, 0f)
        assertEquals(30f, oculars[1].canvasRadius, 0f)
        LegacyScopeLensRenderer.endAttachmentRender()
        LegacyScopeLensRenderer.beginFrame()
    }

    @Test
    fun `beginFrame clears the ocular list`() {
        LegacyScopeLensRenderer.beginFrame()
        LegacyScopeLensRenderer.beginAttachmentRender(null, config())
        LegacyScopeLensRenderer.captureOcular(200f, 200f, 50f)
        assertTrue(LegacyScopeLensRenderer.debugOculars().isNotEmpty())
        LegacyScopeLensRenderer.endAttachmentRender()
        LegacyScopeLensRenderer.beginFrame()
        assertTrue("beginFrame 必须清空列表（上帧数据不得跨帧泄漏）", LegacyScopeLensRenderer.debugOculars().isEmpty())
        assertFalse(LegacyScopeLensRenderer.debugHasCapture())
    }

    @Test
    fun `invalid ocular captures are rejected`() {
        LegacyScopeLensRenderer.beginFrame()
        LegacyScopeLensRenderer.beginAttachmentRender(null, config())
        LegacyScopeLensRenderer.captureOcular(Float.NaN, 100f, 50f)
        LegacyScopeLensRenderer.captureOcular(100f, Float.POSITIVE_INFINITY, 50f)
        LegacyScopeLensRenderer.captureOcular(100f, 100f, 0.01f)
        LegacyScopeLensRenderer.captureOcular(100f, 100f, -5f)
        assertTrue("NaN/非有限/半径过小一律拒收（capture 门槛与遮罩 fan 的 continue 对齐）",
            LegacyScopeLensRenderer.debugOculars().isEmpty())
        assertFalse(LegacyScopeLensRenderer.debugHasCapture())
        LegacyScopeLensRenderer.endAttachmentRender()
        LegacyScopeLensRenderer.beginFrame()
    }

    @Test
    fun `capture without lens config is a no-op`() {
        LegacyScopeLensRenderer.beginFrame()
        // 未 beginAttachmentRender（lensConfig=null）：上游 EXPERIMENTAL_SCOPE_LENS 关闭语义
        LegacyScopeLensRenderer.captureOcular(100f, 100f, 50f)
        assertTrue("无配置时 capture 不入列表（镜头 pass 跳过）", LegacyScopeLensRenderer.debugOculars().isEmpty())
        LegacyScopeLensRenderer.beginFrame()
    }
}

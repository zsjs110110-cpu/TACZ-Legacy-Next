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
        LegacyScopeLensRenderer.captureOcular(1, 40f, 181f, 160f, 299f, true)
        LegacyScopeLensRenderer.captureOcular(3, 470f, 210f, 530f, 270f, false)
        val oculars = LegacyScopeLensRenderer.debugOculars()
        assertEquals(listOf(1, 3), oculars.map { it.stencilId })
        assertEquals(181f, oculars[0].top, 0f)
        assertEquals(299f, oculars[0].bottom, 0f)
        assertTrue(oculars[0].exactBounds)
        assertFalse(oculars[1].exactBounds)
        LegacyScopeLensRenderer.endAttachmentRender()
        LegacyScopeLensRenderer.beginFrame()
    }

    @Test
    fun `beginFrame clears the ocular list`() {
        LegacyScopeLensRenderer.beginFrame()
        LegacyScopeLensRenderer.beginAttachmentRender(null, config())
        LegacyScopeLensRenderer.captureOcular(1, 150f, 150f, 250f, 250f, true)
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
        LegacyScopeLensRenderer.captureOcular(1, Float.NaN, 50f, 150f, 150f, true)
        LegacyScopeLensRenderer.captureOcular(1, 50f, Float.POSITIVE_INFINITY, 150f, 150f, true)
        LegacyScopeLensRenderer.captureOcular(1, 50f, 50f, 50f, 150f, true)
        LegacyScopeLensRenderer.captureOcular(128, 50f, 50f, 150f, 150f, true)
        assertTrue(LegacyScopeLensRenderer.debugOculars().isEmpty())
        assertFalse(LegacyScopeLensRenderer.debugHasCapture())
        LegacyScopeLensRenderer.endAttachmentRender()
        LegacyScopeLensRenderer.beginFrame()
    }

    @Test
    fun `capture without lens config is a no-op`() {
        LegacyScopeLensRenderer.beginFrame()
        // 未 beginAttachmentRender（lensConfig=null）：上游 EXPERIMENTAL_SCOPE_LENS 关闭语义
        LegacyScopeLensRenderer.captureOcular(1, 50f, 50f, 150f, 150f, true)
        assertTrue("无配置时 capture 不入列表（镜头 pass 跳过）", LegacyScopeLensRenderer.debugOculars().isEmpty())
        LegacyScopeLensRenderer.beginFrame()
    }
}

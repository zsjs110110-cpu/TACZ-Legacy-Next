package com.tacz.legacy.client.renderer.scope

import net.minecraftforge.client.event.RenderGameOverlayEvent
import net.minecraftforge.client.event.RenderWorldLastEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * 审计 §20：S4.1 镜头 pass 曾漏 @SubscribeEvent（注册上总线但永不回调=死代码）。
 * 反射护栏：Forge 事件总线只认注解，漏写即整 pass 静默失效，编译期无信号。
 * B2 v10：消费点恢复 Pre(ALL)（v1 已验证完美），护栏随迁。
 */
class ScopeLensSubscriptionTest {

    @Test
    fun `lens pass handler carries SubscribeEvent annotation`() {
        val method = LegacyScopeLensRenderer::class.java.methods.first {
            it.name == "onRenderGameOverlayPre" && it.parameterTypes.contentEquals(arrayOf(RenderGameOverlayEvent.Pre::class.java))
        }
        assertNotNull("onRenderGameOverlayPre must be @SubscribeEvent or the lens pass never runs", method.getAnnotation(SubscribeEvent::class.java))
    }

    @Test
    fun `thermal capture subscribes to the last world render before hand depth clear`() {
        val method = ScopeThermalMask::class.java.getMethod("onRenderWorldLast", RenderWorldLastEvent::class.java)
        assertNotNull(method.getAnnotation(SubscribeEvent::class.java))
    }
}

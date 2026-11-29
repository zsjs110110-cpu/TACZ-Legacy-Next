package com.tacz.legacy.client.renderer.vbo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CL22 审计：client array 部分 enable/disable 失败的故障注入。
 * 不依赖 GL 上下文，用 [ClientArrayOps] 假实现模拟驱动异常。
 */
class ClientArrayStateTest {
    private class FakeOps(
        private val failEnableAt: Int = -1,
        private val failDisableAt: Int = -1,
    ) : ClientArrayOps {
        val enabled = mutableListOf<Int>()
        val disabled = mutableListOf<Int>()
        private var enableCalls = 0
        private var disableCalls = 0

        override fun enable(state: Int) {
            if (enableCalls++ == failEnableAt) {
                throw IllegalStateException("injected enable failure #$state")
            }
            enabled += state
        }

        override fun disable(state: Int) {
            if (disableCalls++ == failDisableAt) {
                throw IllegalStateException("injected disable failure #$state")
            }
            disabled += state
        }
    }

    @Test
    fun `partial enable failure keeps earlier states recoverable`() {
        val ops = FakeOps(failEnableAt = 1)
        val state = ClientArrayState(ops)
        var thrown = false
        try {
            state.enableAll(1, 2, 3)
        } catch (_: IllegalStateException) {
            thrown = true
        }
        assertTrue("中间 enable 应抛出注入异常", thrown)
        // 第一个已成功启用，必须仍被跟踪
        assertEquals(listOf(1), state.enabledStates())

        state.disableAll()
        assertEquals("已启用项必须被关闭", listOf(1), ops.disabled)
        assertTrue(state.enabledStates().isEmpty())
    }

    @Test
    fun `single disable failure does not skip remaining states`() {
        val ops = FakeOps(failDisableAt = 0) // 逆序关闭：先 3（失败），再 2、1
        val state = ClientArrayState(ops)
        state.enableAll(1, 2, 3)
        state.disableAll()

        // 3 的关闭失败被吞掉，但 2、1 仍必须关闭
        assertEquals(listOf(2, 1), ops.disabled)
        assertTrue(state.enabledStates().isEmpty())
    }

    @Test
    fun `normal path disables all states in reverse order`() {
        val ops = FakeOps()
        val state = ClientArrayState(ops)
        state.enableAll(1, 2, 3)
        assertEquals(listOf(1, 2, 3), ops.enabled)
        state.disableAll()
        assertEquals(listOf(3, 2, 1), ops.disabled)
    }
}

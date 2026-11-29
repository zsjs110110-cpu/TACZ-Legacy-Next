package com.tacz.legacy.client.input

import com.tacz.legacy.client.gameplay.AimInputEdge
import com.tacz.legacy.client.gameplay.aimAtControlEdge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AimControlEdgeTest {
    @Test
    fun `later mouse release does not change action of earlier V press`() {
        val sameTick = listOf(AimInputEdge(30, false), AimInputEdge(10, true))
        assertTrue(aimAtControlEdge(false, 20, sameTick, hold = true))
        assertFalse(aimAtControlEdge(false, 40, sameTick, hold = true))
    }

    @Test
    fun `toggle aim acts only on press edges that precede V`() {
        val sameTick = listOf(AimInputEdge(10, true), AimInputEdge(20, false), AimInputEdge(30, true))
        assertTrue(aimAtControlEdge(false, 25, sameTick, hold = false))
        assertFalse(aimAtControlEdge(false, 35, sameTick, hold = false))
    }
}

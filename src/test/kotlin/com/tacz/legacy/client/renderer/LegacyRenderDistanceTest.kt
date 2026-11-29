package com.tacz.legacy.client.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * S4.3 LOD 运行时切换：距离判定纯逻辑单测（GL 矩阵读取不可单测，语义由本测试锁定）。
 */
class LegacyRenderDistanceTest {

    @Test
    fun `model view matrix buffer reads native byte order`() {
        val bufferField = LegacyRenderDistance::class.java.getDeclaredField("MATRIX_BUFFER")
        bufferField.isAccessible = true
        val buffer = bufferField.get(null) as FloatBuffer
        assertTrue(buffer.isDirect)
        assertEquals(ByteOrder.nativeOrder(), buffer.order())
    }

    @Test
    fun `zero or negative distance always uses lod path`() {
        assertFalse(LegacyRenderDistance.isHighPolyDistance(0, 0.0))
        assertFalse(LegacyRenderDistance.isHighPolyDistance(0, 1.0))
        assertFalse(LegacyRenderDistance.isHighPolyDistance(-5, 10000.0))
    }

    @Test
    fun `translation inside distance squared renders high poly`() {
        assertTrue(LegacyRenderDistance.isHighPolyDistance(64, 63.0 * 63.0))
        assertTrue(LegacyRenderDistance.isHighPolyDistance(10, 0.0))
    }

    @Test
    fun `translation at or beyond distance squared uses lod`() {
        // 上游语义：viewDistance < distance * distance（严格小于），等于边界走 LOD
        assertFalse(LegacyRenderDistance.isHighPolyDistance(64, 64.0 * 64.0))
        assertFalse(LegacyRenderDistance.isHighPolyDistance(64, 64.0 * 64.0 + 0.5))
    }

    @Test
    fun `large distances do not overflow to double precision errors`() {
        val big = Int.MAX_VALUE // 2,147,483,647
        val dSq = big.toDouble() * big.toDouble() // ≈4.61e18
        assertTrue(LegacyRenderDistance.isHighPolyDistance(big, dSq - 1.0e6))
        assertFalse(LegacyRenderDistance.isHighPolyDistance(big, dSq))
        assertFalse(LegacyRenderDistance.isHighPolyDistance(big, dSq * 4.0))
    }
}

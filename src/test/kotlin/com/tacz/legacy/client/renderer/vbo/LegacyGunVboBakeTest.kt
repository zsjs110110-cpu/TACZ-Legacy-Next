package com.tacz.legacy.client.renderer.vbo

import com.tacz.legacy.client.model.bedrock.BedrockCubeBox
import com.tacz.legacy.client.model.bedrock.BedrockCubePerFace
import net.minecraft.client.renderer.BufferBuilder
import net.minecraft.client.renderer.vertex.DefaultVertexFormats
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.FloatBuffer

/**
 * S4.2 VBO 烘焙顶点与即时模式顶点必须逐位一致（BedrockCube.bake 与 compile 平行实现）。
 * BufferBuilder 的读写是纯 CPU 路径（GL 只在 draw 时触碰），无需 GL 环境即可锁定布局。
 */
class LegacyGunVboBakeTest {

    private fun bakeToFloatArray(cube: com.tacz.legacy.client.model.bedrock.BedrockCube): FloatArray {
        var count = 0
        for (polygon in cube.polygons) {
            count += polygon.vertices.size
        }
        val buffer = FloatBuffer.allocate(count * 8)
        cube.bake(buffer)
        buffer.flip()
        val out = FloatArray(buffer.remaining())
        buffer.get(out)
        return out
    }

    /**
     * 用独立 BufferBuilder 收集 compile() 顶点（begin 不 draw），再按 1.12.2
     * POSITION_TEX_NORMAL 的实际内部布局读出：pos 3f + uv 2f + normal **packed int**
     * （3 字节 127 量化 + 高位 0xFF，BufferBuilder.normal 的编码），解包后与 bake 对比。
     * bake 输出的是自己的 32 字节布局（pos/uv/normal 全 float）——VBO 渲染指针按该布局声明，
     * 与 BufferBuilder 内部布局无关；本测试锁的是"顶点序列语义一致"。
     */
    private fun compileToFloatArray(cube: com.tacz.legacy.client.model.bedrock.BedrockCube): FloatArray {
        val builder = BufferBuilder(1024)
        builder.begin(org.lwjgl.opengl.GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_NORMAL)
        cube.compile(builder)
        val vertexCount = cube.polygons.sumOf { it.vertices.size }
        val bytes: ByteBuffer = builder.byteBuffer
        val out = FloatArray(vertexCount * 8)
        for (v in 0 until vertexCount) {
            val base = v * 24
            for (i in 0 until 5) {
                out[v * 8 + i] = bytes.getFloat(base + i * 4)
            }
            val packed = bytes.getInt(base + 20)
            out[v * 8 + 5] = ((packed) and 0xFF).toByte() / 127f
            out[v * 8 + 6] = ((packed shr 8) and 0xFF).toByte() / 127f
            out[v * 8 + 7] = ((packed shr 16) and 0xFF).toByte() / 127f
        }
        return out
    }

    @Test
    fun `box cube bake matches immediate compile vertices`() {
        val cube = BedrockCubeBox(0f, 0f, 0f, 0f, 0f, 4f, 4f, 4f, 0f, false, 64f, 64f)
        val baked = bakeToFloatArray(cube)
        val compiled = compileToFloatArray(cube)
        assertEquals(6 * 4 * 8, baked.size)
        assertArrayEquals(compiled, baked, 0.0f)
    }

    @Test
    fun `box cube mirrored bake matches compile`() {
        val cube = BedrockCubeBox(8f, 8f, -2f, 0f, 0f, 6f, 3f, 5f, 0.25f, true, 128f, 64f)
        val baked = bakeToFloatArray(cube)
        val compiled = compileToFloatArray(cube)
        assertArrayEquals(compiled, baked, 0.0f)
    }

    @Test
    fun `per face cube bake matches immediate compile vertices`() {
        // per-face 布局（singleSouthFace：只有南面有 UV，其余 EMPTY 顶点全 0——仍吐满 24 顶点）
        val faces = com.tacz.legacy.client.resource.pojo.model.FaceUVsItem.singleSouthFace()
        val cube = BedrockCubePerFace(0f, 0f, 0f, 4f, 4f, 4f, 0f, 64f, 64f, faces)
        val baked = bakeToFloatArray(cube)
        val compiled = compileToFloatArray(cube)
        assertEquals(6 * 4 * 8, baked.size)
        assertArrayEquals(compiled, baked, 0.0f)
    }

    @Test
    fun `box layout positions are scaled to sixteenths`() {
        // 4x4x4 盒子的 bake 顶点应该是 [-delta..4+delta]/16 范围，首顶点校验布局顺序：pos(3) uv(2) normal(3)
        val cube = BedrockCubeBox(0f, 0f, 0f, 0f, 0f, 4f, 4f, 4f, 0f, false, 64f, 64f)
        val baked = bakeToFloatArray(cube)
        // 第一顶点：polygons[0]=EAST 面第一个（vertex6: xEnd, y, zEnd）
        assertEquals(4f / 16f, baked[0], 1e-6f)
        assertEquals(0f / 16f, baked[1], 1e-6f)
        assertEquals(4f / 16f, baked[2], 1e-6f)
        // normal 分量：EAST 面 = (1,0,0)
        assertEquals(1f, baked[5], 1e-6f)
        assertEquals(0f, baked[6], 1e-6f)
        assertEquals(0f, baked[7], 1e-6f)
    }
    private fun assertArrayEquals(expected: FloatArray, actual: FloatArray, delta: Float) {
        assertEquals(expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals("vertex float #$i", expected[i], actual[i], delta)
        }
    }
}

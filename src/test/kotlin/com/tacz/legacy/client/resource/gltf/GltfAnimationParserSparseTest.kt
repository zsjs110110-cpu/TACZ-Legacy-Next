package com.tacz.legacy.client.resource.gltf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

/**
 * GLTF-01/GLTF-02：sparse accessor 覆盖与边界校验（上游 AccessorSparseUtils 等价）。
 */
class GltfAnimationParserSparseTest {

    private fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun floats(vararg values: Float): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    private fun u16(vararg values: Int): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { buffer.putShort(it.toShort()) }
        return buffer.array()
    }

    @Test
    fun `sparse overrides base animation accessors`() {
        // buffer 0：输入 base [0,1]，输出 base (0,0,0)/(1,1,1)
        val inputBase = floats(0f, 1f)
        val outputBase = floats(0f, 0f, 0f, 1f, 1f, 1f)
        // 稀疏：输入 index=1 → 0.5；输出 index=0 → (2,3,4)
        val inputIndices = u16(1)
        val inputValues = floats(0.5f)
        val outputIndices = u16(0)
        val outputValues = floats(2f, 3f, 4f)
        val all = inputBase + outputBase + inputIndices + inputValues + outputIndices + outputValues
        val b64 = base64(all)

        val inputBaseOff = 0
        val outputBaseOff = inputBase.size
        val inputIdxOff = outputBaseOff + outputBase.size
        val inputValOff = inputIdxOff + inputIndices.size
        val outputIdxOff = inputValOff + inputValues.size
        val outputValOff = outputIdxOff + outputIndices.size

        val json = """
        {
          "nodes": [{"name": "bone"}],
          "buffers": [{"uri": "data:application/octet-stream;base64,$b64", "byteLength": ${all.size}}],
          "bufferViews": [
            {"buffer": 0, "byteOffset": $inputBaseOff, "byteLength": ${inputBase.size}},
            {"buffer": 0, "byteOffset": $outputBaseOff, "byteLength": ${outputBase.size}},
            {"buffer": 0, "byteOffset": $inputIdxOff, "byteLength": ${inputIndices.size}},
            {"buffer": 0, "byteOffset": $inputValOff, "byteLength": ${inputValues.size}},
            {"buffer": 0, "byteOffset": $outputIdxOff, "byteLength": ${outputIndices.size}},
            {"buffer": 0, "byteOffset": $outputValOff, "byteLength": ${outputValues.size}}
          ],
          "accessors": [
            {"bufferView": 0, "componentType": 5126, "count": 2, "type": "SCALAR",
             "sparse": {"count": 1, "indices": {"bufferView": 2, "componentType": 5123},
                        "values": {"bufferView": 3}}},
            {"bufferView": 1, "componentType": 5126, "count": 2, "type": "VEC3",
             "sparse": {"count": 1, "indices": {"bufferView": 4, "componentType": 5123},
                        "values": {"bufferView": 5}}}
          ],
          "animations": [{
            "name": "sparse_anim",
            "samplers": [{"input": 0, "output": 1, "interpolation": "LINEAR"}],
            "channels": [{"sampler": 0, "target": {"node": 0, "path": "translation"}}]
          }]
        }
        """.trimIndent()

        val data = GltfAnimationParser.parse(json, null)
        val channel = data.animations[0].channels[0]
        assertArrayEquals(floatArrayOf(0f, 0.5f), channel.keyframeTimeS, 1.0e-6f)
        assertEquals(2, channel.values.size)
        assertArrayEquals(floatArrayOf(2f, 3f, 4f), channel.values[0], 1.0e-6f)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f), channel.values[1], 1.0e-6f)
    }

    @Test
    fun `sparse index out of range is rejected`() {
        val base = floats(0f, 1f)
        val indices = u16(7)
        val values = floats(0.5f)
        val all = base + indices + values
        val json = """
        {
          "nodes": [{"name": "bone"}],
          "buffers": [{"uri": "data:application/octet-stream;base64,${base64(all)}", "byteLength": ${all.size}}],
          "bufferViews": [
            {"buffer": 0, "byteOffset": 0, "byteLength": ${base.size}},
            {"buffer": 0, "byteOffset": ${base.size}, "byteLength": ${indices.size}},
            {"buffer": 0, "byteOffset": ${base.size + indices.size}, "byteLength": ${values.size}}
          ],
          "accessors": [
            {"bufferView": 0, "componentType": 5126, "count": 2, "type": "SCALAR",
             "sparse": {"count": 1, "indices": {"bufferView": 1, "componentType": 5123},
                        "values": {"bufferView": 2}}}
          ],
          "animations": [{
            "samplers": [{"input": 0, "output": 0, "interpolation": "LINEAR"}],
            "channels": [{"sampler": 0, "target": {"node": 0, "path": "translation"}}]
          }]
        }
        """.trimIndent()
        assertThrows { GltfAnimationParser.parse(json, null) }
    }

    @Test
    fun `accessor past bufferView byteLength is rejected`() {
        val base = floats(0f, 1f, 2f, 3f)
        val json = """
        {
          "nodes": [{"name": "bone"}],
          "buffers": [{"uri": "data:application/octet-stream;base64,${base64(base)}", "byteLength": ${base.size}}],
          "bufferViews": [{"buffer": 0, "byteOffset": 0, "byteLength": 8}],
          "accessors": [{"bufferView": 0, "componentType": 5126, "count": 4, "type": "SCALAR"}],
          "animations": [{
            "samplers": [{"input": 0, "output": 0, "interpolation": "LINEAR"}],
            "channels": [{"sampler": 0, "target": {"node": 0, "path": "translation"}}]
          }]
        }
        """.trimIndent()
        assertThrows { GltfAnimationParser.parse(json, null) }
    }

    private fun assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (expected: IllegalArgumentException) {
            return
        }
        throw AssertionError("expected IllegalArgumentException")
    }
}

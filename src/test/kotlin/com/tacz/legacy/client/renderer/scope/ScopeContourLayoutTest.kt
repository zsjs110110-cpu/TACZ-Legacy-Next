package com.tacz.legacy.client.renderer.scope

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.floor

/** CPU oracle tests. These do NOT claim to execute GLSL or validate GL state restoration. */
class ScopeContourLayoutTest {
    @Test fun `small cropped rect is not upscaled and preserves offset`() {
        val p = ScopeContourLayout.create(1920, 1080, 400, 200, 250, 177)!!
        assertEquals(250, p.mapWidth); assertEquals(177, p.mapHeight)
        assertEquals(400, p.x); assertEquals(200, p.y)
        assertEquals(1f, p.pixelScaleX, 0f); assertEquals(1f, p.pixelScaleY, 0f)
    }

    @Test fun `large nonsquare rect uses ceil and independent pixel scales`() {
        val p = ScopeContourLayout.create(1920, 1080, 50, 60, 1000, 333)!!
        assertEquals(512, p.mapWidth); assertEquals(171, p.mapHeight)
        assertEquals(1000f / 512, p.pixelScaleX, 0f)
        assertEquals(333f / 171, p.pixelScaleY, 0f)
        assertTrue(p.pixelScaleX != p.pixelScaleY)
    }

    @Test fun `map sizing handles extreme ratios without overflow`() {
        val p = ScopeContourLayout.create(Int.MAX_VALUE, 1, 0, 0, Int.MAX_VALUE, 1)!!
        assertEquals(512, p.mapWidth); assertEquals(1, p.mapHeight)
        val q = ScopeContourLayout.create(513, 512, 0, 0, 513, 512)!!
        assertEquals(512, q.mapWidth); assertEquals(512, q.mapHeight)
    }

    @Test fun `invalid or overflowing rects fail closed`() {
        assertNull(ScopeContourLayout.create(0, 100, 0, 0, 1, 1))
        assertNull(ScopeContourLayout.create(100, 100, -1, 0, 1, 1))
        assertNull(ScopeContourLayout.create(100, 100, 0, 0, 0, 1))
        assertNull(ScopeContourLayout.create(100, 100, 99, 0, 2, 1))
        assertNull(ScopeContourLayout.create(Int.MAX_VALUE, 100, Int.MAX_VALUE, 0, 2, 1))
    }

    @Test fun `jfa schedule includes refine for powers nonpowers and singleton`() {
        assertArrayEquals(intArrayOf(1), ScopeContourLayout.jumpSchedule(1))
        assertArrayEquals(intArrayOf(1, 1), ScopeContourLayout.jumpSchedule(2))
        assertArrayEquals(intArrayOf(2, 1, 1), ScopeContourLayout.jumpSchedule(3))
        assertArrayEquals(intArrayOf(256, 128, 64, 32, 16, 8, 4, 2, 1, 1), ScopeContourLayout.jumpSchedule(512))
        for (side in 1..512) {
            val steps = ScopeContourLayout.jumpSchedule(side)
            assertEquals(1, steps.last())
            if (side > 1) assertEquals(1, steps[steps.lastIndex - 1])
            for (i in 1 until steps.lastIndex) assertEquals(steps[i - 1] / 2, steps[i])
        }
    }

    @Test fun `packed rgba8 uses plus one and survives 255 carry and normalized rounding`() {
        assertEquals(null, decode(0))
        for (x in 0..511) {
            val y = 511 - x
            val packed = encode(x, y)
            val bytes = intArrayOf((packed ushr 24) and 255, (packed ushr 16) and 255, (packed ushr 8) and 255, packed and 255)
            val readback = bytes.map { floor((it / 255f) * 255f + 0.5f).toInt() }
            val roundTrip = (readback[0] shl 24) or (readback[1] shl 16) or (readback[2] shl 8) or readback[3]
            assertEquals(Seed(x, y), decode(roundTrip))
        }
        assertEquals(0x00010001, encode(0, 0))
        assertEquals(0x01000100, encode(255, 255))
        assertEquals(0x02000200, encode(511, 511))
    }

    @Test fun `map cells address fixed512 storage rather than viewport size`() {
        val p = ScopeContourLayout.create(640, 480, 25, 40, 80, 30)!!
        val storageU = (79 + 0.5) / ScopeContourLayout.STORAGE_SIZE
        assertEquals(79, floor(storageU * 512).toInt())
        assertTrue(abs(storageU - (79 + 0.5) / p.mapWidth) > 0.1)
        // Tie the oracle to the actual GLSL sampling contract, without creating a GL context.
        val field = ScopeApertureDistance::class.java.getDeclaredField("FLOOD")
        field.isAccessible = true
        assertTrue((field.get(null) as String).contains("(neighbour + 0.5) / 512.0"))
    }

    @Test fun `source and exterior centers honor crop offset and anisotropic cells`() {
        val p = ScopeContourLayout.create(1920, 1080, 50, 60, 1000, 333)!!
        val x = 123; val y = 100
        val sourceX = p.x + (x + 0.5) * p.width / p.mapWidth
        val sourceY = p.y + (y + 0.5) * p.height / p.mapHeight
        assertTrue(sourceX >= p.x && sourceX < p.x + p.width)
        assertTrue(sourceY >= p.y && sourceY < p.y + p.height)
        assertEquals(x, floor((sourceX - p.x) / (p.width.toDouble() / p.mapWidth)).toInt())
        assertEquals(y, floor((sourceY - p.y) / (p.height.toDouble() / p.mapHeight)).toInt())
    }

    @Test fun `anisotropic metric can select a different nearest seed than grid distance`() {
        val a = Seed(2, 0); val b = Seed(0, 3)
        assertTrue(distance(a, 0, 0, 1.0, 1.0) < distance(b, 0, 0, 1.0, 1.0))
        assertTrue(distance(a, 0, 0, 2.0, 1.0) > distance(b, 0, 0, 2.0, 1.0))
    }

    @Test fun `cpu jfa plus one agrees with brute force for rectangular ocular fixture`() {
        val p = ScopeContourLayout.create(64, 16, 0, 0, 32, 16)!!
        val w = p.mapWidth; val h = p.mapHeight
        val seeds = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            if (x < 4 || x > 26 || y < 3 || y > 12) encode(x, y) else 0
        }
        // Nonuniform physical scale validates the metric, not merely a square-grid result.
        val actual = flood(seeds, w, h, p.jumps, 2.0, 1.0)
        val exterior = seeds.map { decode(it) }.filterNotNull()
        for (i in actual.indices) {
            val nearest = decode(actual[i])!!
            val expected = exterior.map { distance(it, i % w, i / w, 2.0, 1.0) }.minOrNull()!!
            assertEquals("pixel $i", expected, distance(nearest, i % w, i / w, 2.0, 1.0), 0.0)
        }
    }

    @Test fun `all interior has no invented exterior and all exterior retains zero distance`() {
        val steps = ScopeContourLayout.jumpSchedule(4)
        assertArrayEquals(IntArray(16), flood(IntArray(16), 4, 4, steps, 1.0, 1.0))
        val exterior = IntArray(16) { encode(it % 4, it / 4) }
        assertArrayEquals(exterior, flood(exterior, 4, 4, steps, 1.0, 1.0))
    }

    private data class Seed(val x: Int, val y: Int)
    // Independent integer CPU oracle for the shader's floating-point byte packing.
    private fun encode(x: Int, y: Int): Int = (((x + 1) ushr 8) shl 24) or (((x + 1) and 255) shl 16) or
        (((y + 1) ushr 8) shl 8) or ((y + 1) and 255)
    private fun decode(value: Int): Seed? {
        val x = ((value ushr 16) and 65535) - 1
        val y = (value and 65535) - 1
        return if (x < 0) null else Seed(x, y)
    }
    private fun distance(s: Seed, x: Int, y: Int, sx: Double, sy: Double): Double {
        val dx = (s.x - x) * sx; val dy = (s.y - y) * sy
        return dx * dx + dy * dy
    }
    private fun flood(input: IntArray, w: Int, h: Int, steps: IntArray, sx: Double, sy: Double): IntArray {
        var source = input.copyOf()
        for (step in steps) {
            val next = IntArray(source.size)
            for (y in 0 until h) for (x in 0 until w) {
                var best = Double.POSITIVE_INFINITY
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx * step; val ny = y + dy * step
                    if (nx !in 0 until w || ny !in 0 until h) continue
                    val encoded = source[ny * w + nx]
                    val seed = decode(encoded) ?: continue
                    val d = distance(seed, x, y, sx, sy)
                    if (d < best) { best = d; next[y * w + x] = encoded }
                }
            }
            source = next
        }
        return source
    }
}


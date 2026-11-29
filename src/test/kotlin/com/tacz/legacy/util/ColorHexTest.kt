package com.tacz.legacy.util

import org.junit.Assert.*
import org.junit.Test

class ColorHexTest {

    @Test
    fun `valid hex color parsed`() {
        assertEquals(0xFF0000, ColorHex.colorTextToRgbInt("#FF0000"))
        assertEquals(0x00FF00, ColorHex.colorTextToRgbInt("#00FF00"))
        assertEquals(0x0000FF, ColorHex.colorTextToRgbInt("#0000FF"))
        assertEquals(0xFFFFFF, ColorHex.colorTextToRgbInt("#FFFFFF"))
        assertEquals(0x000000, ColorHex.colorTextToRgbInt("#000000"))
    }

    @Test
    fun `case insensitive parsing`() {
        assertEquals(0xABCDEF, ColorHex.colorTextToRgbInt("#abcdef"))
        assertEquals(0xABCDEF, ColorHex.colorTextToRgbInt("#ABCDEF"))
        assertEquals(0xABCDEF, ColorHex.colorTextToRgbInt("#AbCdEf"))
    }

    @Test
    fun `invalid color returns fallback`() {
        assertEquals(0xFFFFFF, ColorHex.colorTextToRgbInt(""))
        assertEquals(0xFFFFFF, ColorHex.colorTextToRgbInt("FF0000"))
        assertEquals(0xFFFFFF, ColorHex.colorTextToRgbInt("#GG0000"))
        assertEquals(0xFFFFFF, ColorHex.colorTextToRgbInt("#FF00"))
        assertEquals(0xFFFFFF, ColorHex.colorTextToRgbInt("#FF000000"))
    }

    @Test
    fun `lens tint interpolates from white by strength`() {
        // OPT05：strength=0 → 白（无染色）；1 → 完整 tint；0.2 → 上游 1+(c-1)*0.2
        assertEquals(1.0f, ColorHex.lensTint("#FF8000", 0.0f)[0], 1.0e-6f)
        assertEquals(1.0f, ColorHex.lensTint("#FF8000", 0.0f)[1], 1.0e-6f)
        val full = ColorHex.lensTint("#FF8000", 1.0f)
        assertEquals(1.0f, full[0], 1.0e-6f)
        assertEquals(128f / 255f, full[1], 1.0e-6f)
        assertEquals(0.0f, full[2], 1.0e-6f)
        val mild = ColorHex.lensTint("#FF8000", 0.2f)
        assertEquals(1.0f, mild[0], 1.0e-6f)
        assertEquals(1.0f + (128f / 255f - 1.0f) * 0.2f, mild[1], 1.0e-6f)
        assertEquals(0.8f, mild[2], 1.0e-6f)
    }

    @Test
    fun `lens tint treats invalid color or strength as neutral`() {
        assertEquals(1.0f, ColorHex.lensTint("not-a-color", 1.0f)[0], 1.0e-6f)
        assertEquals(1.0f, ColorHex.lensTint("#FF0000", Float.NaN)[0], 1.0e-6f)
        assertEquals(1.0f, ColorHex.lensTint("#FF0000", 9.0f)[0], 1.0e-6f)
    }
}

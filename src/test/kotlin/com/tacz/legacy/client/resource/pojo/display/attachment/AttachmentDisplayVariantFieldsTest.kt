package com.tacz.legacy.client.resource.pojo.display.attachment

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RES-03：AttachmentDisplay 的变体字段（mode/mount_offset）解析。
 * 纯 Gson 解析，无 MC/LWJGL 依赖（mount_offset 用 float[] 正是为此）。
 */
class AttachmentDisplayVariantFieldsTest {

    private val gson = Gson()

    @Test
    fun `mode defaults to replace when absent`() {
        val display = gson.fromJson("{}", AttachmentDisplay::class.java)
        assertEquals("replace", display.variantMode)
    }

    @Test
    fun `mode overlay parses and replaceMode stays in sync`() {
        val display = gson.fromJson("""{"mode": "overlay"}""", AttachmentDisplay::class.java)
        assertEquals("overlay", display.variantMode)
    }

    @Test
    fun `mode replace parses explicitly`() {
        val display = gson.fromJson("""{"mode": "replace"}""", AttachmentDisplay::class.java)
        assertEquals("replace", display.variantMode)
    }

    @Test
    fun `mount_offset parses as xyz array`() {
        val display = gson.fromJson("""{"mount_offset": [0.5, 1.0, -2.0]}""", AttachmentDisplay::class.java)
        val offset = display.mountOffset
        assertTrue(offset != null && offset.size == 3)
        assertEquals(0.5f, offset!![0], 1e-6f)
        assertEquals(1.0f, offset[1], 1e-6f)
        assertEquals(-2.0f, offset[2], 1e-6f)
    }

    @Test
    fun `mount_offset absent stays null`() {
        val display = gson.fromJson("{}", AttachmentDisplay::class.java)
        assertNull(display.mountOffset)
    }

    @Test
    fun `mode getter never returns null even for explicit json null`() {
        val display = gson.fromJson("""{"mode": null}""", AttachmentDisplay::class.java)
        assertEquals("replace", display.variantMode)
        assertFalse(display.variantMode.equals("overlay", ignoreCase = true))
    }
}

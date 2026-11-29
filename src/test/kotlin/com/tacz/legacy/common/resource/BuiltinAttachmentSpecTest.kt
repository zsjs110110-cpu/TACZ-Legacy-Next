package com.tacz.legacy.common.resource

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

/**
 * DATA-13: builtin_attachments serializer parity with upstream BuiltInAttachmentSerializer.
 * Covers string / array / object forms and the independent default_attached,
 * display_attachment and show_icon fields.
 */
class BuiltinAttachmentSpecTest {
    private fun parse(json: String) = TACZGunPackPresentation.parseBuiltinAttachmentSpec(JsonParser().parse(json))

    @Test
    fun `string form is a display attachment without icon`() {
        val spec = parse("\"tacz:scope_aug_default\"")
        assertNotNull(spec)
        assertEquals(listOf("tacz:scope_aug_default"), spec!!.attachments.map { it.toString() })
        assertEquals("tacz:scope_aug_default", spec.displayAttachment?.toString())
        assertNull(spec.defaultAttachment)
        assertFalse(spec.showIcon)
    }

    @Test
    fun `array form is a candidate list`() {
        val spec = parse("[\"tacz:a\", \"tacz:b\"]")
        assertNotNull(spec)
        assertEquals(listOf("tacz:a", "tacz:b"), spec!!.attachments.map { it.toString() })
        assertNull(spec.displayAttachment)
        assertNull(spec.defaultAttachment)
        assertTrue(spec.showIcon)
    }

    @Test
    fun `object form keeps default display and icon independent`() {
        val spec = parse(
            """{
                "attachments": ["tacz:a", "tacz:b"],
                "default_attached": "tacz:b",
                "display_attachment": "tacz:a",
                "show_icon": false
            }"""
        )
        assertNotNull(spec)
        assertEquals(listOf("tacz:a", "tacz:b"), spec!!.attachments.map { it.toString() })
        assertEquals("tacz:b", spec.defaultAttachment?.toString())
        assertEquals("tacz:a", spec.displayAttachment?.toString())
        assertFalse(spec.showIcon)
    }

    @Test
    fun `object form accepts legacy default key and defaults show icon true`() {
        val spec = parse("""{"default": "tacz:stock"}""")
        assertNotNull(spec)
        assertEquals("tacz:stock", spec!!.defaultAttachment?.toString())
        assertEquals(listOf("tacz:stock"), spec.attachments.map { it.toString() })
        assertTrue(spec.showIcon)
        assertNull(spec.displayAttachment)
    }

    @Test
    fun `malformed attachments type is rejected`() {
        assertNull(parse("""{"attachments": 42}"""))
        assertNull(parse("42"))
        assertNull(parse("null"))
    }
}

package com.tacz.legacy.api.modifier

import net.minecraft.util.text.TextComponentString
import org.junit.Assert.assertEquals
import org.junit.Test

/** API-03: getComponents must expose the live mutable list (upstream JsonProperty). */
class ModifierComponentListTest {
    @Test
    fun `getComponents returns the live list`() {
        val property = object : JsonProperty<String>("value") {
            override fun initComponents() = Unit
        }
        property.getComponents().add(TextComponentString("extra"))
        assertEquals(1, property.getComponents().size)
        assertEquals("extra", property.getComponents()[0].unformattedText)
    }
}

package com.tacz.legacy.common.config

import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyConfigParsingTest {
    @Test
    fun `head shot config parser keeps valid bounding boxes`() {
        HeadShotAabbConfigRead.reload(
            listOf(
                "tacz:test_target [0, 1, 2, 3, 4, 5]",
                "broken entry",
            )
        )

        val parsed = HeadShotAabbConfigRead.getAabb(ResourceLocation("tacz", "test_target"))
        assertNotNull(parsed)
        assertEquals(0.0, parsed!!.minX, 0.0001)
        assertEquals(4.0, parsed.maxY, 0.0001)
        assertEquals(5.0, parsed.maxZ, 0.0001)
    }

    @Test
    fun `interact key config trims blanks and blacklist wins`() {
        InteractKeyConfigRead.reload(
            blockWhitelist = listOf(" tacz:target ", ""),
            entityWhitelist = listOf("minecraft:armor_stand"),
            blockBlacklist = listOf("tacz:target"),
            entityBlacklist = emptyList(),
        )

        assertFalse(InteractKeyConfigRead.canInteractBlock(ResourceLocation("tacz", "target")))
        assertTrue(InteractKeyConfigRead.canInteractEntity(ResourceLocation("minecraft", "armor_stand")))
    }

    @Test
    fun `empty interact whitelist falls back to built-in tacz defaults`() {
        // GUI07：出厂/旧配置的空列表回退到上游 tag 的 tacz 条目默认集。
        val resolved = resolveInteractKeyWhitelistBlocks(emptyList())
        assertEquals(DEFAULT_INTERACT_KEY_WHITELIST_BLOCKS, resolved)
        assertEquals(11, resolved.size)
        assertTrue(resolved.contains("tacz:gun_smith_table"))
        assertTrue(resolved.contains("tacz:gun_display_case"))
        assertFalse(resolved.contains("tacz:target"))
        assertFalse(resolved.contains("minecraft:chest"))
    }

    @Test
    fun `configured interact whitelist overrides built-in defaults`() {
        val configured = listOf("tacz:statue")
        assertEquals(configured, resolveInteractKeyWhitelistBlocks(configured))
    }

    @Test
    fun `built-in defaults drive interact key read model`() {
        InteractKeyConfigRead.reload(
            blockWhitelist = resolveInteractKeyWhitelistBlocks(emptyList()),
            entityWhitelist = emptyList(),
            blockBlacklist = emptyList(),
            entityBlacklist = emptyList(),
        )
        assertTrue(InteractKeyConfigRead.canInteractBlock(ResourceLocation("tacz", "gun_smith_table")))
        assertTrue(InteractKeyConfigRead.canInteractBlock(ResourceLocation("tacz", "ammo_storage_diamond")))
        assertFalse(InteractKeyConfigRead.canInteractBlock(ResourceLocation("tacz", "target")))
    }
}

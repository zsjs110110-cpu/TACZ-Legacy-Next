package com.tacz.legacy.common.item

import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentIdFixTest {

    @Test
    fun `old silence ids migrate to silencer ids`() {
        val pairs = mapOf(
            "muzzle_silence_knight_qd" to "muzzle_silencer_knight_qd",
            "muzzle_silence_mirage" to "muzzle_silencer_mirage",
            "muzzle_silence_phantom_s1" to "muzzle_silencer_phantom_s1",
            "muzzle_silence_ptilopsis" to "muzzle_silencer_ptilopsis",
            "muzzle_silence_ursus" to "muzzle_silencer_ursus",
            "muzzle_silence_vulture" to "muzzle_silencer_vulture",
        )
        pairs.forEach { (old, new) ->
            assertEquals(
                ResourceLocation("tacz", new),
                AttachmentIdFix.updateAttachmentId(ResourceLocation("tacz", old)),
            )
        }
    }

    @Test
    fun `unknown and empty ids stay unchanged`() {
        val other = ResourceLocation("otherpack", "muzzle_custom")
        assertEquals(other, AttachmentIdFix.updateAttachmentId(other))
        assertEquals(
            com.tacz.legacy.api.DefaultAssets.EMPTY_ATTACHMENT_ID,
            AttachmentIdFix.updateAttachmentId(com.tacz.legacy.api.DefaultAssets.EMPTY_ATTACHMENT_ID),
        )
    }

    @Test
    fun `attachment item reads old tag as new id and writes normalized id`() {
        val item = AttachmentItem()
        val stack = ItemStack(item)
        val tag = stack.tagCompound ?: net.minecraft.nbt.NBTTagCompound().also { stack.tagCompound = it }
        tag.setString("AttachmentId", "tacz:muzzle_silence_mirage")
        assertEquals(ResourceLocation("tacz", "muzzle_silencer_mirage"), item.getAttachmentId(stack))
        // 显式写旧 ID 也应归一。
        item.setAttachmentId(stack, ResourceLocation("tacz", "muzzle_silence_vulture"))
        assertEquals("tacz:muzzle_silencer_vulture", item.getAttachmentId(stack).toString())
    }
}

package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.api.item.attachment.AttachmentType
import io.netty.buffer.Unpooled
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RES-03/G10：SetAttachmentVariant 消息线格式往返（nullable variantId 两态）。
 */
class SetAttachmentVariantMessageSerializationTest {

    private fun roundTrip(msg: ClientMessageSetAttachmentVariant): ClientMessageSetAttachmentVariant {
        val buf = Unpooled.buffer()
        msg.toBytes(buf)
        val decoded = ClientMessageSetAttachmentVariant()
        decoded.fromBytes(buf)
        return decoded
    }

    @Test
    fun `round-trips with variant id`() {
        val decoded = roundTrip(
            ClientMessageSetAttachmentVariant(3, AttachmentType.SCOPE, ResourceLocation("tacz", "deltapoint_rifle")),
        )
        assertEquals(3, decoded.gunSlotIndex)
        assertEquals(AttachmentType.SCOPE, decoded.attachmentType)
        assertEquals(ResourceLocation("tacz", "deltapoint_rifle"), decoded.variantId)
        assertTrue(decoded.hasVariantId)
    }

    @Test
    fun `round-trips null variant as clear request`() {
        val decoded = roundTrip(ClientMessageSetAttachmentVariant(0, AttachmentType.MUZZLE, null))
        assertEquals(0, decoded.gunSlotIndex)
        assertEquals(AttachmentType.MUZZLE, decoded.attachmentType)
        assertNull(decoded.variantId)
        assertEquals(false, decoded.hasVariantId)
    }

    @Test
    fun `invalid variant string on the wire degrades to null instead of throwing`() {
        val buf = Unpooled.buffer()
        buf.writeInt(1)
        buf.writeInt(AttachmentType.SCOPE.ordinal)
        buf.writeBoolean(true)
        net.minecraftforge.fml.common.network.ByteBufUtils.writeUTF8String(buf, "")
        val decoded = ClientMessageSetAttachmentVariant()
        decoded.fromBytes(buf)
        assertNull(decoded.variantId)
        assertEquals(1, decoded.gunSlotIndex)
        assertEquals(AttachmentType.SCOPE, decoded.attachmentType)
    }
}

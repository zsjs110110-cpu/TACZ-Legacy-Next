package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.common.network.GunPackSync
import io.netty.buffer.Unpooled
import net.minecraftforge.fml.common.network.ByteBufUtils
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * S8：快照序列化（serializeSnapshot/readSnapshot）与消息编解码的对称性与畸形输入防御。
 * 读侧语义对齐上游 readCache：包数/文件数/长度声明全部自证，重复路径、重复包与尾数据拒绝。
 */
class ServerMessageSyncGunPackSnapshotTest {

    private fun expectRejected(action: () -> Unit): Throwable {
        try {
            action()
        } catch (expected: Throwable) {
            return expected
        }
        fail("expected an exception")
        throw AssertionError("unreachable")
    }

    private fun samplePacks(): LinkedHashMap<String, Map<String, String>> {
        val packA = linkedMapOf(
            "data/tacz/guns/aa12.json" to """{"type":"aa12"}""",
            "assets/tacz/display/guns/aa12_display.json" to """{"animation":"tacz:aa12"}""",
            "assets/tacz/lang/zh_cn.lang" to "gun.aa12=AA12 霰弹枪\n枪械=测试中文内容",
        )
        val packB = linkedMapOf(
            "data/tacz/attachments/laser.json" to """{"type":"laser"}""",
        )
        return linkedMapOf("tacz_default_gun" to packA, "daffas_arsenal" to packB)
    }

    @Test
    fun `serialize and read snapshot round trip`() {
        val packs = samplePacks()
        val bytes = ServerMessageSyncGunPack.serializeSnapshot(packs)
        val restored = ServerMessageSyncGunPack.readSnapshot(bytes)
        assertEquals(packs, restored)
    }

    @Test
    fun `serialize allows large single file value`() {
        // 旧线格式的整包跳过判据（单文件 >1MB）已删除：序列化层对任意大文件透明。
        val bigText = "x".repeat(1024 * 1024 + 1234)
        val packs = linkedMapOf("big_pack" to linkedMapOf("data/tacz/big.txt" to bigText))
        val restored = ServerMessageSyncGunPack.readSnapshot(ServerMessageSyncGunPack.serializeSnapshot(packs))
        assertEquals(bigText, restored["big_pack"]!!["data/tacz/big.txt"])
    }

    @Test
    fun `duplicate resource path is rejected`() {
        val buf = Unpooled.buffer()
        try {
            ByteBufUtils.writeVarInt(buf, 1, 5)
            ByteBufUtils.writeUTF8String(buf, "pack")
            ByteBufUtils.writeVarInt(buf, 2, 5)
            repeat(2) {
                ByteBufUtils.writeUTF8String(buf, "data/same.json")
                ByteBufUtils.writeVarInt(buf, 2, 5)
                buf.writeBytes("{}".toByteArray(StandardCharsets.UTF_8))
            }
            val bytes = ByteArray(buf.readableBytes())
            buf.readBytes(bytes)
            val rejected = expectRejected { ServerMessageSyncGunPack.readSnapshot(bytes) }
            assertEquals(IOException::class.java, rejected.javaClass)
        } finally {
            buf.release()
        }
    }

    @Test
    fun `duplicate pack name is rejected`() {
        val buf = Unpooled.buffer()
        try {
            ByteBufUtils.writeVarInt(buf, 2, 5)
            repeat(2) {
                ByteBufUtils.writeUTF8String(buf, "pack")
                ByteBufUtils.writeVarInt(buf, 0, 5)
            }
            val bytes = ByteArray(buf.readableBytes())
            buf.readBytes(bytes)
            val rejected = expectRejected { ServerMessageSyncGunPack.readSnapshot(bytes) }
            assertEquals(IOException::class.java, rejected.javaClass)
        } finally {
            buf.release()
        }
    }

    @Test
    fun `file count above readable bytes is rejected`() {
        val buf = Unpooled.buffer()
        try {
            ByteBufUtils.writeVarInt(buf, 1, 5)
            ByteBufUtils.writeUTF8String(buf, "pack")
            // 声称 100 个文件，但剩余字节远不够
            ByteBufUtils.writeVarInt(buf, 100, 5)
            ByteBufUtils.writeUTF8String(buf, "a")
            val bytes = ByteArray(buf.readableBytes())
            buf.readBytes(bytes)
            val rejected = expectRejected { ServerMessageSyncGunPack.readSnapshot(bytes) }
            assertEquals(IOException::class.java, rejected.javaClass)
        } finally {
            buf.release()
        }
    }

    @Test
    fun `oversized value declaration is rejected`() {
        val buf = Unpooled.buffer()
        try {
            ByteBufUtils.writeVarInt(buf, 1, 5)
            ByteBufUtils.writeUTF8String(buf, "pack")
            ByteBufUtils.writeVarInt(buf, 1, 5)
            ByteBufUtils.writeUTF8String(buf, "data/x.json")
            // 声称 10 字节但实际无可读
            ByteBufUtils.writeVarInt(buf, 10, 5)
            val bytes = ByteArray(buf.readableBytes())
            buf.readBytes(bytes)
            val rejected = expectRejected { ServerMessageSyncGunPack.readSnapshot(bytes) }
            assertEquals(IOException::class.java, rejected.javaClass)
        } finally {
            buf.release()
        }
    }

    @Test
    fun `trailing data is rejected`() {
        val serialized = ServerMessageSyncGunPack.serializeSnapshot(samplePacks())
        val withTrailing = serialized + byteArrayOf(1)
        val rejected = expectRejected { ServerMessageSyncGunPack.readSnapshot(withTrailing) }
        assertEquals(IOException::class.java, rejected.javaClass)
    }

    @Test
    fun `packet encode and decode round trips a part`() {
        val payload = ByteArray(1024) { (it % 251).toByte() }
        val parts = GunPackSync.compressAndSplit(
            ServerMessageSyncGunPack.serializeSnapshot(
                linkedMapOf("p" to linkedMapOf("k" to String(payload, StandardCharsets.ISO_8859_1))),
            ),
        )
        val message = ServerMessageSyncGunPack(parts[0])
        val buf = Unpooled.buffer()
        try {
            message.toBytes(buf)
            val decoded = ServerMessageSyncGunPack()
            decoded.fromBytes(buf)
            val original = message.part!!
            val restored = decoded.part!!
            assertEquals(original.transferId, restored.transferId)
            assertEquals(original.index, restored.index)
            assertEquals(original.compressedSize, restored.compressedSize)
            assertEquals(original.uncompressedSize, restored.uncompressedSize)
            assertArrayEquals(original.data, restored.data)
        } finally {
            buf.release()
        }
    }

    @Test
    fun `createMessages parts share one transfer id`() {
        val packs = samplePacks()
        val messages = ServerMessageSyncGunPack.createMessages(packs)
        assertTrue("expected at least one message", messages.isNotEmpty())
        assertEquals(messages[0].part!!.transferId, messages[messages.size - 1].part!!.transferId)
    }
}

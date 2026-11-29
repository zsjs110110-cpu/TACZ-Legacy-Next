package com.tacz.legacy.common.network

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.Random
import java.util.UUID

/**
 * S8：GunPackSync 压缩分片协议单元测试（移植上游语义：GZIP 整快照、256KB 字节级分片、
 * 单快照接收、乱序清空、解压防炸弹、构造校验）。
 */
class GunPackSyncTest {

    /** 不可压缩数据（固定种子的伪随机），保证压缩后仍超过一个分片。 */
    private fun incompressible(size: Int, seed: Long): ByteArray {
        val random = Random(seed)
        val data = ByteArray(size)
        random.nextBytes(data)
        return data
    }

    private fun expectRejected(action: () -> Unit): Throwable {
        try {
            action()
        } catch (expected: Throwable) {
            return expected
        }
        fail("expected an exception")
        throw AssertionError("unreachable")
    }

    @Test
    fun `round trip restores original bytes across multiple parts`() {
        val original = incompressible(GunPackSync.CHUNK_SIZE * 2 + 1234, 42L)
        val parts = GunPackSync.compressAndSplit(original)
        assertEquals(3, parts.size)
        val receiver = GunPackSync.Receiver()
        var result: ByteArray? = null
        parts.forEach { part -> if (result == null) result = receiver.accept(part) }
        assertArrayEquals(original, result!!)
    }

    @Test
    fun `single file larger than chunk size still syncs`() {
        // 旧实现以文件为分片单位，单文件 >1MB 会整包跳过；字节级分片后任何大小都可传。
        val original = incompressible(5 * 1024 * 1024, 7L)
        val parts = GunPackSync.compressAndSplit(original)
        assertTrue("5MB incompressible data should span several parts: ${parts.size}", parts.size >= 4)
        val receiver = GunPackSync.Receiver()
        var result: ByteArray? = null
        for (part in parts) {
            if (result == null) {
                result = receiver.accept(part)
            }
        }
        assertArrayEquals(original, result!!)
    }

    @Test
    fun `in flight data returns null until last part`() {
        val original = incompressible(GunPackSync.CHUNK_SIZE * 3 / 2, 11L)
        val parts = GunPackSync.compressAndSplit(original)
        assertEquals(2, parts.size)
        val receiver = GunPackSync.Receiver()
        assertNull(receiver.accept(parts[0]))
    }

    @Test
    fun `out of order part is rejected and receiver can restart`() {
        val original = incompressible(GunPackSync.CHUNK_SIZE, 13L)
        val parts = GunPackSync.compressAndSplit(original)
        assertTrue("expected multiple parts, got ${parts.size}", parts.size >= 2)
        val receiver = GunPackSync.Receiver()
        // 直接从非 0 分片开始：没有活动会话 → 抛
        val rejected = expectRejected { receiver.accept(parts[1]) }
        assertEquals(IllegalArgumentException::class.java, rejected.javaClass)
        // 之后从 0 开始能正常收（清空后可重启）
        var result: ByteArray? = null
        parts.forEach { part -> if (result == null) result = receiver.accept(part) }
        assertArrayEquals(original, result!!)
    }

    @Test
    fun `mismatched transfer id mid stream is rejected and receiver restarts`() {
        val original = incompressible(GunPackSync.CHUNK_SIZE * 2, 17L)
        val parts = GunPackSync.compressAndSplit(original)
        assertTrue("expected multiple parts, got ${parts.size}", parts.size >= 2)
        val receiver = GunPackSync.Receiver()
        receiver.accept(parts[0])
        // 篡改后续分片的会话 id
        val forged = GunPackSync.Part(
            UUID.randomUUID(), parts[1].index, parts[1].compressedSize,
            parts[1].uncompressedSize, parts[1].data,
        )
        val rejected = expectRejected { receiver.accept(forged) }
        assertEquals(IllegalArgumentException::class.java, rejected.javaClass)
        // 清空后可重启新一轮
        val fresh = GunPackSync.compressAndSplit(original)
        var freshResult: ByteArray? = null
        fresh.forEach { part -> if (freshResult == null) freshResult = receiver.accept(part) }
        assertArrayEquals(original, freshResult!!)
    }

    @Test
    fun `wrong uncompressed size declaration fails decompression`() {
        val original = "hello gun pack sync".toByteArray()
        val parts = GunPackSync.compressAndSplit(original)
        assertEquals(1, parts.size)
        val receiver = GunPackSync.Receiver()
        val tampered = GunPackSync.Part(
            parts[0].transferId, parts[0].index, parts[0].compressedSize,
            parts[0].uncompressedSize + 1, parts[0].data,
        )
        val rejected = expectRejected { receiver.accept(tampered) }
        assertEquals(IOException::class.java, rejected.javaClass)
    }

    @Test
    fun `part constructor validates index and size`() {
        val original = incompressible(GunPackSync.CHUNK_SIZE, 19L)
        val parts = GunPackSync.compressAndSplit(original)
        val first = parts[0]
        expectRejected {
            GunPackSync.Part(first.transferId, 99, first.compressedSize, first.uncompressedSize, first.data)
        }.let { assertEquals(IllegalArgumentException::class.java, it.javaClass) }
        expectRejected {
            GunPackSync.Part(first.transferId, -1, first.compressedSize, first.uncompressedSize, first.data)
        }.let { assertEquals(IllegalArgumentException::class.java, it.javaClass) }
        expectRejected {
            GunPackSync.Part(first.transferId, 0, first.compressedSize, first.uncompressedSize, first.data + byteArrayOf(1))
        }.let { assertEquals(IllegalArgumentException::class.java, it.javaClass) }
    }

    @Test
    fun `empty input is rejected`() {
        expectRejected { GunPackSync.compressAndSplit(ByteArray(0)) }
            .let { assertEquals(IllegalArgumentException::class.java, it.javaClass) }
    }

    @Test
    fun `input above max sync size is rejected`() {
        val tooBig = ByteArray(GunPackSync.MAX_SYNC_SIZE + 1)
        expectRejected { GunPackSync.compressAndSplit(tooBig) }
            .let { assertEquals(IllegalArgumentException::class.java, it.javaClass) }
    }
}

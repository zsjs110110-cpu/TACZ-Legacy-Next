package com.tacz.legacy.common.network

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Objects
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * 枪包同步的压缩与分片协议（施工图 S8，移植上游 1.2.0 `com.tacz.guns.resource.network.GunPackSync`）。
 *
 * 服务端把**整轮快照**（所有包的所有可同步文件）序列化成一段字节后整体 GZIP 压缩，
 * 再按 [CHUNK_SIZE] 字节级分片；客户端 [Receiver] 同时只接收一个快照（按 [UUID] transferId），
 * 收齐最后一片才解压并一次性应用——**单快照语义**：任何一个分片损坏/乱序都会清空重来，
 * 不存在"部分包先生效"的中间态。
 *
 * 与上游逐行对齐的部分：常量、`compressAndSplit`/`decompress`/`checkSize`、[Part] 构造校验、
 * [Receiver] 的清空与乱序拒绝、解压防炸弹（按声明长度多读一个字节校验）。
 * 平台差异（Java 8，1.12.2）：上游 `gzip.readNBytes(size + 1)` 是 Java 9 API，
 * 这里用 [readFullyAtMost] 等价实现。
 */
public object GunPackSync {

    /** 分片大小（压缩后字节），对齐上游 CHUNK_SIZE = 256KB；1.12.2 netty varint21 帧上限 2MiB，留足余量。 */
    public const val CHUNK_SIZE: Int = 256 * 1024

    /** 单轮快照总大小上限（未压缩与压缩后各检一次），对齐上游 MAX_SYNC_SIZE = 64MB。 */
    public const val MAX_SYNC_SIZE: Int = 64 * 1024 * 1024

    /**
     * 压缩并分片。任一阶段超 [MAX_SYNC_SIZE] / 空/负输入都会抛 [IllegalArgumentException]。
     *
     * 调用方（[com.tacz.legacy.common.event.GunPackSyncHandler]）把它包成 try-catch 转 warn+跳过，
     * 避免 `/tacz reload` 或登录线程被畸形快照炸掉——上游让异常传播，本侧防御性收口（A 类差异，见 UPSTREAM-DIFF）。
     */
    @Throws(IOException::class)
    public fun compressAndSplit(uncompressed: ByteArray): List<Part> {
        checkSize(uncompressed.size)
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { gzip -> gzip.write(uncompressed) }
        val compressed = output.toByteArray()
        checkSize(compressed.size)

        val transferId = UUID.randomUUID()
        val parts = ArrayList<Part>()
        var offset = 0
        while (offset < compressed.size) {
            val end = minOf(offset + CHUNK_SIZE, compressed.size)
            parts.add(Part(transferId, offset / CHUNK_SIZE, compressed.size, uncompressed.size, compressed.copyOfRange(offset, end)))
            offset = end
        }
        return parts
    }

    /** 按声明长度解压并校验：多读一个字节检查长度声明，避免无上限解压畸形数据（上游同语义）。 */
    @Throws(IOException::class)
    public fun decompress(compressed: ByteArray, uncompressedSize: Int): ByteArray {
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gzip ->
            val uncompressed = readFullyAtMost(gzip, uncompressedSize + 1)
            if (uncompressed.size != uncompressedSize) {
                throw IOException("Gun pack sync decompressed size does not match $uncompressedSize")
            }
            return uncompressed
        }
    }

    private fun checkSize(size: Int) {
        require(size in 1..MAX_SYNC_SIZE) {
            "Gun pack sync size must be between 1 and $MAX_SYNC_SIZE bytes: $size"
        }
    }

    /**
     * 压缩快照的一个字节级分片。构造即校验（index 合法、分片大小符合"最后一片短、其余满"的布局），
     * 保证从网络读出的畸形数据在解码层就被拒绝。
     */
    public class Part(
        public val transferId: UUID,
        public val index: Int,
        public val compressedSize: Int,
        public val uncompressedSize: Int,
        public val data: ByteArray,
    ) {
        init {
            Objects.requireNonNull(transferId)
            Objects.requireNonNull(data)
            checkSize(compressedSize)
            checkSize(uncompressedSize)
            val partCount = (compressedSize + CHUNK_SIZE - 1) / CHUNK_SIZE
            require(index in 0 until partCount) { "Invalid gun pack sync part index: $index" }
            val expectedSize = minOf(CHUNK_SIZE, compressedSize - index * CHUNK_SIZE)
            require(data.size == expectedSize) { "Invalid gun pack sync part size: ${data.size}" }
        }
    }

    /** 同时只接收一个同步快照；连接切换时需要清理（上游 javadoc 原语义）。 */
    public class Receiver {
        private var transferId: UUID? = null
        private var compressed: ByteArray? = null
        private var uncompressedSize = 0
        private var nextIndex = 0

        /**
         * TCP 保证分片有序，只有收到最后一片才返回解压后的完整数据；否则返回 null。
         * index 0 到达即视为新一轮快照开始（清掉旧状态）；不一致/乱序 → clear + 抛（上游同语义）。
         */
        @Throws(IOException::class)
        public fun accept(part: Part): ByteArray? {
            if (part.index == 0) {
                clear()
                transferId = part.transferId
                compressed = ByteArray(part.compressedSize)
                uncompressedSize = part.uncompressedSize
            }
            val compressedBuf = compressed
            val currentId = transferId
            if (currentId == null || compressedBuf == null ||
                part.transferId != currentId || part.index != nextIndex ||
                compressedBuf.size != part.compressedSize || uncompressedSize != part.uncompressedSize
            ) {
                clear()
                throw IllegalArgumentException("Inconsistent or out-of-order gun pack sync part")
            }
            val offset = part.index * CHUNK_SIZE
            System.arraycopy(part.data, 0, compressedBuf, offset, part.data.size)
            nextIndex++
            if (offset + part.data.size < compressedBuf.size) {
                return null
            }
            val complete = compressedBuf
            val completeSize = uncompressedSize
            clear()
            return decompress(complete, completeSize)
        }

        public fun clear() {
            transferId = null
            compressed = null
            uncompressedSize = 0
            nextIndex = 0
        }
    }

    /** Java 8 等价 InputStream.readNBytes(maxLen)：读满 maxLen 或 EOF，返回实际读到的字节。 */
    private fun readFullyAtMost(input: java.io.InputStream, maxLen: Int): ByteArray {
        require(maxLen >= 0) { "maxLen must not be negative" }
        val buffer = ByteArray(maxLen)
        var filled = 0
        while (filled < maxLen) {
            val read = input.read(buffer, filled, maxLen - filled)
            if (read < 0) {
                return if (filled == maxLen) buffer else buffer.copyOf(filled)
            }
            filled += read
        }
        return buffer
    }
}

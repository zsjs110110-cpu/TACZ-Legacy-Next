package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.network.GunPackSync
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZRemotePackStore
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import net.minecraft.client.Minecraft
import net.minecraft.util.text.TextComponentString
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * S2C：枪包数据同步（施工图 S8，对齐上游 `ServerMessageSyncGunPack`）。
 *
 * 线格式 = 一个 [GunPackSync.Part]：transferId（两个 long）/ index / compressedSize /
 * uncompressedSize（varint）+ 分片数据（varint 长度 + 字节，读侧自证 ≤ [GunPackSync.CHUNK_SIZE]）。
 * 分片由 [GunPackSync.compressAndSplit] 生成：整轮快照 GZIP 压缩后按 256KB 字节级分片，
 * **单个文件不再是分片的最小单位**——超过旧 1MB 上限的文件也能随轮同步（旧"整包跳过"判据删除）。
 *
 * 客户端 [RECEIVER] 收齐**整轮快照**的全部分片才解压并**一次性应用**（上游单快照语义）：
 * 任何一个分片乱序/不一致都会清空接收状态重等下一轮，不存在"部分包先生效"。
 * 解压后由 [readSnapshot] 校验再替换 [TACZRemotePackStore]（整轮替换，服务端快照唯一权威）
 * 并重建快照与客户端资产。
 *
 * 失败路径对齐上游：IOException / RuntimeException → RECEIVER.clear() + error 日志 +
 * **断开连接**（上游 `connection.disconnect`；1.12.2 客户端等价 `NetworkManager.closeChannel`）。
 * 旧实现的 GunPackSyncAssembler（每包各自应用 + 30s 停摆丢弃 + 2s 防抖）随单快照语义一并删除。
 */
public class ServerMessageSyncGunPack() : IMessage {

    public var part: GunPackSync.Part? = null

    public constructor(part: GunPackSync.Part) : this() {
        this.part = part
    }

    public override fun fromBytes(buf: ByteBuf) {
        val mostSigBits = buf.readLong()
        val leastSigBits = buf.readLong()
        val index = ByteBufUtils.readVarInt(buf, 5)
        val compressedSize = ByteBufUtils.readVarInt(buf, 5)
        val uncompressedSize = ByteBufUtils.readVarInt(buf, 5)
        val dataLen = ByteBufUtils.readVarInt(buf, 5)
        require(dataLen in 0..GunPackSync.CHUNK_SIZE) { "Sync part data length out of range: $dataLen" }
        val data = ByteArray(dataLen)
        buf.readBytes(data)
        part = try {
            GunPackSync.Part(java.util.UUID(mostSigBits, leastSigBits), index, compressedSize, uncompressedSize, data)
        } catch (e: IllegalArgumentException) {
            throw IOException("Malformed gun pack sync part", e)
        }
    }

    public override fun toBytes(buf: ByteBuf) {
        val p = part ?: throw IllegalStateException("Sync message has no part")
        buf.writeLong(p.transferId.mostSignificantBits)
        buf.writeLong(p.transferId.leastSignificantBits)
        ByteBufUtils.writeVarInt(buf, p.index, 5)
        ByteBufUtils.writeVarInt(buf, p.compressedSize, 5)
        ByteBufUtils.writeVarInt(buf, p.uncompressedSize, 5)
        ByteBufUtils.writeVarInt(buf, p.data.size, 5)
        buf.writeBytes(p.data)
    }

    public class Handler : IMessageHandler<ServerMessageSyncGunPack, IMessage?> {
        public override fun onMessage(message: ServerMessageSyncGunPack, ctx: MessageContext): IMessage? {
            Minecraft.getMinecraft().addScheduledTask {
                val networkManager = ctx.getClientHandler()?.networkManager
                doSync(message, networkManager)
            }
            return null
        }
    }

    public companion object {
        private val RECEIVER = GunPackSync.Receiver()

        /** 断开连接/切换服务器时清空未完成的接收状态（上游 clearPendingSync）。 */
        @JvmStatic
        public fun clearPendingSync() {
            RECEIVER.clear()
        }

        private fun doSync(message: ServerMessageSyncGunPack, networkManager: net.minecraft.network.NetworkManager?) {
            val mc = Minecraft.getMinecraft()
            val listener = mc.connection
            // 连接已切换或断开：静默丢弃（上游 doSync 同语义，不 clear、不断开）。
            if (listener == null || listener.networkManager !== networkManager) {
                return
            }
            try {
                val part = message.part ?: return
                val uncompressed = RECEIVER.accept(part) ?: return
                val packs = readSnapshot(uncompressed)
                TACZRemotePackStore.update(packs)
                // 整轮快照收齐后一次性重建（上游 ClientIndexManager.reload 语义；
                // 换代为同步重建，无旧实现的防抖延迟）。
                TACZGunPackRuntimeRegistry.reload(mc.gameDir)
                TACZLegacy.proxy.onGunPackReloaded()
                TACZLegacy.logger.info(
                    "[GunPackRuntime] Applied synced gun pack snapshot: {} pack(s), {} bytes (decompressed).",
                    packs.size, uncompressed.size,
                )
            } catch (e: IOException) {
                RECEIVER.clear()
                TACZLegacy.logger.error("Failed to synchronize gun pack data", e)
                disconnectOnNettyThread(networkManager)
            } catch (e: RuntimeException) {
                RECEIVER.clear()
                TACZLegacy.logger.error("Failed to synchronize gun pack data", e)
                disconnectOnNettyThread(networkManager)
            }
        }

        /**
         * 失败断开（上游 connection.disconnect 语义）：必须转回 netty 线程执行 closeChannel——
         * 1.12.2 closeChannel 内部 awaitUninterruptibly 等连接关闭，从主线程调用会与
         * netty 线程 PacketThreadUtil 的任务队列锁形成 AB 互等死锁（实测）。
         */
        private fun disconnectOnNettyThread(networkManager: net.minecraft.network.NetworkManager?) {
            if (networkManager == null || !networkManager.isChannelOpen) {
                return
            }
            networkManager.channel().eventLoop().execute {
                networkManager.closeChannel(TextComponentString("Failed to synchronize gun pack data"))
            }
        }

        /** 快照里的包数上限（读侧防御；现实枪包个数远小于此）。 */
        private const val MAX_PACKS = 64

        /** 单包文件数上限（读侧防御，对齐旧 ServerMessageSyncGunPack.MAX_ENTRIES）。 */
        private const val MAX_FILES_PER_PACK = 100_000

        /**
         * 整轮快照 → 分片消息列表（上游 createMessages：资源重载后生成一次，所有玩家复用同一组）。
         *
         * 快照序列化见 [serializeSnapshot]；超 [GunPackSync.MAX_SYNC_SIZE] / 空快照时抛
         * [IllegalArgumentException]，由调用方转 warn+跳过（不炸调用线程）。
         */
        @Throws(IOException::class)
        public fun createMessages(packs: Map<String, Map<String, String>>): List<ServerMessageSyncGunPack> {
            val parts = GunPackSync.compressAndSplit(serializeSnapshot(packs))
            TACZLegacy.logger.info(
                "Prepared gun pack sync: {} pack(s) -> {} compressed bytes, {} part(s)",
                packs.size, parts.first().compressedSize, parts.size,
            )
            return parts.map(::ServerMessageSyncGunPack)
        }

        /**
         * 快照序列化：varint 包数 + 每包（UTF-8 包名 + varint 文件数 + 每文件
         * （UTF-8 路径 + varint 字节长度 + 原始 UTF-8 字节））。
         *
         * 文件内容仍是「int/varint 长度 + 原始字节」而不是 `ByteBufUtils.writeUTF8String`：
         * 后者 2 字节 varint 长度前缀把单文件限死在 16383 字节（审计 B12-1）。
         */
        internal fun serializeSnapshot(packs: Map<String, Map<String, String>>): ByteArray {
            val buf = Unpooled.buffer(1024, GunPackSync.MAX_SYNC_SIZE)
            try {
                ByteBufUtils.writeVarInt(buf, packs.size, 5)
                packs.forEach { (packName, files) ->
                    ByteBufUtils.writeUTF8String(buf, packName)
                    ByteBufUtils.writeVarInt(buf, files.size, 5)
                    files.forEach { (path, text) ->
                        ByteBufUtils.writeUTF8String(buf, path)
                        val bytes = text.toByteArray(StandardCharsets.UTF_8)
                        ByteBufUtils.writeVarInt(buf, bytes.size, 5)
                        buf.writeBytes(bytes)
                    }
                }
                val out = ByteArray(buf.readableBytes())
                buf.readBytes(out)
                return out
            } finally {
                buf.release()
            }
        }

        /** 解压后快照的读侧校验与还原：包数/文件数/长度声明全部自证，重复路径与尾数据拒绝（上游 readCache 同语义）。 */
        internal fun readSnapshot(uncompressed: ByteArray): Map<String, Map<String, String>> {
            val buf = Unpooled.wrappedBuffer(uncompressed)
            try {
                val packCount = ByteBufUtils.readVarInt(buf, 5)
                if (packCount < 0 || packCount > MAX_PACKS) {
                    throw IOException("Invalid gun pack sync pack count: $packCount")
                }
                val packs = LinkedHashMap<String, Map<String, String>>(packCount)
                repeat(packCount) {
                    val packName = ByteBufUtils.readUTF8String(buf)
                    if (packs.containsKey(packName)) {
                        throw IOException("Duplicate gun pack sync pack: $packName")
                    }
                    val fileCount = ByteBufUtils.readVarInt(buf, 5)
                    if (fileCount < 0 || fileCount > MAX_FILES_PER_PACK || fileCount > buf.readableBytes() / 2) {
                        throw IOException("Invalid gun pack sync file count for $packName: $fileCount")
                    }
                    val files = LinkedHashMap<String, String>(fileCount)
                    repeat(fileCount) {
                        val path = ByteBufUtils.readUTF8String(buf)
                        val length = ByteBufUtils.readVarInt(buf, 5)
                        if (length < 0 || length > GunPackSync.MAX_SYNC_SIZE || length > buf.readableBytes()) {
                            throw IOException("Synced file '$path' declares $length bytes, buffer has ${buf.readableBytes()}")
                        }
                        val bytes = ByteArray(length)
                        buf.readBytes(bytes)
                        if (files.put(path, String(bytes, StandardCharsets.UTF_8)) != null) {
                            throw IOException("Duplicate gun pack sync resource: $path")
                        }
                    }
                    packs[packName] = files
                }
                if (buf.isReadable) {
                    throw IOException("Trailing gun pack sync data")
                }
                return packs
            } finally {
                buf.release()
            }
        }
    }
}

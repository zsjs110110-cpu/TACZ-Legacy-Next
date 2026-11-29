package com.tacz.legacy.common.event

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageProtocolVersion
import com.tacz.legacy.common.network.message.event.ServerMessageSyncGunPack
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraftforge.fml.common.FMLCommonHandler
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent

/**
 * 兼容层 ③ C2：把服务端的枪包数据同步给客户端（施工图 S8，对齐上游传输协议）。
 *
 * **数据源是服务端当前快照**（[com.tacz.legacy.common.resource.TACZLoadedPack.rawFiles]），
 * 不是磁盘：快照是服务端解析时真正读到的字节，两者同源才能叫"一致性来源"。
 * 下发范围见 [com.tacz.legacy.common.resource.TACZPackTransport.isSyncable]：
 * 数值/脚本/语言/显示定义；贴图/模型/声音仍由客户端本地包提供（上游架构）。
 *
 * S8 改造（对齐上游 `CommonAssetsManager.networkSyncMessages` 机制）：
 * - **整轮快照一次压缩**：全部包序列化 → GZIP → 256KB 字节级分片
 *   （[ServerMessageSyncGunPack.createMessages]）；单文件不再是分片单位，
 *   旧"单文件 >1MB 整包跳过"判据删除——超限文件也能同步（上游无此跳过）。
 * - **生成一次，玩家复用**：分片消息按服务端快照缓存，快照引用变化（reload）才重建，
 *   登录玩家与 `/tacz reload` 广播都发同一组压缩分片（上游 createMessages"资源重载后仅一次"）。
 * - **版本协商**（上游 VERSION="1.0.14" Forge 通道内建，1.12 无；A 类等价）：
 *   登录时先发 [ServerMessageProtocolVersion]，不匹配即被断开（见该消息）。
 * - 保留（既有 A 类适配）：登录后延迟 15s 再发同步包——1.12 客户端进门首建资产约 11s，
 *   同步包紧跟登录会把 keep-alive 饿死到 30s 超时（实测踢人）。
 */
internal object GunPackSyncHandler {

    /**
     * 玩家登录后延迟多久再下发同步包（毫秒）。
     *
     * 客户端连入专用服时会**先**重建一次本地资产（约 11 秒）；同步包紧跟登录到达会让
     * "应用远程包 + 全量重建"排在首建后面，主线程连续阻塞超过 30 秒，
     * 一个 CPacketKeepAlive 都发不出去，服务端连接超时判定踢掉玩家（实测）。
     * 15 秒覆盖首建耗时并留区块加载余量，让远程包重建单独发生（约 17 秒，仍在超时内）。
     */
    private const val JOIN_SYNC_DELAY_MS = 15_000L

    private val FORCE_SYNC: Boolean = java.lang.Boolean.getBoolean("tacz.syncGunPack")

    /** 按服务端快照缓存的分片消息；[cachedSnapshot] 引用变化（reload）即失效重建。 */
    @Volatile
    private var cachedMessages: List<ServerMessageSyncGunPack> = emptyList()

    @Volatile
    private var cachedSnapshot: com.tacz.legacy.common.resource.TACZRuntimeSnapshot? = null

    @SubscribeEvent
    fun onPlayerLoggedIn(event: PlayerEvent.PlayerLoggedInEvent) {
        val player = event.player as? EntityPlayerMP ?: return
        val server = FMLCommonHandler.instance().minecraftServerInstance ?: return
        // 非专用服只在显式 -Dtacz.syncGunPack=true 时才同步；这种联调场景延迟同样无害。
        if (!FORCE_SYNC && !server.isDedicatedServer) {
            return
        }
        // 版本协商（S8）：先于一切数据同步——不匹配的客户端在这里就被断开，
        // 不会拿到半套数据（上游是 Forge 通道握手期拒绝，1.12 等价为登录期断开）。
        TACZNetworkHandler.sendToPlayer(ServerMessageProtocolVersion(), player)
        // 配置快照不等枪包的 15s 延迟：客户端进门就要用权威值（施工图 S0.2）。
        TACZNetworkHandler.CHANNEL.sendTo(
            com.tacz.legacy.common.network.message.event.ServerMessageSyncConfig.fromCurrent(), player,
        )
        // 不在登录事件里直接发（见 JOIN_SYNC_DELAY_MS）：等客户端把加入世界的那次重建跑完。
        // 用独立线程睡眠而不是排 tick 任务，因为服务端 TPS 波动时 tick 计数会漂移。
        val thread = Thread({
            try {
                Thread.sleep(JOIN_SYNC_DELAY_MS)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                return@Thread
            }
            server.addScheduledTask {
                // 延迟期间玩家可能已经退出或换服，仍在玩家列表里才发。
                if (server.playerList.players.contains(player)) {
                    sendTo(player)
                }
            }
        }, "tacz-gunpack-join-sync")
        thread.isDaemon = true
        thread.start()
    }

    /** `/tacz reload` 后把新数据重新推给所有在线玩家。 */
    fun broadcast() {
        val server = FMLCommonHandler.instance().minecraftServerInstance ?: return
        server.addScheduledTask {
            // 快照已在 reload 时重建（引用变化），sendTo 内部会重新生成分片缓存。
            server.playerList.players.forEach { sendTo(it) }
            // 配置快照与枪包同时机刷新：专用服下发，单人同 JVM 直接本地拷贝（施工图 S0.2）。
            if (FORCE_SYNC || server.isDedicatedServer) {
                server.playerList.players.forEach {
                    TACZNetworkHandler.CHANNEL.sendTo(
                        com.tacz.legacy.common.network.message.event.ServerMessageSyncConfig.fromCurrent(), it,
                    )
                }
            } else {
                net.minecraft.client.Minecraft.getMinecraft().addScheduledTask {
                    com.tacz.legacy.common.config.SyncedConfigHolder.copyFromLocalServer()
                }
            }
        }
    }

    /**
     * 分片消息按需生成并缓存：同一服务端快照期间所有玩家复用同一组压缩分片（上游语义）。
     *
     * 生成失败（空快照 / 序列化超 64MB / GZIP 异常）只 warn 并返回空列表，
     * 不让 `/tacz reload` 或登录线程被炸（上游让异常传播，本侧防御性收口，A 类差异）。
     */
    private fun messagesForCurrentSnapshot(): List<ServerMessageSyncGunPack> {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        if (cachedSnapshot === snapshot && cachedMessages.isNotEmpty()) {
            return cachedMessages
        }
        val packs = LinkedHashMap<String, Map<String, String>>()
        snapshot.packs.forEach { (packName, pack) ->
            if (pack.rawFiles.isNotEmpty()) {
                packs[packName] = pack.rawFiles
            }
        }
        if (packs.isEmpty()) {
            TACZLegacy.logger.warn("[GunPackRuntime] No syncable gun pack in the current snapshot; nothing to sync.")
            return emptyList()
        }
        val messages = try {
            ServerMessageSyncGunPack.createMessages(packs)
        } catch (e: Exception) {
            TACZLegacy.logger.warn(
                "[GunPackRuntime] Gun pack snapshot failed to serialize for sync ({} pack(s)); " +
                    "this round of sync is skipped. Cause: {}",
                packs.size, e.message,
            )
            return emptyList()
        }
        cachedMessages = messages
        cachedSnapshot = snapshot
        return messages
    }

    private fun sendTo(player: EntityPlayerMP) {
        val server = FMLCommonHandler.instance().minecraftServerInstance ?: return
        // 只有专用服（真正多人）需要同步；单人/局域网客户端本地就有包，同步只会多传几 MB 并触发一次重建。
        if (!FORCE_SYNC && !server.isDedicatedServer) {
            return
        }
        if (FORCE_SYNC && !server.isDedicatedServer) {
            TACZLegacy.logger.warn(
                "[GunPackRuntime] -Dtacz.syncGunPack=true 已在非专用服上强制开启同步：" +
                    "客户端会用服务端下发的同名枪包覆盖本地包。仅用于联调。",
            )
        }
        val messages = messagesForCurrentSnapshot()
        if (messages.isEmpty()) {
            TACZLegacy.logger.warn(
                "[GunPackRuntime] No gun pack message generated for {}; remote clients will not receive gun pack data.",
                player.name,
            )
            return
        }
        messages.forEach { TACZNetworkHandler.sendToPlayer(it, player) }
        TACZLegacy.logger.info(
            "[GunPackRuntime] Synced gun pack snapshot in {} part(s) to {}.",
            messages.size, player.name,
        )
    }
}

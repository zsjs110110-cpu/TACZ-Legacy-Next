package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.client.gameplay.LegacyClientShootCoordinator
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessageSyncBaseTimestamp
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * S2C: 服务端要求客户端重新同步 baseTimestamp。
 * 与上游 TACZ ServerMessageSyncBaseTimestamp 行为一致：
 * 1. 服务端发 → 客户端收到后记录当前 currentTimeMillis 为新的 clientBaseTimestamp
 * 2. 客户端回复 ClientMessageSyncBaseTimestamp → 服务端收到后记录当前 currentTimeMillis 为新的 data.baseTimestamp
 * 这样两侧基准时间几乎同步（差值为网络往返延迟）。
 */
public class ServerMessageSyncBaseTimestamp : IMessage {
    override fun fromBytes(buf: ByteBuf) {}
    override fun toBytes(buf: ByteBuf) {}

    public class Handler : IMessageHandler<ServerMessageSyncBaseTimestamp, IMessage?> {
        override fun onMessage(message: ServerMessageSyncBaseTimestamp, ctx: MessageContext): IMessage? {
            // 在网络线程上捕获当前时间，然后在主线程上更新
            val received = com.tacz.legacy.common.foundation.LegacyGunClock.clientSnapshot()
            val receiveThread = Thread.currentThread().name
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                val player = mc.player ?: return@addScheduledTask
                val operator = com.tacz.legacy.api.entity.IGunOperator.fromLivingEntity(player)
                val applied = com.tacz.legacy.common.foundation.LegacyGunClock.clientSnapshot()
                // §60：网络线程捕获可能早于首次 WorldLoad 的 epoch reset（实测 epoch=0 捕获、epoch=1 落地）。
                // 旧 epoch 的 base 会让之后所有相对时间戳为负并触发服务端首发 COOL_DOWN，必须弃用。
                val applyBase = com.tacz.legacy.common.foundation.LegacyGunClock.resolveHandshakeBase(
                    received.timestamp,
                    received.epoch,
                    applied.epoch,
                    applied.timestamp,
                )
                operator.getDataHolder().rebaseTimestamp(applyBase)
                LegacyClientShootCoordinator.resetTiming()
                TACZLegacy.logger.debug(
                    "Sync client baseTimestamp: receiveTimestamp={} receiveEpoch={} applyEpoch={} applyNow={} applyBase={} receiveThread={} applyThread={}",
                    received.timestamp, received.epoch, applied.epoch, applied.timestamp, applyBase,
                    receiveThread, Thread.currentThread().name,
                )
            }
            // 立即回复确认（在网络线程上）
            TACZNetworkHandler.sendToServer(ClientMessageSyncBaseTimestamp())
            return null
        }
    }
}

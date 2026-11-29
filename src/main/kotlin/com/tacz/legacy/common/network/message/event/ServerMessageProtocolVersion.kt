package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.client.ClientMessageProtocolVersion
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraft.util.text.TextComponentString
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * S2C：网络协议版本协商（施工图 S8 / D-27）。
 *
 * 上游是 Forge SimpleChannel 内建版本协商（`NetworkRegistry.newSimpleChannel(..., () -> VERSION,
 * it -> it.equals(VERSION), it -> it.equals(VERSION))`，VERSION="1.0.14"）：两端通道版本不一致
 * 时整个连接在握手期被 Forge 拒绝。1.12.2 SimpleNetworkWrapper 没有等价机制，这里用
 * **登录期双向校验**等价（A 类平台适配，时机从连接期移到登录期，拒绝效果相同且带明确提示）：
 *
 * 1. 服务端在玩家登录、一切数据同步之前下发本消息（版本不匹配的客户端拿不到半套数据）；
 * 2. 客户端不匹配 → 主动断开并在断开屏显示两侧版本；
 * 3. 客户端匹配 → 回发 [ClientMessageProtocolVersion] 让服务端反向校验，服务端不匹配 → 踢出并提示。
 *
 * 版本常量见 [TACZNetworkHandler.PROTOCOL_VERSION]：**只在网络线格式或消息注册布局变化时 bump**，
 * 与 mod 版本号无关（上游先例）。
 */
public class ServerMessageProtocolVersion() : IMessage {

    public var version: String = TACZNetworkHandler.PROTOCOL_VERSION

    public override fun fromBytes(buf: ByteBuf) {
        version = ByteBufUtils.readUTF8String(buf)
    }

    public override fun toBytes(buf: ByteBuf) {
        ByteBufUtils.writeUTF8String(buf, version)
    }

    public class Handler : IMessageHandler<ServerMessageProtocolVersion, IMessage?> {
        public override fun onMessage(message: ServerMessageProtocolVersion, ctx: MessageContext): IMessage? {
            // 纯字符串比较，不需要主线程；且**不能**调度到客户端主线程再 closeChannel：
            // 1.12.2 closeChannel 内部 awaitUninterruptibly 等连接关闭，而主线程此时持着任务队列锁，
            // netty 线程的 PacketThreadUtil.checkThreadAndEnqueue 又在等同一把锁 → AB 互等死锁
            // （实测：主线程卡在 DefaultPromise.awaitUninterruptibly，Netty IO 卡在 Minecraft.addScheduledTask）。
            // 在 netty 线程（本回调线程，即 eventLoop）内直接 close，channel.close 同步完成不阻塞。
            val expected = TACZNetworkHandler.PROTOCOL_VERSION
            if (message.version != expected) {
                TACZLegacy.logger.warn(
                    "[Network] Server protocol version mismatch: server={}, client={}; disconnecting.",
                    message.version, expected,
                )
                Minecraft.getMinecraft().connection?.networkManager?.closeChannel(
                    TextComponentString(
                        "[TaCZ-Legacy] 枪包同步协议不匹配：服务器 " + message.version +
                            "，本机 " + expected + "。请安装相同版本的 TaCZ-Legacy。",
                    ),
                )
                return null
            }
            // 匹配：回发自己的版本让服务端反向校验（上游通道协商是双向的）。
            TACZNetworkHandler.sendToServer(ClientMessageProtocolVersion())
            return null
        }
    }
}

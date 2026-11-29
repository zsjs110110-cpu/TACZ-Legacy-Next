package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.client.sound.TACZClientGunSoundCoordinator
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * S2C: 服务端确认本次主动卸弹实际减少了枪内弹药后，通知操作者播放卸弹音效。
 * 对齐上游 ServerMessageGunUnload（仅操作者本人收到）。
 */
public class ServerMessageGunUnload() : IMessage {
    private var gunId: ResourceLocation = ResourceLocation("tacz", "empty")
    private var gunDisplayId: ResourceLocation = ResourceLocation("tacz", "empty")

    public constructor(gunId: ResourceLocation, gunDisplayId: ResourceLocation) : this() {
        this.gunId = gunId
        this.gunDisplayId = gunDisplayId
    }

    override fun fromBytes(buf: ByteBuf) {
        gunId = ResourceLocation(ByteBufUtils.readUTF8String(buf))
        gunDisplayId = ResourceLocation(ByteBufUtils.readUTF8String(buf))
    }

    override fun toBytes(buf: ByteBuf) {
        ByteBufUtils.writeUTF8String(buf, gunId.toString())
        ByteBufUtils.writeUTF8String(buf, gunDisplayId.toString())
    }

    public class Handler : IMessageHandler<ServerMessageGunUnload, IMessage?> {
        override fun onMessage(message: ServerMessageGunUnload, ctx: MessageContext): IMessage? {
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                playSound(message)
            }
            return null
        }

        @SideOnly(Side.CLIENT)
        private fun playSound(message: ServerMessageGunUnload) {
            val player = Minecraft.getMinecraft().player ?: return
            TACZClientGunSoundCoordinator.playUnloadSound(player, message.gunId, message.gunDisplayId)
        }
    }
}

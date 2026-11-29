package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.api.event.GunFirePostEvent
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext
import net.minecraftforge.fml.relauncher.Side

/**
 * S2C: 射击成功后在客户端补发 [GunFirePostEvent]（对齐上游 ServerMessageGunFirePost）。
 */
public class ServerMessageGunFirePost() : IMessage {
    private var shooterId: Int = 0
    private var gunItemStack: ItemStack = ItemStack.EMPTY

    public constructor(shooterId: Int, gunItemStack: ItemStack) : this() {
        this.shooterId = shooterId
        this.gunItemStack = gunItemStack
    }

    override fun fromBytes(buf: ByteBuf) {
        shooterId = buf.readInt()
        gunItemStack = ByteBufUtils.readItemStack(buf)
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(shooterId)
        ByteBufUtils.writeItemStack(buf, gunItemStack)
    }

    public class Handler : IMessageHandler<ServerMessageGunFirePost, IMessage?> {
        override fun onMessage(message: ServerMessageGunFirePost, ctx: MessageContext): IMessage? {
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                val world = mc.world ?: return@addScheduledTask
                val shooter = world.getEntityByID(message.shooterId) as? EntityLivingBase
                    ?: return@addScheduledTask
                // INPUT-06：本机射击已在 LegacyClientShootCoordinator 本地预测路径发布过 CLIENT Post，
                // 服务端 S2C 只负责远端观察者；跳过本地玩家避免同一次射击双发。
                if (shooter === mc.player) {
                    return@addScheduledTask
                }
                MinecraftForge.EVENT_BUS.post(GunFirePostEvent(shooter, message.gunItemStack, Side.CLIENT))
            }
            return null
        }
    }
}

package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.api.event.GunFinishReloadEvent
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
 * S2C: 换弹结束或被打断后在客户端补发 [GunFinishReloadEvent]
 * （对齐上游 ServerMessageGunFinishReload）。
 */
public class ServerMessageGunFinishReload() : IMessage {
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

    public class Handler : IMessageHandler<ServerMessageGunFinishReload, IMessage?> {
        override fun onMessage(message: ServerMessageGunFinishReload, ctx: MessageContext): IMessage? {
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                val world = mc.world ?: return@addScheduledTask
                val shooter = world.getEntityByID(message.shooterId) as? EntityLivingBase
                    ?: return@addScheduledTask
                MinecraftForge.EVENT_BUS.post(GunFinishReloadEvent(shooter, message.gunItemStack, Side.CLIENT))
            }
            return null
        }
    }
}

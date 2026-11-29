package com.tacz.legacy.common.network

import com.tacz.legacy.common.inventory.AmmoStorageContainer
import com.tacz.legacy.common.inventory.LegacyAmmoStorageAction
import com.tacz.legacy.common.inventory.LegacyAmmoStorageEntry
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.network.PacketBuffer
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import net.minecraftforge.fml.common.network.ByteBufUtils

/**
 * S5.3：弹药库内容下发（上游 ServerMessageAmmoStorageContents 的 1.12.2 等价）。
 * 容量按堆数、用量按堆数、条目 id/sample/count/remaining 全量下发。
 */
public class ServerMessageAmmoStorageContents(
    private var containerId: Int,
    private var capacityStacks: Int,
    private var usedStacks: Long,
    private var entries: List<LegacyAmmoStorageEntry>,
) : IMessage {

    public constructor() : this(0, 0, 0, emptyList())

    override fun toBytes(buf: ByteBuf) {
        val packet = PacketBuffer(buf)
        packet.writeVarInt(containerId)
        packet.writeVarInt(capacityStacks)
        packet.writeVarLong(usedStacks)
        packet.writeVarInt(entries.size)
        for (entry in entries) {
            packet.writeVarInt(entry.id)
            ByteBufUtils.writeItemStack(packet, entry.sample)
            packet.writeVarLong(entry.count)
            packet.writeVarLong(entry.remainingCapacity)
        }
    }

    override fun fromBytes(buf: ByteBuf) {
        val packet = PacketBuffer(buf)
        containerId = packet.readVarInt()
        capacityStacks = packet.readVarInt()
        usedStacks = packet.readVarLong()
        val size = packet.readVarInt()
        if (capacityStacks < 0 || usedStacks < 0 || size < 0 || size > AmmoStorageContainer.STORAGE_SLOT_COUNT) {
            throw IllegalArgumentException("Invalid ammo storage entry count: $size")
        }
        val decoded = ArrayList<LegacyAmmoStorageEntry>(size)
        for (i in 0 until size) {
            val id = packet.readVarInt()
            val sample = ByteBufUtils.readItemStack(packet)
            val count = packet.readVarLong()
            val remaining = packet.readVarLong()
            if (id < 0 || sample.isEmpty || count <= 0 || remaining < 0) {
                throw IllegalArgumentException("Invalid ammo storage entry")
            }
            decoded.add(LegacyAmmoStorageEntry(id, sample, count, remaining))
        }
        entries = decoded
    }

    public class Handler : IMessageHandler<ServerMessageAmmoStorageContents, IMessage?> {
        override fun onMessage(
            message: ServerMessageAmmoStorageContents,
            ctx: MessageContext,
        ): IMessage? {
            net.minecraft.client.Minecraft.getMinecraft().addScheduledTask {
                updateContents(message)
            }
            return null
        }

        @SideOnly(Side.CLIENT)
        private fun updateContents(message: ServerMessageAmmoStorageContents) {
            val player = Minecraft.getMinecraft().player ?: return
            val open = player.openContainer
            if (open is AmmoStorageContainer && open.windowId == message.containerId) {
                open.setContents(message.capacityStacks, message.usedStacks, message.entries)
            }
        }
    }
}

/**
 * S5.3：弹药库虚拟条目点击上行（上游 ClientMessageAmmoStorageClick 的 1.12.2 等价）。
 * 这是虚拟条目交互，不是原版库存槽点击。
 */
public class ClientMessageAmmoStorageClick(
    private var containerId: Int,
    private var entryId: Int,
    private var action: LegacyAmmoStorageAction,
) : IMessage, IMessageHandler<ClientMessageAmmoStorageClick, IMessage?> {

    public constructor() : this(0, -1, LegacyAmmoStorageAction.PICKUP)

    override fun toBytes(buf: ByteBuf) {
        val packet = PacketBuffer(buf)
        packet.writeVarInt(containerId)
        packet.writeVarInt(entryId)
        packet.writeByte(action.ordinal)
    }

    override fun fromBytes(buf: ByteBuf) {
        val packet = PacketBuffer(buf)
        containerId = packet.readVarInt()
        entryId = packet.readVarInt()
        action = LegacyAmmoStorageAction.byIndex(packet.readByte().toInt()) ?: return
    }

    override fun onMessage(
        message: ClientMessageAmmoStorageClick,
        ctx: MessageContext,
    ): IMessage? {
        val player: EntityPlayerMP = ctx.serverHandler.player
        player.serverWorld.addScheduledTask {
            val open = player.openContainer
            if (open is AmmoStorageContainer && open.windowId == message.containerId) {
                open.handleInteraction(player, message.entryId, message.action)
            }
        }
        return null
    }
}

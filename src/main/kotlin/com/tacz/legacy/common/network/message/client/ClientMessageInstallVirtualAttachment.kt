package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.advancement.GunRefitTrigger
import com.tacz.legacy.common.application.refit.LegacyGunRefitRuntime
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageRefreshRefitScreen
import io.netty.buffer.ByteBuf
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext
import net.minecraftforge.items.ItemHandlerHelper

public class ClientMessageInstallVirtualAttachment() :
    IMessage, IMessageHandler<ClientMessageInstallVirtualAttachment, IMessage?> {
    private var gunSlotIndex: Int = -1
    private var attachmentType: AttachmentType = AttachmentType.NONE
    private var attachmentId: ResourceLocation? = null

    public constructor(gunSlotIndex: Int, attachmentType: AttachmentType, attachmentId: ResourceLocation) : this() {
        this.gunSlotIndex = gunSlotIndex
        this.attachmentType = attachmentType
        this.attachmentId = attachmentId
    }

    override fun fromBytes(buf: ByteBuf) {
        gunSlotIndex = buf.readInt()
        attachmentType = AttachmentType.values().getOrElse(buf.readInt()) { AttachmentType.NONE }
        attachmentId = runCatching { ResourceLocation(ByteBufUtils.readUTF8String(buf)) }.getOrNull()
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(gunSlotIndex)
        buf.writeInt(attachmentType.ordinal)
        ByteBufUtils.writeUTF8String(buf, requireNotNull(attachmentId).toString())
    }

    override fun onMessage(message: ClientMessageInstallVirtualAttachment, ctx: MessageContext): IMessage? {
        val player = ctx.serverHandler.player
        player.serverWorld.addScheduledTask {
            val inventory = player.inventory
            if (message.gunSlotIndex !in 0 until inventory.sizeInventory) return@addScheduledTask
            val id = message.attachmentId ?: return@addScheduledTask
            val gunStack = inventory.getStackInSlot(message.gunSlotIndex)
            val gun = IGun.getIGunOrNull(gunStack) ?: return@addScheduledTask
            val attachment = LegacyGunRefitRuntime.virtualAttachment(gunStack, message.attachmentType, id)
                ?: return@addScheduledTask
            val previous = gun.getAttachment(gunStack, message.attachmentType)
            if (!previous.isEmpty && !LegacyGunRefitRuntime.isVirtualOem(previous) && inventory.getFirstEmptyStack() < 0) {
                return@addScheduledTask
            }
            val swap = LegacyGunRefitRuntime.swapAttachment(gunStack, attachment, message.attachmentType)
                ?: return@addScheduledTask
            if (!swap.previousAttachment.isEmpty) {
                ItemHandlerHelper.giveItemToPlayer(player, swap.previousAttachment)
            }
            if (swap.requiresAmmoRefund) {
                LegacyGunRefitRuntime.refundLoadedAmmo(gunStack, player.capabilities.isCreativeMode).refundStacks.forEach {
                    ItemHandlerHelper.giveItemToPlayer(player, it)
                }
            }
            inventory.markDirty()
            player.inventoryContainer.detectAndSendChanges()
            GunRefitTrigger.get().trigger(player)
            TACZNetworkHandler.sendToPlayer(ServerMessageRefreshRefitScreen(), player)
        }
        return null
    }
}

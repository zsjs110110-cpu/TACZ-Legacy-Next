package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.item.LegacySlotAdapterHelper
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageRefreshRefitScreen
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import io.netty.buffer.ByteBuf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * C2S：设置/清除枪械某槽位的适配器（RES-04/G10，对齐上游 ClientMessageSetSlotAdapter）。
 *
 * 服务端权威校验链（上游 handleServer 语义）：
 * 枪存在 → 未锁定 → 槽位类型被枪允许 → （设适配器）适配器在该枪可用清单且
 * （无附件 或 适配器允许当前附件）→ 写枪 NBT `SlotAdapters`；
 * （清除）当前附件直装不被允许时拒绝（移除会孤儿化不兼容附件）。
 */
public class ClientMessageSetSlotAdapter() : IMessage, IMessageHandler<ClientMessageSetSlotAdapter, IMessage?> {
    internal var gunSlotIndex: Int = -1
    internal var attachmentType: AttachmentType = AttachmentType.NONE
    internal var hasAdapterId: Boolean = false
    internal var adapterId: ResourceLocation? = null

    public constructor(gunSlotIndex: Int, attachmentType: AttachmentType, adapterId: ResourceLocation?) : this() {
        this.gunSlotIndex = gunSlotIndex
        this.attachmentType = attachmentType
        this.hasAdapterId = adapterId != null
        this.adapterId = adapterId
    }

    override fun fromBytes(buf: ByteBuf) {
        gunSlotIndex = buf.readInt()
        attachmentType = AttachmentType.values().getOrElse(buf.readInt()) { AttachmentType.NONE }
        hasAdapterId = buf.readBoolean()
        adapterId = if (hasAdapterId) {
            val raw = ByteBufUtils.readUTF8String(buf)
            if (raw.isBlank() || !raw.contains(':')) {
                null
            } else {
                runCatching { ResourceLocation(raw) }.getOrNull()
            }
        } else {
            null
        }
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(gunSlotIndex)
        buf.writeInt(attachmentType.ordinal)
        buf.writeBoolean(hasAdapterId)
        if (hasAdapterId && adapterId != null) {
            ByteBufUtils.writeUTF8String(buf, requireNotNull(adapterId).toString())
        }
    }

    override fun onMessage(message: ClientMessageSetSlotAdapter, ctx: MessageContext): IMessage? {
        val player: EntityPlayerMP = ctx.serverHandler.player
        player.serverWorld.addScheduledTask {
            fun reject(reason: Int, detail: String) {
                TACZLegacy.logger.warn(
                    "[GunPackRuntime] Set slot adapter rejected: reason={} detail={} gunSlot={} type={} adapter={} player={}.",
                    reason, detail, message.gunSlotIndex, message.attachmentType, message.adapterId, player.name,
                )
                TACZNetworkHandler.sendToPlayer(
                    ServerMessageRefreshRefitScreen().apply { this.reason = reason },
                    player,
                )
            }
            if (message.attachmentType == AttachmentType.NONE) {
                return@addScheduledTask reject(ServerMessageRefreshRefitScreen.REASON_SLOT, "NONE type")
            }
            if (message.gunSlotIndex !in 0 until player.inventory.sizeInventory) {
                return@addScheduledTask reject(ServerMessageRefreshRefitScreen.REASON_SLOT, "slot out of range")
            }
            val gunStack = player.inventory.getStackInSlot(message.gunSlotIndex)
            val gunItem = gunStack.item as? IGun
            if (gunItem == null || gunStack.isEmpty) {
                return@addScheduledTask reject(ServerMessageRefreshRefitScreen.REASON_NOT_FOUND, "no gun in slot")
            }
            if (gunItem.hasAttachmentLock(gunStack)) {
                return@addScheduledTask reject(ServerMessageRefreshRefitScreen.REASON_LOCKED, "attachment locked")
            }
            if (!gunItem.allowAttachmentType(gunStack, message.attachmentType)) {
                return@addScheduledTask reject(ServerMessageRefreshRefitScreen.REASON_INCOMPATIBLE, "type not allowed by gun")
            }
            val attachmentStack = gunItem.getAttachment(gunStack, message.attachmentType)
            val attachmentId = if (attachmentStack.isEmpty) {
                null
            } else {
                gunItem.getAttachmentId(gunStack, message.attachmentType)
            }
            val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
            val adapterId = message.adapterId
            if (adapterId == null) {
                if (attachmentId != null && !LegacySlotAdapterHelper.allowsDirectAttachment(snapshot, gunStack, attachmentId)) {
                    return@addScheduledTask reject(
                        ServerMessageRefreshRefitScreen.REASON_INCOMPATIBLE,
                        "removal would orphan attachment $attachmentId (not direct-allowed)",
                    )
                }
                LegacySlotAdapterHelper.removeSlotAdapter(gunStack, message.attachmentType)
            } else {
                val available = LegacySlotAdapterHelper.getAvailableSlotAdapters(snapshot, gunStack, message.attachmentType)
                val validSelection = available.any { (id, definition) ->
                    id == adapterId && (attachmentId == null || LegacySlotAdapterHelper.adapterAllowsAttachment(snapshot, definition, attachmentId))
                }
                if (!validSelection) {
                    return@addScheduledTask reject(
                        ServerMessageRefreshRefitScreen.REASON_INCOMPATIBLE,
                        "adapter not available for gun/type or incompatible with attachment $attachmentId",
                    )
                }
                LegacySlotAdapterHelper.setSlotAdapter(gunStack, message.attachmentType, adapterId)
            }
            player.inventory.markDirty()
            player.inventoryContainer.detectAndSendChanges()
            TACZNetworkHandler.sendToPlayer(ServerMessageRefreshRefitScreen(), player)
        }
        return null
    }
}

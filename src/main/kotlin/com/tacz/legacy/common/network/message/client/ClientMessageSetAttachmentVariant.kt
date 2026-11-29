package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.item.LegacyVariantHelper
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageRefreshRefitScreen
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import io.netty.buffer.ByteBuf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * C2S：设置/清除枪械上某附件的变体（RES-03/G10，对齐上游 ClientMessageSetAttachmentVariant）。
 *
 * 服务端权威校验链（上游 handleServer 语义）：
 * 枪存在且未锁定 → 附件存在 → 变体存在且 appliesTo 该附件 id → 写/清 NBT "Variant" →
 * 同步容器 + 回发刷新（换装界面）。无效请求一律拒绝并留 WARN，不产生任何变更。
 */
public class ClientMessageSetAttachmentVariant() : IMessage, IMessageHandler<ClientMessageSetAttachmentVariant, IMessage?> {
    internal var gunSlotIndex: Int = -1
    internal var attachmentType: AttachmentType = AttachmentType.NONE
    internal var hasVariantId: Boolean = false
    internal var variantId: ResourceLocation? = null

    public constructor(gunSlotIndex: Int, attachmentType: AttachmentType, variantId: ResourceLocation?) : this() {
        this.gunSlotIndex = gunSlotIndex
        this.attachmentType = attachmentType
        this.hasVariantId = variantId != null
        this.variantId = variantId
    }

    override fun fromBytes(buf: ByteBuf) {
        gunSlotIndex = buf.readInt()
        attachmentType = AttachmentType.values().getOrElse(buf.readInt()) { AttachmentType.NONE }
        hasVariantId = buf.readBoolean()
        variantId = if (hasVariantId) {
            val raw = ByteBufUtils.readUTF8String(buf)
            // 1.12 RL 解析极宽松（空串→"minecraft:"），线格式校验与 LegacyVariantHelper.getVariant 一致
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
        buf.writeBoolean(hasVariantId)
        if (hasVariantId && variantId != null) {
            ByteBufUtils.writeUTF8String(buf, requireNotNull(variantId).toString())
        }
    }

    override fun onMessage(message: ClientMessageSetAttachmentVariant, ctx: MessageContext): IMessage? {
        val player: EntityPlayerMP = ctx.serverHandler.player
        player.serverWorld.addScheduledTask {
            fun reject(reason: Int, detail: String) {
                TACZLegacy.logger.warn(
                    "[GunPackRuntime] Set variant rejected: reason={} detail={} gunSlot={} type={} variant={} player={}.",
                    reason, detail, message.gunSlotIndex, message.attachmentType, message.variantId, player.name,
                )
                TACZNetworkHandler.sendToPlayer(
                    ServerMessageRefreshRefitScreen().apply { this.reason = reason },
                    player,
                )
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
            val attachmentStack = gunItem.getAttachment(gunStack, message.attachmentType)
            if (attachmentStack.isEmpty) {
                return@addScheduledTask reject(ServerMessageRefreshRefitScreen.REASON_NOT_FOUND, "no attachment of type")
            }
            val attachmentId = gunItem.getAttachmentId(gunStack, message.attachmentType)
            val variantId = message.variantId
            if (variantId == null) {
                LegacyVariantHelper.removeVariant(attachmentStack)
            } else {
                val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
                val valid = snapshot.attachmentVariantIndices.containsKey(variantId) &&
                    TACZGunPackPresentation.attachmentVariantAppliesTo(snapshot, variantId, attachmentId)
                if (!valid) {
                    return@addScheduledTask reject(
                        ServerMessageRefreshRefitScreen.REASON_INCOMPATIBLE,
                        "variant not applicable to attachment $attachmentId",
                    )
                }
                LegacyVariantHelper.setVariant(attachmentStack, variantId)
            }
            // 把（可能被改写 NBT 的）附件写回枪上，并同步容器到客户端
            gunItem.installAttachment(gunStack, attachmentStack)
            player.inventory.markDirty()
            player.inventoryContainer.detectAndSendChanges()
            TACZNetworkHandler.sendToPlayer(ServerMessageRefreshRefitScreen(), player)
        }
        return null
    }
}

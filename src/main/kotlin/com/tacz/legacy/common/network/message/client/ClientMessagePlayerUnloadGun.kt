package com.tacz.legacy.common.network.message.client

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageGunUnload
import com.tacz.legacy.common.resource.BoltType
import com.tacz.legacy.common.resource.GunDataAccessor
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.entity.shooter.GunScriptHooks
import io.netty.buffer.ByteBuf
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.util.ResourceLocation
import net.minecraft.util.text.TextComponentTranslation
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * C2S: 主动卸弹请求。对齐上游 ClientMessagePlayerUnloadGun 的服务端校验：
 * 槽位必须仍是当前选中槽、枪械 ID 必须匹配、枪械允许卸弹且非背包直读；
 * 只有实际减少了枪内弹药才回 [ServerMessageGunUnload]。
 */
public class ClientMessagePlayerUnloadGun() : IMessage, IMessageHandler<ClientMessagePlayerUnloadGun, IMessage?> {
    private var slot: Int = -1
    private var gunId: ResourceLocation = ResourceLocation("tacz", "empty")

    public constructor(slot: Int, gunId: ResourceLocation) : this() {
        this.slot = slot
        this.gunId = gunId
    }

    override fun fromBytes(buf: ByteBuf) {
        slot = buf.readInt()
        gunId = ResourceLocation(ByteBufUtils.readUTF8String(buf))
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(slot)
        ByteBufUtils.writeUTF8String(buf, gunId.toString())
    }

    override fun onMessage(message: ClientMessagePlayerUnloadGun, ctx: MessageContext): IMessage? {
        val player: EntityPlayerMP = ctx.serverHandler.player
        ctx.serverHandler.player.serverWorld.addScheduledTask {
            handleUnload(player, message.slot, message.gunId)
        }
        return null
    }

    private fun handleUnload(player: EntityPlayerMP, slot: Int, gunId: ResourceLocation) {
        if (!player.isEntityAlive || player.isSpectator || slot < 0 || slot >= 9 || player.inventory.currentItem != slot) {
            showCannotUnload(player)
            return
        }
        val stack = player.heldItemMainhand
        val iGun = stack.item as? IGun
        if (iGun == null || iGun.getGunId(stack) != gunId) {
            showCannotUnload(player)
            return
        }
        val gunData = GunDataAccessor.getGunData(gunId)
        if (gunData == null) {
            showCannotUnload(player)
            return
        }
        val hasUnloadScript = GunScriptHooks.find(gunData, "unload_ammo") != null
        if (!gunData.canUnloadAmmo(hasUnloadScript) || iGun.useInventoryAmmo(stack)) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.unload.unsupported"), true)
            return
        }
        val barrelCounted = gunData.boltType != BoltType.OPEN_BOLT && iGun.hasBulletInBarrel(stack)
        val ammoBefore = iGun.getCurrentAmmoCount(stack).coerceAtLeast(0) + if (barrelCounted) 1 else 0
        if (ammoBefore == 0) {
            player.sendStatusMessage(TextComponentTranslation("message.tacz.unload.no_ammo"), true)
            return
        }

        IGunOperator.fromLivingEntity(player).unloadAmmo()
        player.inventoryContainer.detectAndSendChanges()

        val ammoAfter = iGun.getCurrentAmmoCount(stack).coerceAtLeast(0) +
            if (gunData.boltType != BoltType.OPEN_BOLT && iGun.hasBulletInBarrel(stack)) 1 else 0
        if (ammoAfter < ammoBefore) {
            val displayId = TACZGunPackPresentation.resolveGunDisplayId(TACZGunPackRuntimeRegistry.getSnapshot(), gunId)
                ?: com.tacz.legacy.api.DefaultAssets.DEFAULT_GUN_DISPLAY_ID
            TACZNetworkHandler.sendToPlayer(ServerMessageGunUnload(gunId, displayId), player)
        } else {
            showCannotUnload(player)
        }
    }

    private fun showCannotUnload(player: EntityPlayerMP) {
        player.sendStatusMessage(TextComponentTranslation("message.tacz.unload.cannot"), true)
    }
}

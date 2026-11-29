package com.tacz.legacy.common.inventory

import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.init.SoundEvents
import net.minecraft.item.ItemStack
import net.minecraft.util.SoundCategory
import net.minecraft.util.text.TextComponentTranslation

/**
 * S5.3：弹药库与弹药箱的右键交互（上游 AmmoStorageInteractionHelper 的 1.12.2 等价）。
 */
internal object LegacyAmmoStorageInteractionHelper {

    /** 卸箱：弹药箱内容塞进弹药库，剩余量写回箱子。返回 true 表示交互已消费。 */
    fun unloadAmmoBox(
        storage: AmmoStorageTileEntity,
        boxStack: ItemStack,
        ammoBox: com.tacz.legacy.api.item.IAmmoBox,
        player: EntityPlayer,
    ): Boolean {
        if (ammoBox.isAllTypeCreative(boxStack) || ammoBox.isCreative(boxStack)) {
            return true
        }
        val ammoId = ammoBox.getAmmoId(boxStack)
        val count = ammoBox.getAmmoCount(boxStack)
        if (ammoId == DefaultAssets.EMPTY_AMMO_ID || count <= 0) {
            return true
        }
        val ammoStack = LegacyAmmoStorageHelper.createAmmoStack(ammoId, count)
        val inserted = storage.insertAmmo(ammoStack, simulate = false)
        if (inserted <= 0) {
            return true
        }
        val remaining = count - inserted
        ammoBox.setAmmoCount(boxStack, remaining)
        if (remaining <= 0) {
            ammoBox.setAmmoId(boxStack, DefaultAssets.EMPTY_AMMO_ID)
        }
        actionbar(player, "message.tacz.ammo_storage.unloaded", ammoStack.displayName, inserted)
        player.world.playSound(
            null as EntityPlayer?, player.position,
            SoundEvents.ENTITY_ITEM_PICKUP, SoundCategory.PLAYERS, 0.8f, 1.0f,
        )
        return true
    }

    /** 在动作栏（actionbar）显示一条本地化消息（1.12.2 等价 displayClientMessage(..., true)）。 */
    fun actionbar(player: EntityPlayer, key: String, vararg args: Any) {
        val text = TextComponentTranslation(key, *args)
        if (player.world.isRemote) {
            // 客户端：直接走原版聊天栏覆盖层。
            net.minecraft.client.Minecraft.getMinecraft().ingameGUI.setOverlayMessage(text, false)
        } else {
            player.sendStatusMessage(text, true)
        }
    }
}

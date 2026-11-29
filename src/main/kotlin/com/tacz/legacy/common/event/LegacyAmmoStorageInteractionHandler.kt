package com.tacz.legacy.common.event

import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.common.block.LegacyAmmoStorageBlock
import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import com.tacz.legacy.common.inventory.LegacyAmmoStorageInteractionHelper
import net.minecraft.util.EnumActionResult
import net.minecraft.util.EnumHand
import net.minecraftforge.event.entity.player.PlayerInteractEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/**
 * EV-04：弹药库潜行卸箱必须在 1.12 的 sneak-bypass 判定**之前**拦截。
 *
 * 1.12 `PlayerInteractionManager` 在潜行且手持物品 `doesSneakBypassUse=false` 时
 * 根本不会调用 `Block#onBlockActivated`，所以旧实现把卸箱放在 onBlockActivated 里
 * 永远走不到。上游用 `PlayerInteractEvent.RightClickBlock`（LOW）先处理：
 * 仅主手、仅潜行、仅 IAmmoBox、仅弹药库方块；客户端取消并返回 SUCCESS 以保留挥手反馈，
 * 服务端执行卸箱后取消。非潜行/非弹药箱仍走方块激活（装填或打开 GUI）。
 */
internal object LegacyAmmoStorageInteractionHandler {

    @SubscribeEvent(priority = EventPriority.LOW)
    fun onRightClickBlock(event: PlayerInteractEvent.RightClickBlock) {
        if (event.hand != EnumHand.MAIN_HAND) {
            return
        }
        val player = event.entityPlayer ?: return
        if (!player.isSneaking) {
            return
        }
        val held = event.itemStack
        val ammoBox = held.item as? IAmmoBox ?: return
        if (event.world.getBlockState(event.pos).block !is LegacyAmmoStorageBlock) {
            return
        }
        if (event.world.isRemote) {
            event.cancellationResult = EnumActionResult.SUCCESS
            event.isCanceled = true
            return
        }
        val storage = event.world.getTileEntity(event.pos) as? AmmoStorageTileEntity ?: return
        LegacyAmmoStorageInteractionHelper.unloadAmmoBox(storage, held, ammoBox, player)
        event.cancellationResult = EnumActionResult.SUCCESS
        event.isCanceled = true
    }
}

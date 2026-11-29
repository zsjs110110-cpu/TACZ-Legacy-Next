package com.tacz.legacy.common.event

import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import com.tacz.legacy.common.block.LegacyGunDisplayCaseSlotHelper
import com.tacz.legacy.common.block.LegacyGunPegboardBlock
import com.tacz.legacy.common.block.LegacyGunPegboardSlotHelper
import com.tacz.legacy.common.block.entity.GunDisplayCaseTileEntity
import com.tacz.legacy.common.block.entity.GunPegboardTileEntity
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.init.SoundEvents
import net.minecraft.network.play.server.SPacketBlockChange
import net.minecraft.util.SoundCategory
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d
import net.minecraft.world.World
import net.minecraftforge.event.entity.player.PlayerInteractEvent
import net.minecraftforge.event.world.BlockEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/**
 * EV-05：展示柜/挂板的左键取物。
 *
 * 上游由 `GunDisplayCaseInteractionEvent/GunPegboardInteractionEvent` 的 LeftClickBlock 处理。
 * 1.12 有两条路径必须同时覆盖：
 * - 生存：服务端 `PlayerInteractionManager.onBlockClicked` 会发 LeftClickBlock，可直接取消；
 * - 创造：客户端先发 START_DESTROY_BLOCK，服务端 `tryHarvestBlock` 不经过 onBlockClicked，
 *   因此只靠 LeftClickBlock 拦不住。补充服务端 `BlockEvent.BreakEvent`：命中有效槽位且有物品时
 *   取消破坏并取物，同时给玩家补发方块变更包，撤销客户端预测的破坏。
 *
 * 创造模式只移出到背包（removeItem），创造+潜行/生存则掉落（dropItem），与上游一致。
 */
internal object LegacyGunDisplayInteractionHandler {

    // HIGHEST：必须早于 PreventGunLeftClickHandler（持枪左键全局取消）——
    // 否则持枪点展示柜/挂板时事件已被取消，Forge 不再调用本监听器，取物永远不触发。
    @SubscribeEvent(priority = net.minecraftforge.fml.common.eventhandler.EventPriority.HIGHEST)
    fun onLeftClickBlock(event: PlayerInteractEvent.LeftClickBlock) {
        val player = event.entityPlayer ?: return
        val hitVec = event.hitVec ?: return
        debugLog(event.world, "LeftClickBlock", event.pos, hitVec)
        if (retrieveFromHit(event.world, event.pos, player, hitVec)) {
            event.isCanceled = true
        }
    }

    private fun debugLog(world: World, source: String, pos: BlockPos, hitVec: Vec3d) {
        if (!com.tacz.legacy.common.foundation.TaczDebugState.enabled) {
            return
        }
        com.tacz.legacy.TACZLegacy.logger.info(
            "[EV05] {} side={} pos={} hit=({},{},{}) block={}",
            source,
            if (world.isRemote) "client" else "server",
            pos,
            hitVec.x, hitVec.y, hitVec.z,
            world.getBlockState(pos).block.registryName,
        )
    }

    @SubscribeEvent
    fun onBlockBreak(event: BlockEvent.BreakEvent) {
        val player = event.player ?: return
        val world = player.world ?: return
        val pos = event.pos
        val state = event.state
        val hit = rayTraceBlock(player, world, pos) ?: return
        debugLog(world, "BreakEvent", pos, hit)
        if (retrieveFromHit(world, pos, player, hit)) {
            event.isCanceled = true
            // 创造模式客户端已预测移除方块；取消后补发方块变更，避免客户端留下空气。
            (player as? EntityPlayerMP)?.connection?.sendPacket(SPacketBlockChange(world, pos))
        }
    }

    /** 从眼睛沿视线做一次方块射线，用于 BreakEvent（该事件本身不带 hitVec）。 */
    private fun rayTraceBlock(player: EntityPlayer, world: World, pos: BlockPos): Vec3d? {
        val eye = player.getPositionEyes(1.0f)
        val end = eye.add(player.getLook(1.0f).scale(6.0))
        val hit = world.rayTraceBlocks(eye, end, false, true, false) ?: return null
        if (hit.blockPos != pos) {
            return null
        }
        return hit.hitVec
    }

    /** 命中有效槽位且有物品时取物；返回 true 表示本次点击应被消费。 */
    private fun retrieveFromHit(world: World, pos: BlockPos, player: EntityPlayer, hitVec: Vec3d): Boolean {
        val state = world.getBlockState(pos)
        return when (state.block) {
            is LegacyGunDisplayCaseBlock -> retrieveDisplayCase(world, pos, state, player, hitVec)
            is LegacyGunPegboardBlock -> retrievePegboard(world, pos, state, player, hitVec)
            else -> false
        }
    }

    private fun retrieveDisplayCase(
        world: World,
        pos: BlockPos,
        state: IBlockState,
        player: EntityPlayer,
        hitVec: Vec3d,
    ): Boolean {
        if (state.getValue(LegacyGunDisplayCaseBlock.LOCKED)) {
            return false
        }
        val slot = LegacyGunDisplayCaseSlotHelper.getSlot(state, pos, hitVec)
        if (slot < 0) {
            return false
        }
        val tile = world.getTileEntity(pos) as? GunDisplayCaseTileEntity ?: return false
        if (tile.getItem(slot).isEmpty) {
            return false
        }
        if (world.isRemote) {
            return true
        }
        val shouldDrop = !player.capabilities.isCreativeMode || player.isSneaking
        val changed = if (shouldDrop) tile.dropItem(slot) else tile.removeItem(slot)
        if (changed) {
            world.playSound(null as EntityPlayer?, pos, SoundEvents.ENTITY_ITEMFRAME_REMOVE_ITEM, SoundCategory.BLOCKS, 1.0f, 1.0f)
        }
        return true
    }

    private fun retrievePegboard(
        world: World,
        pos: BlockPos,
        state: IBlockState,
        player: EntityPlayer,
        hitVec: Vec3d,
    ): Boolean {
        val slot = LegacyGunPegboardSlotHelper.getSlot(state, pos, hitVec)
        if (com.tacz.legacy.common.foundation.TaczDebugState.enabled && !world.isRemote) {
            com.tacz.legacy.TACZLegacy.logger.info("[EV05] pegboard slot={} (hit=({},{},{}))", slot, hitVec.x, hitVec.y, hitVec.z)
        }
        if (slot < 0) {
            return false
        }
        val tile = world.getTileEntity(pos) as? GunPegboardTileEntity ?: return false
        val stored = tile.getItem(slot)
        if (stored == null || stored.isEmpty) {
            return false
        }
        if (world.isRemote) {
            return true
        }
        val shouldDrop = !player.capabilities.isCreativeMode || player.isSneaking
        if (shouldDrop) {
            tile.dropItem(slot)
        } else {
            tile.removeItem(slot)
        }
        world.playSound(null as EntityPlayer?, pos, SoundEvents.ENTITY_ITEMFRAME_REMOVE_ITEM, SoundCategory.BLOCKS, 1.0f, 1.0f)
        return true
    }
}

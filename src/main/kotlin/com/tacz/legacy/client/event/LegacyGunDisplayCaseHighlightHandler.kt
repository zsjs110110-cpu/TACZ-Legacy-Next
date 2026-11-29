package com.tacz.legacy.client.event

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import com.tacz.legacy.common.block.LegacyGunDisplayCaseSlotHelper
import com.tacz.legacy.common.block.entity.GunDisplayCaseTileEntity
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderGlobal
import net.minecraft.util.math.RayTraceResult
import net.minecraftforge.client.event.DrawBlockHighlightEvent
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import org.lwjgl.opengl.GL11

@Mod.EventBusSubscriber(modid = TACZLegacy.MOD_ID, value = [Side.CLIENT])
internal object LegacyGunDisplayCaseHighlightHandler {
    @JvmStatic
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public fun onDrawBlockHighlight(event: DrawBlockHighlightEvent) {
        val player = event.player
        val target = event.target ?: return
        if (event.subID != 0 || player.isSpectator || target.typeOfHit != RayTraceResult.Type.BLOCK) return

        val pos = target.blockPos ?: return
        val world = player.world
        val state = world.getBlockState(pos)
        if (state.block !is LegacyGunDisplayCaseBlock || state.getValue(LegacyGunDisplayCaseBlock.LOCKED)) return
        if (!world.worldBorder.contains(pos)) return

        val displayCase = world.getTileEntity(pos) as? GunDisplayCaseTileEntity
        val occupied = { slot: Int -> displayCase?.getItem(slot)?.isEmpty == false }
        val slots = if (player.isSneaking) {
            (0 until LegacyGunDisplayCaseSlotHelper.SLOT_COUNT).filter(occupied)
        } else {
            val slot = LegacyGunDisplayCaseSlotHelper.getSlot(state, pos, target.hitVec)
            if (slot < 0) return
            listOf(slot)
        }
        if (slots.isEmpty()) return

        val partialTicks = event.partialTicks.toDouble()
        val x = player.lastTickPosX + (player.posX - player.lastTickPosX) * partialTicks
        val y = player.lastTickPosY + (player.posY - player.lastTickPosY) * partialTicks
        val z = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partialTicks

        val textured = GL11.glIsEnabled(GL11.GL_TEXTURE_2D)
        val depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST)
        val depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)
        val lineWidth = GL11.glGetFloat(GL11.GL_LINE_WIDTH)
        try {
            GlStateManager.disableTexture2D()
            GlStateManager.disableDepth()
            GlStateManager.depthMask(false)
            GlStateManager.glLineWidth(2.0f)
            for (slot in slots) {
                val box = LegacyGunDisplayCaseSlotHelper.getSlotAabb(state, pos, slot).offset(-x, -y, -z)
                val green = if (occupied(slot)) 0.0f else 1.0f
                RenderGlobal.drawSelectionBoundingBox(box, 1.0f, green, 0.0f, 1.0f)
            }
        } finally {
            GlStateManager.glLineWidth(lineWidth)
            GlStateManager.depthMask(depthWrite)
            if (depthTest) GlStateManager.enableDepth()
            if (textured) GlStateManager.enableTexture2D()
        }
    }
}

package com.tacz.legacy.client.event

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.block.LegacyGunPegboardBlock
import com.tacz.legacy.common.block.LegacyGunPegboardSlotHelper
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderGlobal
import net.minecraft.util.math.RayTraceResult
import net.minecraftforge.client.event.DrawBlockHighlightEvent
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL14

@Mod.EventBusSubscriber(modid = TACZLegacy.MOD_ID, value = [Side.CLIENT])
internal object LegacyGunPegboardHighlightHandler {
    @JvmStatic
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public fun onDrawBlockHighlight(event: DrawBlockHighlightEvent) {
        val player = event.player
        val target = event.target ?: return
        if (event.subID != 0 || player.isSpectator || target.typeOfHit != RayTraceResult.Type.BLOCK) return

        val pos = target.blockPos ?: return
        val world = player.world
        val state = world.getBlockState(pos)
        if (state.block !is LegacyGunPegboardBlock || !world.worldBorder.contains(pos)) return
        val slot = LegacyGunPegboardSlotHelper.getDisplaySlot(state, pos, target)
        if (slot < 0) return

        // Use the same interpolated camera origin and line style as RenderGlobal.drawSelectionBox.
        val partialTicks = event.partialTicks.toDouble()
        val x = player.lastTickPosX + (player.posX - player.lastTickPosX) * partialTicks
        val y = player.lastTickPosY + (player.posY - player.lastTickPosY) * partialTicks
        val z = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partialTicks
        val box = LegacyGunPegboardSlotHelper.getSlotAabb(state, pos, slot).offset(-x, -y, -z)

        val blending = GL11.glIsEnabled(GL11.GL_BLEND)
        val textured = GL11.glIsEnabled(GL11.GL_TEXTURE_2D)
        val depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)
        val lineWidth = GL11.glGetFloat(GL11.GL_LINE_WIDTH)
        val sourceRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB)
        val destinationRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB)
        val sourceAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA)
        val destinationAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA)
        try {
            GlStateManager.enableBlend()
            GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO,
            )
            GlStateManager.glLineWidth(2.0f)
            GlStateManager.disableTexture2D()
            GlStateManager.depthMask(false)
            RenderGlobal.drawSelectionBoundingBox(box, 0.0f, 0.0f, 0.0f, 0.4f)
        } finally {
            if (textured) GlStateManager.enableTexture2D()
            GlStateManager.depthMask(depthWrite)
            GlStateManager.glLineWidth(lineWidth)
            GlStateManager.tryBlendFuncSeparate(sourceRgb, destinationRgb, sourceAlpha, destinationAlpha)
            if (blending) GlStateManager.enableBlend() else GlStateManager.disableBlend()
        }
        event.isCanceled = true
    }
}

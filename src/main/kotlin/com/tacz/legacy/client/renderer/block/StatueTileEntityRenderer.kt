package com.tacz.legacy.client.renderer.block

import com.tacz.legacy.client.model.LegacyBuiltinBedrockModel
import com.tacz.legacy.common.block.LegacyStatueBlock
import com.tacz.legacy.common.block.TargetLogic
import com.tacz.legacy.common.block.entity.StatueTileEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer
import net.minecraft.item.ItemStack
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 石像 TESR（上游 StatueRenderer 的 1.12.2 版）。
 *
 * 渲染 statue 模型后，在模型前方按 FIXED 变换渲染存储的枪械，并做 500ms 周期的上下浮动。
 * 1.12.2 固定管线的半透明排序与 1.20 RenderType 不完全等价，按降级记录。
 */
@SideOnly(Side.CLIENT)
internal class StatueTileEntityRenderer : TileEntitySpecialRenderer<StatueTileEntity>() {

    override fun render(
        te: StatueTileEntity,
        x: Double,
        y: Double,
        z: Double,
        partialTicks: Float,
        destroyStage: Int,
        alpha: Float,
    ) {
        val world = te.world ?: return
        val state = world.getBlockState(te.pos)
        val block = state.block as? LegacyStatueBlock ?: return
        val model = LegacyBuiltinBedrockModel.get(LegacyBuiltinBedrockModel.STATUE) ?: return
        val facing = state.getValue(LegacyStatueBlock.FACING)

        GlStateManager.pushMatrix()
        GlStateManager.translate(x + 0.5, y + 1.5, z + 0.5)
        GlStateManager.rotate(TargetLogic.statueYawDegrees(facing.horizontalIndex), 0f, 1f, 0f)
        GlStateManager.rotate(180f, 0f, 0f, 1f)

        Minecraft.getMinecraft().textureManager.bindTexture(LegacyBuiltinBedrockModel.STATUE_TEXTURE)
        GlStateManager.enableLighting()
        GlStateManager.enableRescaleNormal()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ZERO,
        )
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f)
        model.render()
        GlStateManager.disableBlend()

        val stack: ItemStack = te.storedItem
        if (!stack.isEmpty) {
            GlStateManager.pushMatrix()
            GlStateManager.scale(0.5f, 0.5f, 0.5f)
            GlStateManager.translate(0.0, -0.875, -1.2)
            GlStateManager.rotate(180f, 0f, 1f, 0f)
            GlStateManager.translate(0.0, TargetLogic.statueBob(System.currentTimeMillis().toDouble()), 0.0)

            val previousBrightnessX = OpenGlHelper.lastBrightnessX
            val previousBrightnessY = OpenGlHelper.lastBrightnessY
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0f, 240.0f)
            GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f)
            Minecraft.getMinecraft().renderItem.renderItem(
                stack,
                net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType.FIXED,
            )
            OpenGlHelper.setLightmapTextureCoords(
                OpenGlHelper.lightmapTexUnit,
                previousBrightnessX,
                previousBrightnessY,
            )
            GlStateManager.popMatrix()
        }

        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
    }

    override fun isGlobalRenderer(te: StatueTileEntity): Boolean = true
}

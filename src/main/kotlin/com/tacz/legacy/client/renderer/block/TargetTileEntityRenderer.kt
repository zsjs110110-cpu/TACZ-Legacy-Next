package com.tacz.legacy.client.renderer.block

import com.tacz.legacy.client.model.LegacyBuiltinBedrockModel
import com.tacz.legacy.client.renderer.LegacySkinResolver
import com.tacz.legacy.common.block.LegacyTargetBlock
import com.tacz.legacy.common.block.TargetLogic
import com.tacz.legacy.common.block.entity.TargetTileEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 靶子 TESR（上游 TargetRenderer 的 1.12.2 版）。
 *
 * 只在下半格 TE 上渲染：模型原点平移 (0.5, 0.225, 0.5)，按 facing 旋转后再绕 Z 翻 180°，
 * 最后平移到上游的模型原点。命中时 `target_upper` 骨骼绕 X 轴倒下；命名靶子额外渲染头颅。
 */
@SideOnly(Side.CLIENT)
internal class TargetTileEntityRenderer : TileEntitySpecialRenderer<TargetTileEntity>() {

    override fun render(
        te: TargetTileEntity,
        x: Double,
        y: Double,
        z: Double,
        partialTicks: Float,
        destroyStage: Int,
        alpha: Float,
    ) {
        val world = te.world ?: return
        val state = world.getBlockState(te.pos)
        val block = state.block as? LegacyTargetBlock ?: return
        val model = LegacyBuiltinBedrockModel.get(LegacyBuiltinBedrockModel.TARGET) ?: return
        val facing = state.getValue(LegacyTargetBlock.FACING)
        val upper = model.getNode("target_upper")
        val head = model.getNode("head")
        val tiltRadians = TargetLogic.targetUpperRadians(partialTicks, te.oRot, te.rot)
        upper?.xRot = tiltRadians
        head?.visible = false

        GlStateManager.pushMatrix()
        GlStateManager.translate(x + 0.5, y + 0.225, z + 0.5)
        GlStateManager.rotate(TargetLogic.targetYawDegrees(facing.horizontalIndex), 0f, 1f, 0f)
        GlStateManager.rotate(180f, 0f, 0f, 1f)
        GlStateManager.translate(0.0, -1.275, 0.0125)

        Minecraft.getMinecraft().textureManager.bindTexture(LegacyBuiltinBedrockModel.TARGET_TEXTURE)
        GlStateManager.enableLighting()
        GlStateManager.enableRescaleNormal()
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f)
        model.render()

        val owner = te.ownerName
        if (!owner.isNullOrEmpty() && head != null) {
            GlStateManager.pushMatrix()
            GlStateManager.translate(0.0, 1.25, 0.0)
            GlStateManager.rotate(Math.toDegrees(tiltRadians.toDouble()).toFloat(), 1f, 0f, 0f)
            Minecraft.getMinecraft().textureManager.bindTexture(LegacySkinResolver.resolve(owner))
            head.visible = true
            head.render()
            GlStateManager.popMatrix()
        }

        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
    }

    override fun isGlobalRenderer(te: TargetTileEntity): Boolean = true
}

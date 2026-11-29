package com.tacz.legacy.client.renderer.entity

import com.tacz.legacy.client.model.LegacyBuiltinBedrockModel
import com.tacz.legacy.client.renderer.LegacySkinResolver
import com.tacz.legacy.common.block.TargetLogic
import com.tacz.legacy.common.entity.TargetMinecartEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.entity.Render
import net.minecraft.client.renderer.entity.RenderManager
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 靶车渲染器（上游 TargetMinecartRenderer 的 1.12.2 版）。
 *
 * 不使用原版矿车模型：直接渲染 target_minecart bedrock 模型；命名靶车在模型上叠加玩家头颅。
 */
@SideOnly(Side.CLIENT)
internal class TargetMinecartRenderer(renderManager: RenderManager) :
    Render<TargetMinecartEntity>(renderManager) {

    init {
        shadowSize = 0.25f
    }

    override fun getEntityTexture(entity: TargetMinecartEntity): ResourceLocation =
        LegacyBuiltinBedrockModel.TARGET_MINECART_TEXTURE

    override fun doRender(
        entity: TargetMinecartEntity,
        x: Double,
        y: Double,
        z: Double,
        entityYaw: Float,
        partialTicks: Float,
    ) {
        val model = LegacyBuiltinBedrockModel.get(LegacyBuiltinBedrockModel.TARGET_MINECART) ?: return
        val head = model.getNode("head")
        val head2 = model.getNode("head2")
        head?.visible = false
        head2?.visible = false

        GlStateManager.pushMatrix()
        GlStateManager.translate(x, y + 0.375, z)
        GlStateManager.rotate(TargetLogic.minecartYawDegrees(entityYaw), 0f, 1f, 0f)
        GlStateManager.translate(0.5, 1.875, 0.5)
        GlStateManager.scale(1.5f, 1.5f, 1.5f)
        GlStateManager.rotate(180f, 0f, 0f, 1f)
        GlStateManager.rotate(90f, 0f, 1f, 0f)

        Minecraft.getMinecraft().textureManager.bindTexture(LegacyBuiltinBedrockModel.TARGET_MINECART_TEXTURE)
        GlStateManager.enableLighting()
        GlStateManager.enableRescaleNormal()
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f)
        model.render()

        val name = entity.profileRenderName
        if (!name.isNullOrEmpty()) {
            GlStateManager.translate(0.0, 1.0, -0.28125)
            Minecraft.getMinecraft().textureManager.bindTexture(LegacySkinResolver.resolve(name))
            if (head != null) {
                head.visible = true
                head.render()
            }
            if (head2 != null) {
                head2.visible = true
                GlStateManager.translate(0.0, 0.0, 0.01)
                head2.render()
            }
        }

        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
    }
}

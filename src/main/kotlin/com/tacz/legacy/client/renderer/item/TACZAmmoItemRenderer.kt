package com.tacz.legacy.client.renderer.item

import com.tacz.legacy.api.item.IAmmo
import com.tacz.legacy.client.model.SlotModel
import com.tacz.legacy.client.model.TACZPerspectiveAwareBakedModel
import com.tacz.legacy.client.model.bedrock.BedrockPart
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.TransformScale
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoDisplay
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoTransform
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZMissingIdReporter
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.block.model.ItemCameraTransforms
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType
import net.minecraft.client.renderer.tileentity.TileEntityItemStackRenderer
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.joml.Vector3f

/**
 * TEISR for ammo items.
 *
 * Context-aware via [TACZPerspectiveAwareBakedModel]:
 * - **Item presentation contexts** (GUI, dropped, fixed, head) → flat slot texture
 * - **Hand / 3D contexts** → bedrock model with positioning and scale transforms
 */
@SideOnly(Side.CLIENT)
internal object TACZAmmoItemRenderer : TileEntityItemStackRenderer() {
    private val SLOT_MODEL = SlotModel()

    override fun renderByItem(stack: ItemStack) {
        renderByItem(stack, 1.0f)
    }

    override fun renderByItem(stack: ItemStack, partialTicks: Float) {
        val item = stack.item
        if (item !is IAmmo) return

        val ammoId = item.getAmmoId(stack)
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()

        val displayId = TACZGunPackPresentation.resolveAmmoDisplayId(snapshot, ammoId)
            ?: run {
                TACZMissingIdReporter.report("ammo display", ammoId, "ammo item renderer")
                return
            }
        val display: AmmoDisplay = TACZClientAssetManager.getAmmoDisplay(displayId) ?: return

        val transformType = TACZPerspectiveAwareBakedModel.getCurrentTransformType()

        // Item presentation contexts → always use flat slot texture
        if (TACZPerspectiveAwareBakedModel.isItemPresentationContext(transformType)) {
            renderSlotTexture(display)
            return
        }

        // Hand / 3D contexts → try 3D model, else fall back to slot
        val modelLoc: ResourceLocation? = display.modelLocation
        val textureLoc: ResourceLocation? = display.modelTexture
        val modelData = if (modelLoc != null) TACZClientAssetManager.getModel(modelLoc) else null
        // CL18：用 BedrockAmmoModel 保留 thirdperson_hand 定位节点路径
        val model: com.tacz.legacy.client.model.BedrockAmmoModel? =
            if (modelData != null) com.tacz.legacy.client.model.BedrockAmmoModel(modelData.pojo, modelData.version) else null
        val registeredTexture: ResourceLocation? = if (textureLoc != null) TACZClientAssetManager.getTextureLocation(textureLoc) else null

        if (model == null || registeredTexture == null) {
            renderSlotTexture(display)
            return
        }

        GlStateManager.pushMatrix()
        Minecraft.getMinecraft().textureManager.bindTexture(registeredTexture)

        GlStateManager.translate(0.5f, 2.0f, 0.5f)
        GlStateManager.scale(-1f, -1f, 1f)

        val transform: AmmoTransform = display.transform ?: AmmoTransform.getDefault()
        val scale: TransformScale? = transform.scale
        applyScaleTransform(transformType, scale)
        applyThirdPersonPositioning(transformType, scale, model)

        GlStateManager.enableLighting()
        GlStateManager.enableRescaleNormal()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ZERO,
        )

        model.render()

        GlStateManager.disableBlend()
        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
    }

    private fun renderSlotTexture(display: AmmoDisplay) {
        val slotTexLoc = display.slotTextureLocation ?: return
        val registeredSlot = TACZClientAssetManager.getTextureLocation(slotTexLoc) ?: return
        Minecraft.getMinecraft().textureManager.bindTexture(registeredSlot)

        GlStateManager.pushMatrix()
        // GUI 矩阵带竖直翻转需 Z180 抵消；FIXED（挂板/展示柜）无翻转，任何 180° 旋转都会留面内旋转/镜像，
        // 只做平移把四边形落进 [0,1] 物品空间（双面四边形由背面剔除自选朝向面）。
        if (TACZPerspectiveAwareBakedModel.getCurrentTransformType() == ItemCameraTransforms.TransformType.FIXED) {
            // 世界展示无 GUI 的竖直翻转：只平移落进 [0,1] 物品空间。残留取向差（相对 GUI 图标竖直翻转）
            // 源于 SlotModel 双面 UV 结构，归 S7 视觉批（上游板面为 3D 枪模，平面图标本属 A 类偏差）。
            GlStateManager.translate(0.5f, -0.5f, 0.5f)
        } else {
            GlStateManager.translate(0.5f, 1.5f, 0.5f)
            GlStateManager.rotate(180f, 0f, 0f, 1f)
        }

        // GUI 中的槽位贴图是平面图标，应与原版 2D 物品一样不受光照影响，否则会显得发暗
        if (TACZPerspectiveAwareBakedModel.getCurrentTransformType() == ItemCameraTransforms.TransformType.GUI) {
            GlStateManager.disableLighting()
        } else {
            GlStateManager.enableLighting()
        }
        GlStateManager.enableRescaleNormal()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ZERO,
        )

        SLOT_MODEL.render()

        GlStateManager.disableBlend()
        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
    }

    private fun applyScaleTransform(transformType: TransformType, scale: TransformScale?) {
        if (scale == null) return
        val v: Vector3f = when (transformType) {
            TransformType.FIXED -> scale.fixed
            TransformType.GROUND -> scale.ground
            TransformType.THIRD_PERSON_RIGHT_HAND,
            TransformType.THIRD_PERSON_LEFT_HAND -> scale.thirdPerson
            else -> scale.thirdPerson
        } ?: return
        GlStateManager.translate(0f, 1.5f, 0f)
        GlStateManager.scale(v.x(), v.y(), v.z())
        GlStateManager.translate(0f, -1.5f, 0f)
    }

    /**
     * CL18：弹药模型的 thirdperson_hand 定位节点逆变换（与枪械 renderer 同构）。
     * 只在第三人称手部上下文应用；FIXED/GROUND 在本侧走平面图标（已登记差异）。
     */
    private fun applyThirdPersonPositioning(
        transformType: TransformType,
        scale: TransformScale?,
        model: com.tacz.legacy.client.model.BedrockAmmoModel,
    ) {
        if (transformType != TransformType.THIRD_PERSON_RIGHT_HAND &&
            transformType != TransformType.THIRD_PERSON_LEFT_HAND
        ) {
            return
        }
        val nodePath: List<BedrockPart>? = model.thirdPersonHandOriginPath
        if (nodePath.isNullOrEmpty()) {
            return
        }
        val vector: Vector3f = scale?.thirdPerson ?: Vector3f(1f, 1f, 1f)
        if (vector.x() == 0f || vector.y() == 0f || vector.z() == 0f) {
            return
        }
        // A04：上游 SbmGunTransforms 语义对齐（与 TACZGunItemRenderer 同款公式，推导见 LegacyPositioningMath）。
        val positioned = LegacyPositioningMath.buildPositioningMatrix(nodePath, vector)

        POSITIONING_BUFFER.clear()
        positioned.get(POSITIONING_BUFFER)
        POSITIONING_BUFFER.rewind()
        org.lwjgl.opengl.GL11.glMultMatrix(POSITIONING_BUFFER)
    }

    private val POSITIONING_BUFFER = org.lwjgl.BufferUtils.createFloatBuffer(16)
}

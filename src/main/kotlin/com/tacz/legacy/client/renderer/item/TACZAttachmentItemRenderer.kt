package com.tacz.legacy.client.renderer.item

import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.client.model.BedrockAttachmentModel
import com.tacz.legacy.client.model.SlotModel
import com.tacz.legacy.client.model.TACZPerspectiveAwareBakedModel
import com.tacz.legacy.client.renderer.LegacyRenderDistance
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.display.attachment.AttachmentDisplay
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

/**
 * TEISR for attachment items.
 *
 * Context-aware via [TACZPerspectiveAwareBakedModel]:
 * - **Item presentation contexts** (GUI, dropped, fixed, head) → flat slot texture
 * - **Hand / 3D contexts** → bedrock model
 */
@SideOnly(Side.CLIENT)
internal object TACZAttachmentItemRenderer : TileEntityItemStackRenderer() {
    private val SLOT_MODEL = SlotModel()

    override fun renderByItem(stack: ItemStack) {
        renderByItem(stack, 1.0f)
    }

    override fun renderByItem(stack: ItemStack, partialTicks: Float) {
        val item = stack.item
        if (item !is IAttachment) return

        val attachmentId = item.getAttachmentId(stack)
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()

        val displayId = TACZGunPackPresentation.resolveAttachmentDisplayId(snapshot, attachmentId)
            ?: run {
                TACZMissingIdReporter.report("attachment display", attachmentId, "attachment item renderer")
                return
            }
        val display: AttachmentDisplay = TACZClientAssetManager.getAttachmentDisplay(displayId) ?: return

        val transformType = TACZPerspectiveAwareBakedModel.getCurrentTransformType()

        // Item presentation contexts → always use flat slot texture。
        // 注意：GUI 渲染走 ItemRenderer.renderItemModelIntoGUI，该路径不调用 handleCameraTransforms，
        // 因此 currentTransformType 可能是上一次渲染遗留的值（如 FIRST_PERSON），仅凭它判断会把瞄具
        // 当成 3D 上下文渲染，division 骨骼（黑色遮罩+十字分划）就会出现在 GUI 里。
        // 用 currentScreen 兜底：GUI 内一律走平面槽位贴图。
        val inGui = Minecraft.getMinecraft().currentScreen != null
        if (inGui || TACZPerspectiveAwareBakedModel.isItemPresentationContext(transformType)) {
            renderSlotTexture(display)
            return
        }

        // Hand / 3D contexts → try 3D model, else fall back to slot
        // 必须走 ClientAttachmentIndex 里的 BedrockAttachmentModel：其构造器会隐藏 division
        // 等光学节点，裸 BedrockModel 会把黑色遮罩和十字分划当普通几何体全量渲染出来
        val index = TACZClientAssetManager.getAttachmentIndex(attachmentId)
        val model: BedrockAttachmentModel? = index?.attachmentModel
        val textureLoc: ResourceLocation? = index?.modelTexture
        val registeredTexture: ResourceLocation? = if (textureLoc != null) TACZClientAssetManager.getTextureLocation(textureLoc) else null

        if (model == null || registeredTexture == null) {
            renderSlotTexture(display)
            return
        }

        // S4.3：配件物品形态的 LOD 切换（对齐上游 AttachmentItemRenderer：
        // lodModel 就绪、非第一人称、距离超过 GunLodRenderDistance 时走 LOD 模型）
        val lodModel = index?.lodModel
        val lodRegisteredTexture = if (lodModel != null) TACZClientAssetManager.getTextureLocation(lodModel.texture) else null
        val notFirstPerson = transformType != TransformType.FIRST_PERSON_LEFT_HAND &&
            transformType != TransformType.FIRST_PERSON_RIGHT_HAND
        val useLod = lodModel != null &&
            lodRegisteredTexture != null &&
            notFirstPerson &&
            !LegacyRenderDistance.inRenderHighPolyModelDistance()
        val activeModel: BedrockAttachmentModel = if (useLod) lodModel!!.model else model
        val activeTexture: ResourceLocation = if (useLod) lodRegisteredTexture!! else registeredTexture

        GlStateManager.pushMatrix()
        Minecraft.getMinecraft().textureManager.bindTexture(activeTexture)

        GlStateManager.translate(0.5f, 2.0f, 0.5f)
        GlStateManager.scale(-1f, -1f, 1f)

        // Fixed context: rotate 90° like upstream
        if (transformType == TransformType.FIXED) {
            GlStateManager.rotate(-90f, 0f, 1f, 0f)
        }

        GlStateManager.enableLighting()
        GlStateManager.enableRescaleNormal()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ZERO,
        )

        activeModel.render(stack, null)
        activeModel.cleanAnimationTransform()
        activeModel.cleanCameraAnimationTransform()

        GlStateManager.disableBlend()
        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
    }

    private fun renderSlotTexture(display: AttachmentDisplay) {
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
}

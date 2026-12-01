package com.tacz.legacy.client.renderer.item

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.model.BedrockAnimatedModel
import com.tacz.legacy.client.model.BedrockGunModel
import com.tacz.legacy.client.model.SlotModel
import com.tacz.legacy.client.model.TACZPerspectiveAwareBakedModel
import com.tacz.legacy.client.model.bedrock.BedrockModel
import com.tacz.legacy.client.model.bedrock.BedrockPart
import com.tacz.legacy.client.model.functional.BeamRenderer
import com.tacz.legacy.client.model.functional.MuzzleFlashRender
import com.tacz.legacy.client.model.functional.ShellRender
import com.tacz.legacy.client.renderer.LegacyRenderDistance
import com.tacz.legacy.client.renderer.bloom.TACZBloomBridge
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.GunDisplayInstance
import com.tacz.legacy.client.resource.pojo.TransformScale
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import com.tacz.legacy.client.resource.pojo.display.gun.GunTransform
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import com.tacz.legacy.common.resource.TACZMissingIdReporter
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.block.model.ItemCameraTransforms
import net.minecraft.client.renderer.tileentity.TileEntityItemStackRenderer
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import java.nio.FloatBuffer

/**
 * TEISR (TileEntityItemStackRenderer) for gun items.
 *
 * Context-aware rendering via [TACZPerspectiveAwareBakedModel]:
 * - **Item presentation contexts** (GUI, dropped, fixed, head) → flat slot texture
 * - **First person** → skipped (handled by FirstPersonRenderGunEvent)
 * - **Third person right hand** → 3D bedrock model with gun pack texture
 * - **Third person left hand** → skipped (upstream convention)
 *
 * Positioning for FIXED / GROUND / THIRD_PERSON contexts is derived at render time
 * from the gun model's own positioning nodes (root/positioning/fixed/ground/thirdperson_hand),
 * instead of relying on a per-item-model `display` block. See [applyPositioningTransform].
 */
@SideOnly(Side.CLIENT)
internal object TACZGunItemRenderer : TileEntityItemStackRenderer() {
    // Only the exact stack submitted by a dedicated mount gets a 3D FIXED pass.
    // Item frames and other callers of vanilla FIXED retain their existing behavior.
    private data class MountRender(val stack: ItemStack, val scale: Float)
    private val mountedStack = ThreadLocal<MountRender>()

    internal fun renderMountedItem(stack: ItemStack, scale: Float = 1f) {
        val previous = mountedStack.get()
        mountedStack.set(MountRender(stack, scale))
        try {
            Minecraft.getMinecraft().renderItem.renderItem(stack, ItemCameraTransforms.TransformType.FIXED)
        } finally {
            if (previous == null) mountedStack.remove() else mountedStack.set(previous)
        }
    }

    private val SLOT_MODEL = SlotModel()
    private val POSITIONING_MATRIX_BUFFER: FloatBuffer = BufferUtils.createFloatBuffer(16)

    override fun renderByItem(stack: ItemStack) {
        renderByItem(stack, 1.0f)
    }

    override fun renderByItem(stack: ItemStack, partialTicks: Float) {
        val item = stack.item
        if (item !is IGun) return

        val gunId = item.getGunId(stack)

        // API-07：物品级 GunDisplayId 覆盖（含非法/未加载回退），与第一人称/动画/HUD 同源。
        val displayId = LegacyRuntimeTooltipSupport.resolveGunDisplayId(stack, item)
            ?: run {
                // D-5：远程客户端"枪不可见"最常见的原因是数据没同步到，这里必须留一条可归因的日志
                TACZMissingIdReporter.report("gun display", gunId, "gun item renderer")
                return
            }
        val display: GunDisplay = TACZClientAssetManager.getGunDisplay(displayId) ?: return
        val displayInstance = TACZClientAssetManager.getGunDisplayInstance(displayId)

        val transformType = TACZPerspectiveAwareBakedModel.getCurrentTransformType()

        // First person is usually handled by FirstPersonRenderGunEvent.
        // If that hook bails out early (missing display instance, texture, etc.),
        // allow the TEISR to act as a last-resort visual fallback instead of
        // making the gun disappear entirely.

        // Third person left hand — skip per upstream convention
        if (transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_LEFT_HAND) {
            return
        }

        // 副手枪械显示开关：offhand_show 为布尔 false 时不再绘制副手的枪模型。
        // 不能只看 FIRST_PERSON_LEFT_HAND：左手模式（leftHand）下副手的 transform 会变成
        // RIGHT_HAND，只看 transform 会漏掉；这里用“渲染的栈就是本地玩家副手栈”判断，
        // 并限制在手部上下文，避免把物品栏里的副手图标也一起隐藏。
        val localPlayer = Minecraft.getMinecraft().player
        val isHeldOffhand = localPlayer != null && stack === localPlayer.heldItemOffhand
        val isHandContext = transformType == ItemCameraTransforms.TransformType.FIRST_PERSON_LEFT_HAND ||
            transformType == ItemCameraTransforms.TransformType.FIRST_PERSON_RIGHT_HAND ||
            transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_LEFT_HAND ||
            transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND
        if (isHandContext && isHeldOffhand && !display.offhandShow.isVisible) {
            return
        }

        // Item presentation contexts → flat slot texture
        if (TACZPerspectiveAwareBakedModel.isItemPresentationContext(transformType)) {
            val mounted = mountedStack.get()?.takeIf { transformType == ItemCameraTransforms.TransformType.FIXED && it.stack === stack }
            if (mounted == null || !renderGunModel(stack, display, displayInstance, mounted.scale)) {
                renderSlotTexture(display)
            }
            return
        }

        // Third person right hand → 3D model
        renderGunModel(stack, display, displayInstance)
    }

    private fun renderSlotTexture(display: GunDisplay) {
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

    private fun renderGunModel(
        stack: ItemStack,
        display: GunDisplay,
        displayInstance: GunDisplayInstance?,
        mountScale: Float? = null,
    ): Boolean {
        val transformType = TACZPerspectiveAwareBakedModel.getCurrentTransformType()

        // S4.3：LOD 运行时切换——第三人称（本 TEISR 的 3D 渲染上下文）且 LodModel 就绪、
        // 距离超过 GunLodRenderDistance 时走 LOD 模型。掉落/展示走平面槽位贴图（renderByItem 早退）、
        // GUI 预览不经 TEISR，均不受影响；本地玩家 F5 第三人称的相机距离近，天然走高模。
        val lodModel = displayInstance?.lodModel
        val lodRegisteredTexture = if (lodModel != null) TACZClientAssetManager.getTextureLocation(lodModel.texture) else null
        val useLod = transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND &&
            lodModel != null &&
            lodRegisteredTexture != null &&
            !LegacyRenderDistance.inRenderHighPolyModelDistance()

        val registeredTexture: ResourceLocation = if (useLod) {
            lodRegisteredTexture!!
        } else {
            val textureLocation: ResourceLocation = displayInstance?.modelTexture ?: display.modelTexture ?: return false
            TACZClientAssetManager.getTextureLocation(textureLocation) ?: return false
        }
        val beamRenderContext = when (transformType) {
            ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND -> BeamRenderer.RenderContext.THIRD_PERSON_RIGHT_HAND
            ItemCameraTransforms.TransformType.FIRST_PERSON_LEFT_HAND,
            ItemCameraTransforms.TransformType.FIRST_PERSON_RIGHT_HAND -> BeamRenderer.RenderContext.FIRST_PERSON
            else -> BeamRenderer.RenderContext.NONE
        }

        val runtimeModel: BedrockGunModel? = if (useLod) {
            lodModel!!.model
        } else {
            displayInstance?.gunModel
        }
        val fallbackModel = if (runtimeModel == null) {
            val modelLocation: ResourceLocation = display.modelLocation ?: return false
            val modelData = TACZClientAssetManager.getModel(modelLocation) ?: return false
            BedrockModel(modelData.pojo, modelData.version)
        } else {
            null
        }

        val transform: GunTransform = displayInstance?.transform ?: display.transform ?: GunTransform.getDefault()
        val scale: TransformScale? = transform.scale

        Minecraft.getMinecraft().textureManager.bindTexture(registeredTexture)

        GlStateManager.pushMatrix()
        if (mountScale != null) {
            // Bedrock guns point along Z. Align them with the mount plane before its configured roll.
            GlStateManager.translate(0.5f, 0.5f, 0.5f)
            GlStateManager.rotate(-90f, 0f, 1f, 0f)
            GlStateManager.scale(mountScale, mountScale, mountScale)
            GlStateManager.translate(-0.5f, -0.5f, -0.5f)
        }
        val heldMatrix = if (transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND) {
            runtimeModel?.thirdPersonHandOriginPath?.takeIf { it.isNotEmpty() }?.let {
                LegacyPositioningMath.buildHeldItemMatrix(it, scale?.thirdPerson)
            }
        } else {
            null
        }
        if (heldMatrix != null) {
            // Undo RenderItem's centering. LayerHeldItem has already put us at the grip.
            GlStateManager.translate(0.5f, 0.5f, 0.5f)
            GlStateManager.scale(-1f, -1f, 1f)
            multiplyPositioningMatrix(heldMatrix)
        } else {
            GlStateManager.translate(0.5f, 2.0f, 0.5f)
            GlStateManager.scale(-1f, -1f, 1f)
            if (runtimeModel != null) {
                applyPositioningTransform(transformType, scale, runtimeModel)
            }
            applyScaleTransform(transformType, scale)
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

        displayInstance?.setActiveGunTexture(registeredTexture)
        // enable_transparency：半透明枪模型需要关闭 alpha test，让贴图 alpha 参与混合；
        // 普通枪保持 alpha test，避免与方块/粒子产生错误的透明排序。
        val enableTransparency = displayInstance?.isEnableTransparency ?: display.enablesTransparency()
        // 审计 B8：进来时先记下调用方的 alpha test 状态，出口按原值恢复 ——
        // 无条件 enableAlpha 会把"调用方本来关着的 alpha test"打开，污染后续渲染。
        val previousAlphaTest = GL11.glGetBoolean(GL11.GL_ALPHA_TEST)
        if (enableTransparency) {
            GlStateManager.disableAlpha()
        } else {
            GlStateManager.enableAlpha()
        }
        if (runtimeModel != null) {
            runtimeModel.renderHand = false
            // 第三人称不经过 FirstPersonRenderGunEvent，枪口火焰的 display 配置必须在这里补上，
            // 否则 MuzzleFlashRender.activeMuzzleFlash 仍为 null，即使 isSelf 为 true 也不会绘制。
            // S4.4：RENEW 类型改走粒子式枪口焰（LegacyMuzzleParticles 世界粒子），跳过四边形火光。
            runtimeModel.muzzleFlashRender?.setActiveMuzzleFlash(display.muzzleFlash)
            // 该 TEISR 服务所有实例（含掉落枪与其他玩家的枪），因此不能无条件显示特效：
            // 只有「本地玩家第三人称手持的这把枪」才保留枪口火焰与弹壳，其余实例一律屏蔽，
            // 否则会把本地玩家的射击特效错误地画到掉落物、展示框或其他玩家的枪上。
            val localPlayer = Minecraft.getMinecraft().player
            // 左手上下文已在 renderByItem 开头按上游约定跳过，这里只需判断右手
            val isLocalThirdPerson = transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND &&
                localPlayer != null &&
                (stack === localPlayer.heldItemMainhand || stack === localPlayer.heldItemOffhand)
            // CL12：按"渲染栈实例 === 实体主手栈"匹配窗口内开火的射手（本地 F5 + 远端玩家）；
            // 掉落物/展示框等无持有者匹配 → 不放行，特效不会画到无关枪械上。
            val renderContextEntity = com.tacz.legacy.client.model.functional.MuzzleFlashRender.findRecentShotEntity(stack)
                ?.takeIf { transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND }
            val isTpTrackedGun = renderContextEntity != null
            val previousShellSelf = ShellRender.isSelf
            val previousMuzzleSelf = MuzzleFlashRender.isSelf
            val previousThirdPersonEntity = MuzzleFlashRender.getThirdPersonEntity()
            ShellRender.isSelf = isLocalThirdPerson || isTpTrackedGun
            // CL12：第三人称上下文实体（本机 F5 或远端持枪者），MuzzleFlashRender 据此选时间戳
            MuzzleFlashRender.setThirdPersonEntity(renderContextEntity)
            MuzzleFlashRender.isSelf = isLocalThirdPerson || (renderContextEntity != null && isTpTrackedGun)
            val previousBeamContext = BeamRenderer.pushRenderContext(beamRenderContext)
            // S4.2：第三人称是静态物品渲染（动画走矩阵不改顶点），进入 VBO 上下文；
            // 第一人称动画枪、GUI/展示等上下文不启用（上游只有 THIRD_PERSON/GROUND/FIXED 走 VBO）。
            if (transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND) {
                com.tacz.legacy.client.renderer.vbo.LegacyGunVboCache.begin()
            }
            // CL21：TextShow 只在第一人称手持上下文显示（第三人称/掉落/展示由 TextShowRender 自门控）。
            runtimeModel.setFirstPersonHand(
                transformType == ItemCameraTransforms.TransformType.FIRST_PERSON_LEFT_HAND ||
                    transformType == ItemCameraTransforms.TransformType.FIRST_PERSON_RIGHT_HAND,
            )
            try {
                runtimeModel.render(stack)
                if (transformType == ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND && renderContextEntity != null &&
                    com.tacz.legacy.client.particle.LegacyMuzzleParticles.hasPendingSmoke(renderContextEntity)) {
                    val path = runtimeModel.muzzleFlashPosPath
                    if (path != null && path.isNotEmpty()) {
                        GlStateManager.pushMatrix()
                        try {
                            path.forEach(BedrockPart::translateAndRotateAndScale)
                            com.tacz.legacy.client.particle.RenewSmokeAnchor.consume(renderContextEntity, stack)
                        } finally { GlStateManager.popMatrix() }
                    }
                }
                // S4.3：LOD 是远距离简化渲染，跳过 bloom capture（省一次 pass；近处高模不受影响）
                if (!useLod && mountScale == null) {
                    captureBloomIfSupported(transformType, registeredTexture, runtimeModel) {
                        runtimeModel.renderHand = false
                        runtimeModel.renderBloom(stack)
                    }
                }
            } finally {
                com.tacz.legacy.client.renderer.vbo.LegacyGunVboCache.end()
                BeamRenderer.popRenderContext(previousBeamContext)
                MuzzleFlashRender.setThirdPersonEntity(previousThirdPersonEntity)
                ShellRender.isSelf = previousShellSelf
                MuzzleFlashRender.isSelf = previousMuzzleSelf
                runtimeModel.setFirstPersonHand(false)
            }
            runtimeModel.cleanAnimationTransform()
            runtimeModel.cleanCameraAnimationTransform()
        } else {
            val staticModel = fallbackModel ?: return false
            staticModel.render()
            if (mountScale == null) {
                captureBloomIfSupported(transformType, registeredTexture, staticModel) {
                    staticModel.renderBloom()
                }
            }
        }

        if (previousAlphaTest) GlStateManager.enableAlpha() else GlStateManager.disableAlpha()
        GlStateManager.disableBlend()
        GlStateManager.disableRescaleNormal()
        GlStateManager.popMatrix()
        return true
    }

    /**
     * Applies the positioning node for the ground and fixed presentation paths.
     */
    private fun applyPositioningTransform(
        transformType: ItemCameraTransforms.TransformType,
        scale: TransformScale?,
        model: BedrockGunModel,
    ) {
        val vectorScale = resolveScaleVector(transformType, scale) ?: Vector3f(1f, 1f, 1f)
        when (transformType) {
            ItemCameraTransforms.TransformType.FIXED ->
                applyPositioningNodeTransform(model.fixedOriginPath, vectorScale)
            ItemCameraTransforms.TransformType.GROUND ->
                applyPositioningNodeTransform(model.groundOriginPath, vectorScale)
            else -> Unit
        }
    }

    /**
     * Applies the gun pack's configured per-context scale (transform.scale.fixed/ground/thirdperson)
     * around the Y=1.5 pivot used throughout this renderer.
     */
    private fun applyScaleTransform(transformType: ItemCameraTransforms.TransformType, scale: TransformScale?) {
        val vector = resolveScaleVector(transformType, scale) ?: return
        GlStateManager.translate(0f, 1.5f, 0f)
        GlStateManager.scale(vector.x(), vector.y(), vector.z())
        GlStateManager.translate(0f, -1.5f, 0f)
    }

    private fun resolveScaleVector(
        transformType: ItemCameraTransforms.TransformType,
        scale: TransformScale?,
    ): Vector3f? {
        if (scale == null) {
            return null
        }
        return when (transformType) {
            ItemCameraTransforms.TransformType.FIXED -> scale.fixed
            ItemCameraTransforms.TransformType.GROUND -> scale.ground
            ItemCameraTransforms.TransformType.THIRD_PERSON_RIGHT_HAND,
            ItemCameraTransforms.TransformType.THIRD_PERSON_LEFT_HAND -> scale.thirdPerson
            else -> null
        }
    }

    private fun applyPositioningNodeTransform(nodePath: List<BedrockPart>?, scale: Vector3f) {
        if (nodePath.isNullOrEmpty()) {
            return
        }
        // 校验缩放分量非零，否则无法构造 S⁻¹
        if (scale.x() == 0f || scale.y() == 0f || scale.z() == 0f) {
            return
        }
        // A04：上游 SbmGunTransforms 语义对齐——anchor 定位到 bind 位置（不再消掉 bind 链），
        // 动画增量由 M_full⁻¹ 抵消（上游外部视角本就无动画）。
        // 完整推导与四象限 golden 见 LegacyPositioningMath 注释与单测。
        multiplyPositioningMatrix(LegacyPositioningMath.buildPositioningMatrix(nodePath, scale))
    }

    private fun multiplyPositioningMatrix(positioned: Matrix4f) {
        POSITIONING_MATRIX_BUFFER.clear()
        positioned.get(POSITIONING_MATRIX_BUFFER)
        POSITIONING_MATRIX_BUFFER.rewind()
        GL11.glMultMatrix(POSITIONING_MATRIX_BUFFER)
    }

    private fun captureBloomIfSupported(
        transformType: ItemCameraTransforms.TransformType,
        texture: ResourceLocation,
        model: BedrockModel?,
        renderBloom: () -> Unit,
    ) {
        if (model == null) {
            return
        }
        if (transformType == ItemCameraTransforms.TransformType.FIRST_PERSON_LEFT_HAND ||
            transformType == ItemCameraTransforms.TransformType.FIRST_PERSON_RIGHT_HAND
        ) {
            return
        }

        when (model) {
            is BedrockAnimatedModel -> {
                val snapshot = model.captureRenderState()
                TACZBloomBridge.captureCurrentModelBloom(texture) {
                    model.restoreRenderState(snapshot)
                    renderBloom()
                    model.cleanAnimationTransform()
                    model.cleanCameraAnimationTransform()
                }
            }
            else -> {
                TACZBloomBridge.captureCurrentModelBloom(texture, renderBloom)
            }
        }
    }
}

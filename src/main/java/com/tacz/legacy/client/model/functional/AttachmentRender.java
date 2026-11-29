package com.tacz.legacy.client.model.functional;

import com.tacz.legacy.api.item.IAttachment;
import com.tacz.legacy.api.item.attachment.AttachmentType;
import com.tacz.legacy.client.model.BedrockAttachmentModel;
import com.tacz.legacy.client.model.BedrockGunModel;
import com.tacz.legacy.client.model.IFunctionalRenderer;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;

/**
 * Functional renderer for attachments mounted on a gun model node.
 */
public class AttachmentRender implements IFunctionalRenderer {
    private final BedrockGunModel bedrockGunModel;
    private final AttachmentType type;

    public AttachmentRender(BedrockGunModel bedrockGunModel, AttachmentType type) {
        this.bedrockGunModel = bedrockGunModel;
        this.type = type;
    }

    public static void renderAttachment(
            ItemStack attachmentItem,
            @Nullable ItemStack gunItem,
            @Nullable ResourceLocation gunTexture,
            int light,
            boolean bloomOnly
    ) {
        if (attachmentItem == null || attachmentItem.isEmpty()) {
            return;
        }
        IAttachment iAttachment = IAttachment.getIAttachmentOrNull(attachmentItem);
        if (iAttachment == null) {
            return;
        }
        ClientAttachmentIndex attachmentIndex = TACZClientAssetManager.INSTANCE.getAttachmentIndex(iAttachment.getAttachmentId(attachmentItem));
        if (attachmentIndex == null) {
            return;
        }
        // RES-03：附件变体（replace=替换模型/贴图，overlay=原模型之后叠层渲染）
        com.tacz.legacy.client.resource.index.ClientAttachmentVariantIndex variantIndex = resolveVariantIndex(attachmentItem);
        BedrockAttachmentModel model = attachmentIndex.getAttachmentModel();
        ResourceLocation textureId = attachmentIndex.getModelTexture();
        if (variantIndex != null && variantIndex.isReplaceMode() && variantIndex.getAttachmentModel() != null && variantIndex.getModelTexture() != null) {
            // 上游 AttachmentRender L66-69：replace 模式整体替换模型与贴图
            model = variantIndex.getAttachmentModel();
            textureId = variantIndex.getModelTexture();
        }
        if (model == null || textureId == null) {
            return;
        }
        ResourceLocation registeredTexture = TACZClientAssetManager.INSTANCE.getTextureLocation(textureId);
        if (registeredTexture == null) {
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        GlStateManager.pushMatrix();
        try {
        GlStateManager.translate(0.0f, -1.5f, 0.0f);
        mc.getTextureManager().bindTexture(registeredTexture);
        // 光影无模板降级时，division 需要一张抠黑的贴图副本；把原始贴图 ID 告诉模型。
        model.setTextureLocation(textureId);
        // S4.1：向镜头 pass 提供该瞄具的镜片配置（模型内的目镜圆盘会记录中心/半径）；
        // RES-03：变体自带镜片配置时覆盖附件自身的配置。
        com.tacz.legacy.client.renderer.scope.LegacyScopeLensRenderer.beginAttachmentRender(
                attachmentIndex,
                variantIndex == null ? null : variantIndex.getScopeLens()
        );
        // RES-04：槽位适配器（增高座）——在附件模型之前渲染（座在下、附件在上），
        // 随后 mountOffset 抬升附件本体（上游 AttachmentRender L75-86 / applyMountOffset，y 取负=向上）。
        try {
        com.tacz.legacy.client.resource.index.ClientSlotAdapterIndex slotAdapter =
                resolveSlotAdapter(gunItem, iAttachment.getType(attachmentItem), iAttachment.getAttachmentId(attachmentItem));
        if (slotAdapter != null && slotAdapter.getAdapterModel() != null && slotAdapter.getModelTexture() != null) {
            ResourceLocation adapterTexture = TACZClientAssetManager.INSTANCE.getTextureLocation(slotAdapter.getModelTexture());
            if (adapterTexture != null) {
                mc.getTextureManager().bindTexture(adapterTexture);
                slotAdapter.getAdapterModel().setTextureLocation(slotAdapter.getModelTexture());
                if (bloomOnly) {
                    slotAdapter.getAdapterModel().renderBloom(ItemStack.EMPTY, gunItem);
                } else {
                    slotAdapter.getAdapterModel().render(ItemStack.EMPTY, gunItem);
                }
                if (slotAdapter.getMountOffset() != null) {
                    org.lwjgl.util.vector.Vector3f off = slotAdapter.getMountOffset();
                    GlStateManager.translate(off.x / 16.0f, -off.y / 16.0f, off.z / 16.0f);
                }
                mc.getTextureManager().bindTexture(registeredTexture);
            }
        }
            if (bloomOnly) {
                model.renderBloom(attachmentItem, gunItem);
            } else {
                model.render(attachmentItem, gunItem);
            }
            // RES-03：overlay 模式——原附件渲染完成后叠层渲染变体模型（上游 L87-89 + mountOffset）
            if (variantIndex != null && variantIndex.isOverlayMode()
                    && variantIndex.getAttachmentModel() != null && variantIndex.getModelTexture() != null) {
                ResourceLocation variantTexture = TACZClientAssetManager.INSTANCE.getTextureLocation(variantIndex.getModelTexture());
                if (variantTexture != null) {
                    if (variantIndex.getMountOffset() != null) {
                        applyMountOffset(variantIndex.getMountOffset());
                    }
                    mc.getTextureManager().bindTexture(variantTexture);
                    variantIndex.getAttachmentModel().setTextureLocation(variantIndex.getModelTexture());
                    BedrockAttachmentModel overlayModel = variantIndex.getAttachmentModel();
                    if (bloomOnly) {
                        overlayModel.renderBloom(attachmentItem, gunItem);
                    } else {
                        overlayModel.render(attachmentItem, gunItem);
                    }
                }
            }
        } finally {
            com.tacz.legacy.client.renderer.scope.LegacyScopeLensRenderer.endAttachmentRender();
            model.cleanAnimationTransform();
            model.cleanCameraAnimationTransform();
        }
        } finally {
            GlStateManager.popMatrix();
            if (gunTexture != null) mc.getTextureManager().bindTexture(gunTexture);
        }
    }

    /**
     * RES-04：枪上该槽位的生效适配器（选中+可用+允许该附件）→ 客户端索引。
     * 无枪上下文/未选/不允许 → null（附件按直装渲染）。
     */
    @Nullable
    private static com.tacz.legacy.client.resource.index.ClientSlotAdapterIndex resolveSlotAdapter(
            @Nullable ItemStack gunItem,
            com.tacz.legacy.api.item.attachment.AttachmentType type,
            ResourceLocation attachmentId
    ) {
        if (gunItem == null || gunItem.isEmpty()) {
            return null;
        }
        ResourceLocation adapterId = com.tacz.legacy.common.item.LegacySlotAdapterHelper.getEffectiveSlotAdapter(
                com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry.currentSnapshotForJava(),
                gunItem,
                type,
                attachmentId
        );
        if (adapterId == null) {
            return null;
        }
        return TACZClientAssetManager.INSTANCE.getSlotAdapterIndex(adapterId);
    }

    /** RES-03：读附件 NBT "Variant" → 客户端变体索引（无变体/未加载 → null）。 */
    @Nullable
    private static com.tacz.legacy.client.resource.index.ClientAttachmentVariantIndex resolveVariantIndex(ItemStack attachmentItem) {
        ResourceLocation variantId = com.tacz.legacy.common.item.LegacyVariantHelper.getVariant(attachmentItem);
        if (variantId == null) {
            return null;
        }
        return TACZClientAssetManager.INSTANCE.getAttachmentVariantIndex(variantId);
    }

    /** RES-03：叠层/适配器挂载偏移（上游 applyMountOffset；mount_offset 单位=1/16 块）。 */
    private static void applyMountOffset(org.lwjgl.util.vector.Vector3f offset) {
        GlStateManager.translate(offset.x / 16.0f, offset.y / 16.0f, offset.z / 16.0f);
    }

    /** Resolve the actual replace model, rather than trusting the base attachment flags. */
    public static boolean hasScopeModel(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        if (attachment == null) return false;
        ClientAttachmentIndex index = TACZClientAssetManager.INSTANCE.getAttachmentIndex(attachment.getAttachmentId(stack));
        if (index == null) return false;
        BedrockAttachmentModel model = index.getAttachmentModel();
        com.tacz.legacy.client.resource.index.ClientAttachmentVariantIndex variant = resolveVariantIndex(stack);
        if (variant != null && variant.isReplaceMode() && variant.getAttachmentModel() != null && variant.getModelTexture() != null)
            model = variant.getAttachmentModel();
        return model != null && model.isScope();
    }

    @Override
    public void render(int light) {
        if (type == AttachmentType.SCOPE && bedrockGunModel.isScopePreRendered()) return;
        ItemStack attachmentItem = bedrockGunModel.getAttachmentItem(type);
        if (attachmentItem == null || attachmentItem.isEmpty()) {
            return;
        }
        FloatBuffer capturedModelView = captureCurrentModelView();
        ItemStack gunItem = bedrockGunModel.getCurrentGunItem();
        ResourceLocation gunTexture = bedrockGunModel.getActiveGunTexture();
        bedrockGunModel.delegateRender(new IFunctionalRenderer() {
            @Override
            public void render(int delegatedLight) {
                renderCapturedAttachment(capturedModelView, attachmentItem, gunItem, gunTexture, light, false);
            }
        });
    }

    @Override
    public void renderBloom(int light) {
        ItemStack attachmentItem = bedrockGunModel.getAttachmentItem(type);
        if (attachmentItem == null || attachmentItem.isEmpty()) {
            return;
        }
        renderAttachment(attachmentItem, bedrockGunModel.getCurrentGunItem(), bedrockGunModel.getActiveGunTexture(), light, true);
    }

    private static FloatBuffer captureCurrentModelView() {
        FloatBuffer buffer = BufferUtils.createFloatBuffer(16);
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, buffer);
        buffer.rewind();
        return buffer;
    }

    private static void renderCapturedAttachment(
            FloatBuffer capturedModelView,
            ItemStack attachmentItem,
            @Nullable ItemStack gunItem,
            @Nullable ResourceLocation gunTexture,
            int light,
            boolean bloomOnly
    ) {
        GlStateManager.pushMatrix();
        try {
            capturedModelView.rewind();
            GL11.glLoadMatrix(capturedModelView);
            renderAttachment(attachmentItem, gunItem, gunTexture, light, bloomOnly);
        } finally {
            GlStateManager.popMatrix();
        }
    }
}

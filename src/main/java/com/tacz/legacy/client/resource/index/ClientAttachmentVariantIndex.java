package com.tacz.legacy.client.resource.index;

import com.tacz.legacy.client.model.BedrockAttachmentModel;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.pojo.display.attachment.AttachmentDisplay;
import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig;
import net.minecraft.util.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.util.vector.Vector3f;

/**
 * 配件变体客户端索引（RES-03，对齐上游 ClientAttachmentVariantIndex 的本地可消费子集）。
 *
 * 上游用异步 dispatcher 懒加载模型；本地资产管线是同步 bake（与 ClientAttachmentIndex 同构），
 * create 时直接加载。保留上游字段语义：
 * - mode：replace（默认，替换附件自身模型/贴图）| overlay（叠层渲染在原附件之上）
 * - mountOffset：叠层/适配器挂载偏移
 * - scopeLens：变体自带镜片配置（渲染时覆盖附件自身的配置）
 *
 * 本轮未接（随换装 UI 轮）：viewsFov/zoom 的变体覆盖（ADS 倍率/视场仍取附件自身）。
 */
public class ClientAttachmentVariantIndex {
    private final ResourceLocation variantId;
    @Nullable
    private final AttachmentDisplay display;
    @Nullable
    private final BedrockAttachmentModel attachmentModel;
    @Nullable
    private final ResourceLocation modelTexture;
    private final boolean scope;
    private final boolean sight;
    private final boolean replaceMode;
    @Nullable
    private final float[] viewsFov;
    @Nullable
    private final Vector3f mountOffset;

    private ClientAttachmentVariantIndex(
            ResourceLocation variantId,
            @Nullable AttachmentDisplay display,
            @Nullable BedrockAttachmentModel attachmentModel,
            @Nullable ResourceLocation modelTexture,
            boolean scope,
            boolean sight,
            boolean replaceMode,
            @Nullable Vector3f mountOffset,
            @Nullable float[] viewsFov
    ) {
        this.variantId = variantId;
        this.display = display;
        this.attachmentModel = attachmentModel;
        this.modelTexture = modelTexture;
        this.scope = scope;
        this.sight = sight;
        this.replaceMode = replaceMode;
        this.mountOffset = mountOffset;
        this.viewsFov = viewsFov;
    }

    /**
     * 从已解析的变体 display 组装（索引→display 引用已在 runtime 装配期校验；
     * 模型缺失不阻断组装，渲染端回退附件自身模型）。
     */
    @Nullable
    public static ClientAttachmentVariantIndex create(
            ResourceLocation variantId,
            AttachmentDisplay display,
            TACZClientAssetManager assets
    ) {
        BedrockAttachmentModel model = ClientAttachmentIndex.loadAttachmentModel(
                display.getModel(), assets, display.isScope(), display.isSight());
        if (model != null) {
            model.setIsScope(display.isScope());
            model.setIsSight(display.isSight());
            // 变体镜片配置不经模型存放：渲染时经 beginAttachmentRender(index, variantLens) 覆盖
        }
        ResourceLocation texture = display.getTexture();
        float[] offset = display.getMountOffset();
        Vector3f mountOffset = (offset != null && offset.length >= 3)
                ? new Vector3f(offset[0], offset[1], offset[2])
                : null;
        // 上游 ClientAttachmentVariantIndex L74-79：views_fov 缺省时以 fov 兜底为单元素数组
        float[] viewsFov = display.getViewsFov();
        if (viewsFov == null || viewsFov.length == 0) {
            viewsFov = display.getFov() > 0 ? new float[]{display.getFov()} : null;
        }
        return new ClientAttachmentVariantIndex(
                variantId,
                display,
                model,
                texture,
                display.isScope(),
                display.isSight(),
                "overlay".equalsIgnoreCase(display.getVariantMode()) == false,
                mountOffset,
                viewsFov
        );
    }

    public ResourceLocation getVariantId() {
        return variantId;
    }

    @Nullable
    public BedrockAttachmentModel getAttachmentModel() {
        return attachmentModel;
    }

    @Nullable
    public ResourceLocation getModelTexture() {
        return modelTexture;
    }

    public boolean isScope() {
        return scope;
    }

    @Nullable
    public float[] getViewsFov() {
        return viewsFov;
    }

    public boolean isSight() {
        return sight;
    }

    public boolean isReplaceMode() {
        return replaceMode;
    }

    public boolean isOverlayMode() {
        return !replaceMode;
    }

    @Nullable
    public ScopeLensConfig getScopeLens() {
        return display == null ? null : display.getScopeLens();
    }

    @Nullable
    public Vector3f getMountOffset() {
        return mountOffset;
    }
}

package com.tacz.legacy.client.resource.index;

import com.tacz.legacy.client.model.BedrockAttachmentModel;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.pojo.display.attachment.AttachmentDisplay;
import net.minecraft.util.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.util.vector.Vector3f;

/**
 * 槽位适配器客户端索引（RES-04，对齐上游 ClientSlotAdapterIndex 的本地可消费子集）。
 * display 复用 AttachmentDisplay POJO（model/texture/mount_offset 同字段语义）。
 */
public class ClientSlotAdapterIndex {
    private final ResourceLocation adapterId;
    @Nullable
    private final BedrockAttachmentModel adapterModel;
    @Nullable
    private final ResourceLocation modelTexture;
    @Nullable
    private final Vector3f mountOffset;

    private ClientSlotAdapterIndex(
            ResourceLocation adapterId,
            @Nullable BedrockAttachmentModel adapterModel,
            @Nullable ResourceLocation modelTexture,
            @Nullable Vector3f mountOffset
    ) {
        this.adapterId = adapterId;
        this.adapterModel = adapterModel;
        this.modelTexture = modelTexture;
        this.mountOffset = mountOffset;
    }

    @Nullable
    public static ClientSlotAdapterIndex create(
            ResourceLocation adapterId,
            AttachmentDisplay display,
            TACZClientAssetManager assets
    ) {
        BedrockAttachmentModel model = ClientAttachmentIndex.loadAttachmentModel(
                display.getModel(), assets, display.isScope(), display.isSight());
        ResourceLocation texture = display.getTexture();
        float[] offset = display.getMountOffset();
        Vector3f mountOffset = (offset != null && offset.length >= 3)
                ? new Vector3f(offset[0], offset[1], offset[2])
                : null;
        if (model == null || texture == null) {
            return null;
        }
        return new ClientSlotAdapterIndex(adapterId, model, texture, mountOffset);
    }

    public ResourceLocation getAdapterId() {
        return adapterId;
    }

    @Nullable
    public BedrockAttachmentModel getAdapterModel() {
        return adapterModel;
    }

    @Nullable
    public ResourceLocation getModelTexture() {
        return modelTexture;
    }

    @Nullable
    public Vector3f getMountOffset() {
        return mountOffset;
    }
}

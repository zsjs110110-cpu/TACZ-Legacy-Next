package com.tacz.legacy.client.resource.pojo.display.attachment;

import com.google.common.collect.Maps;
import com.google.gson.annotations.SerializedName;
import com.tacz.legacy.client.resource.pojo.display.LaserConfig;
import com.tacz.legacy.client.resource.pojo.display.SoundData;
import com.tacz.legacy.client.resource.pojo.display.gun.TextShow;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;
import java.util.Map;

/**
 * Attachment display POJO — deserialized from gun pack attachment display JSON.
 * Port of upstream TACZ AttachmentDisplay.
 */
public class AttachmentDisplay {
    @SerializedName("slot")
    private ResourceLocation slotTextureLocation;

    @SerializedName("model")
    private ResourceLocation model;

    @SerializedName("texture")
    private ResourceLocation texture;

    @Nullable
    @SerializedName("lod")
    private AttachmentLod attachmentLod;

    @Nullable
    @SerializedName("adapter")
    private String adapterNodeName;

    @SerializedName("show_muzzle")
    private boolean showMuzzle = false;

    /**
     * 安装该配件后，是否显示枪械模型上由 {@code adapter} 指定的转接座（挂载点）。
     * 上游默认 true；设为 false 可避免配件自带转接结构时出现重叠。
     */
    @SerializedName("show_mount")
    private boolean showMount = true;

    @Nullable
    @SerializedName("zoom")
    private float[] zoom;

    @Nullable
    @SerializedName("views")
    private int[] views;

    @SerializedName("scope")
    private boolean isScope = false;

    @SerializedName("sight")
    private boolean isSight = false;

    @SerializedName("fov")
    private float fov = 70;

    @Nullable
    @SerializedName("views_fov")
    private float[] viewsFov;

    /**
     * 瞄具静止（腰射）时第一人称枪模的额外高度补偿（CL02；上游 idle_scope_height_adjust）。
     * 单位 1/16 块，非 ADS 时把枪模抬高让瞄具出画，开镜高度到位后线性取消。
     */
    @SerializedName("idle_scope_height_adjust")
    private float idleScopeHeightAdjust = 0f;

    /**
     * MZ：装上该枪口配件后枪口火光/烟沿枪管前移的距离（上游 muzzle_flash_offset，单位 1/16 块）。
     * 缺省 0 = 不偏移，与旧行为一致。
     */
    @SerializedName("muzzle_flash_offset")
    private float muzzleFlashOffset = 0f;

    @Nullable
    @SerializedName("sounds")
    // S3.4（对齐上游 1.2.0）：配件音效同 GunDisplay 支持 SoundData 对象形式（含 volume/pitch/随机范围），
    // 兼容旧字符串形式。本侧改装界面暂无 install/uninstall 播放消费点（上游 GunRefitScreen
    // → SoundPlayManager#playerRefitSound），仅解析保留，登记 UPSTREAM-DIFF §7。
    private Map<String, SoundData> sounds;

    @Nullable
    @SerializedName("laser")
    private LaserConfig laserConfig;

    @SerializedName("scope_lens")
    // S4.1（对齐上游 1.2.0）：镜片屏幕空间效果配置；默认实例=缺省效果（与上游同构）。
    private ScopeLensConfig scopeLens = new ScopeLensConfig();

    @SerializedName("text_show")
    private Map<String, TextShow> textShows = Maps.newHashMap();

    /**
     * RES-03：变体渲染模式（上游 AttachmentDisplay.mode）——replace（默认，替换附件模型）| overlay（叠层）。
     * 附件自身 display 不消费该字段；变体 display 用它决定渲染方式。
     */
    @SerializedName("mode")
    private String variantMode = "replace";

    /**
     * RES-03：叠层/适配器挂载偏移（上游 mount_offset [x,y,z]，单位 1/16 块）。
     * 用 float[] 而非 LWJGL Vector3f：单测环境无 LWJGL，Gson 反射解析 float[] 无依赖。
     */
    @Nullable
    @SerializedName("mount_offset")
    private float[] mountOffset;

    public String getVariantMode() {
        return variantMode == null ? "replace" : variantMode;
    }

    @Nullable
    public float[] getMountOffset() {
        return mountOffset;
    }

    public ResourceLocation getSlotTextureLocation() {
        return slotTextureLocation;
    }

    public ResourceLocation getModel() {
        return model;
    }

    public ResourceLocation getTexture() {
        return texture;
    }

    @Nullable
    public AttachmentLod getAttachmentLod() {
        return attachmentLod;
    }

    @Nullable
    public String getAdapterNodeName() {
        return adapterNodeName;
    }

    public boolean isShowMuzzle() {
        return showMuzzle;
    }

    public boolean isShowMount() {
        return showMount;
    }

    /** MZ：枪口配件对枪口效果的沿枪管偏移（1/16 块）。 */
    public float getMuzzleFlashOffset() {
        return muzzleFlashOffset;
    }

    @Nullable
    public float[] getZoom() {
        return zoom;
    }

    @Nullable
    public int[] getViews() {
        return views;
    }

    public boolean isScope() {
        return isScope;
    }

    public boolean isSight() {
        return isSight;
    }

    public float getFov() {
        return fov;
    }

    @Nullable
    public float[] getViewsFov() {
        return viewsFov;
    }

    public float getIdleScopeHeightAdjust() {
        return idleScopeHeightAdjust;
    }

    @Nullable
    public Map<String, SoundData> getSounds() {
        return sounds;
    }

    @Nullable
    public LaserConfig getLaserConfig() {
        return laserConfig;
    }

    public Map<String, TextShow> getTextShows() {
        return textShows;
    }

    /**
     * Post-deserialization texture path conversion.
     */
    public void init() {
        if (slotTextureLocation != null) {
            slotTextureLocation = expandTexturePath(slotTextureLocation);
        }
        if (texture != null) {
            texture = expandTexturePath(texture);
        }
        if (attachmentLod != null && attachmentLod.getModelTexture() != null) {
            attachmentLod.setModelTexture(expandTexturePath(attachmentLod.getModelTexture()));
        }
        // S4.1：scope_lens 允许 json 里显式写 null 关闭（回默认实例），并做范围收敛（对齐上游 init 链）
        if (scopeLens == null) {
            scopeLens = new ScopeLensConfig();
        }
        scopeLens.init();
    }

    public ScopeLensConfig getScopeLens() {
        return scopeLens;
    }

    private static ResourceLocation expandTexturePath(ResourceLocation shortId) {
        return new ResourceLocation(shortId.getNamespace(), "textures/" + shortId.getPath() + ".png");
    }
}

package com.tacz.legacy.client.resource.index;

import com.tacz.legacy.client.model.BedrockAttachmentModel;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.pojo.display.LaserConfig;
import com.tacz.legacy.client.resource.pojo.display.attachment.AttachmentDisplay;
import com.tacz.legacy.client.resource.pojo.display.attachment.AttachmentLod;
import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig;
import com.tacz.legacy.client.resource.pojo.display.gun.TextShow;
import com.tacz.legacy.client.resource.pojo.model.BedrockVersion;
import com.tacz.legacy.util.ColorHex;
import net.minecraft.util.ResourceLocation;
import org.apache.commons.lang3.StringUtils;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Client-side attachment render/runtime index.
 *
 * Mirrors the upstream TACZ ClientAttachmentIndex responsibilities needed for
 * mounted attachment rendering in Legacy: resolve attachment model/texture,
 * adapter/default visibility metadata, and optic view selection metadata.
 */
public class ClientAttachmentIndex {
    /** 兜底视野角：任何 <=0 的 views_fov 都不能透传给第一人称 FOV 钩子。 */
    private static final float DEFAULT_FOV = 70.0f;

    @Nullable
    private BedrockAttachmentModel attachmentModel;
    @Nullable
    private ResourceLocation modelTexture;
    @Nullable
    private ResourceLocation slotTexture;
    @Nullable
    private LodModel lodModel;
    @Nullable
    private String adapterNodeName;
    private boolean showMuzzle;
    private boolean showMount = true;
    private float[] zoom = new float[]{1.0f};
    private int[] views = new int[]{1};
    private boolean scope;
    private boolean sight;
    private float fov = 70.0f;
    @Nullable
    private float[] viewsFov;
    /** CL02：瞄具静止（腰射）高度补偿（上游 idle_scope_height_adjust，1/16 块）。 */
    private float idleScopeHeightAdjust = 0f;
    /** MZ：枪口效果沿枪管偏移（上游 muzzle_flash_offset，1/16 块）。 */
    private float muzzleFlashOffset = 0f;
    @Nullable
    private LaserConfig laserConfig;
    /** S4.1：镜片屏幕空间效果配置（display 解析后的引用共享；display 侧有默认实例）。 */
    @Nullable
    private ScopeLensConfig scopeLens;

    private ClientAttachmentIndex() {
    }

    public static ClientAttachmentIndex create(AttachmentDisplay display, TACZClientAssetManager assets) {
        ClientAttachmentIndex index = new ClientAttachmentIndex();
        index.slotTexture = display.getSlotTextureLocation();
        index.modelTexture = display.getTexture();
        index.adapterNodeName = display.getAdapterNodeName();
        index.showMuzzle = display.isShowMuzzle();
        index.showMount = display.isShowMount();
        index.zoom = normalizeZoom(display.getZoom());
        index.views = normalizeViews(display.getViews());
        index.scope = display.isScope();
        index.sight = display.isSight();
        index.fov = display.getFov();
        index.viewsFov = normalizeViewsFov(display.getViewsFov(), index.views.length, index.fov);
        index.idleScopeHeightAdjust = display.getIdleScopeHeightAdjust();
        index.muzzleFlashOffset = display.getMuzzleFlashOffset();
        index.laserConfig = display.getLaserConfig();
        index.scopeLens = display.getScopeLens();
        index.attachmentModel = loadAttachmentModel(display.getModel(), assets, index.scope, index.sight);
        checkTextShow(display, index.attachmentModel);
        index.lodModel = loadLodModel(display.getAttachmentLod(), assets, index.scope, index.sight);
        return index;
    }

    private static void checkTextShow(AttachmentDisplay display, @Nullable BedrockAttachmentModel model) {
        if (model == null) {
            return;
        }
        Map<String, TextShow> textShowMap = collectTextShowMap(display.getTextShows());
        model.setTextShowList(textShowMap);
    }

    private static Map<String, TextShow> collectTextShowMap(Map<String, TextShow> configuredTextShows) {
        Map<String, TextShow> textShowMap = new HashMap<>();
        configuredTextShows.forEach((key, textShow) -> {
            if (StringUtils.isNoneBlank(key)) {
                textShow.setColorInt(ColorHex.colorTextToRgbInt(textShow.getColorText()));
                textShowMap.put(key, textShow);
            }
        });
        return textShowMap;
    }

    @Nullable
    static BedrockAttachmentModel loadAttachmentModel(
            @Nullable ResourceLocation modelLocation,
            TACZClientAssetManager assets,
            boolean scope,
            boolean sight
    ) {
        if (modelLocation == null) {
            return null;
        }
        TACZClientAssetManager.ModelData modelData = assets.getModel(modelLocation);
        if (modelData == null) {
            return null;
        }
        BedrockAttachmentModel model = new BedrockAttachmentModel(modelData.getPojo(), modelData.getVersion());
        model.setIsScope(scope);
        model.setIsSight(sight);
        return model;
    }

    @Nullable
    private static LodModel loadLodModel(@Nullable AttachmentLod lod, TACZClientAssetManager assets, boolean scope, boolean sight) {
        if (lod == null || lod.getModelLocation() == null || lod.getModelTexture() == null) {
            return null;
        }
        TACZClientAssetManager.ModelData modelData = assets.getModel(lod.getModelLocation());
        if (modelData == null) {
            return null;
        }
        BedrockAttachmentModel model = new BedrockAttachmentModel(modelData.getPojo(), modelData.getVersion());
        model.setIsScope(scope);
        model.setIsSight(sight);
        return new LodModel(model, lod.getModelTexture());
    }

    private static float[] normalizeZoom(@Nullable float[] zoomValues) {
        if (zoomValues == null || zoomValues.length == 0) {
            return new float[]{1.0f};
        }
        float[] result = Arrays.copyOf(zoomValues, zoomValues.length);
        for (int i = 0; i < result.length; i++) {
            result[i] = Math.max(1.0f, result[i]);
        }
        return result;
    }

    private static int[] normalizeViews(@Nullable int[] viewValues) {
        if (viewValues == null || viewValues.length == 0) {
            return new int[]{1};
        }
        int[] result = Arrays.copyOf(viewValues, viewValues.length);
        for (int i = 0; i < result.length; i++) {
            result[i] = Math.max(1, result[i]);
        }
        return result;
    }

    @Nullable
    private static float[] normalizeViewsFov(@Nullable float[] rawViewsFov, int viewCount, float fallbackFov) {
        // 兼容层 ③：可回滚开关（默认开启），用于 A/B 对比 F6 的标量 fov 兜底。
        // B10：开关只控制“是否把标量 fov 合成为 views_fov”，不再放行 <=0 的 FOV；
        // <=0 会让 FirstPersonFovHooks.resolveItemModelFovTarget 直接返回非正数，模型会被拉伸/翻转。
        boolean scalarFallbackEnabled = com.tacz.legacy.common.config.LegacyConfigManager.isIronZoomFovFallbackEnabled();
        if (rawViewsFov == null || rawViewsFov.length == 0) {
            if (!scalarFallbackEnabled) {
                // 关闭标量兜底时仍保持旧行为：不合成数组，交给调用端回退游戏 FOV。
                return null;
            }
            // Upstream folds the legacy scalar "fov" field into a single-element viewsFov
            // array when "views_fov" is absent (see 1.20.1 ClientAttachmentIndex#create).
            // Returning null here would make FirstPersonFovHooks fall back to the
            // configured game FOV (e.g. 70) instead of the attachment's intended ADS
            // model FOV (e.g. 25 for sight_552), stretching the first-person gun model.
            // 即使标量 fov 本身非法（<=0），也要用标量 fov / DEFAULT_FOV 兜底而不是返回 null/非正数。
            return new float[]{sanitizeFov(0.0f, fallbackFov)};
        }
        if (!scalarFallbackEnabled) {
            // 关闭标量兜底：保留原始数组长度与有效值，但非正数项仍逐项兜底。
            float[] result = Arrays.copyOf(rawViewsFov, rawViewsFov.length);
            for (int i = 0; i < result.length; i++) {
                result[i] = sanitizeFov(rawViewsFov[i], fallbackFov);
            }
            return result;
        }
        float[] result = Arrays.copyOf(rawViewsFov, Math.max(rawViewsFov.length, viewCount));
        for (int i = 0; i < result.length; i++) {
            float raw = i < rawViewsFov.length ? rawViewsFov[i] : 0.0f;
            result[i] = sanitizeFov(raw, fallbackFov);
        }
        return result;
    }

    /** 合法 FOV 原样保留；非法值依次回退到附件标量 fov、默认 70。 */
    private static float sanitizeFov(float value, float fallbackFov) {
        if (value > 0.0f) {
            return value;
        }
        return fallbackFov > 0.0f ? fallbackFov : DEFAULT_FOV;
    }

    @Nullable
    public BedrockAttachmentModel getAttachmentModel() {
        return attachmentModel;
    }

    @Nullable
    public ResourceLocation getModelTexture() {
        return modelTexture;
    }

    @Nullable
    public ResourceLocation getSlotTexture() {
        return slotTexture;
    }

    @Nullable
    public LodModel getLodModel() {
        return lodModel;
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

    public float[] getZoom() {
        return Arrays.copyOf(zoom, zoom.length);
    }

    public int[] getViews() {
        return Arrays.copyOf(views, views.length);
    }

    public boolean isScope() {
        return scope;
    }

    public boolean isSight() {
        return sight;
    }

    public float getFov() {
        return fov;
    }

    @Nullable
    public LaserConfig getLaserConfig() {
        return laserConfig;
    }

    /** S4.1：镜片屏幕空间效果配置（display 侧默认实例保证非空；index 重建瞬间理论上可为 null）。 */
    @Nullable
    public ScopeLensConfig getScopeLens() {
        return scopeLens;
    }

    @Nullable
    public float[] getViewsFov() {
        return viewsFov == null ? null : Arrays.copyOf(viewsFov, viewsFov.length);
    }

    /** CL02：瞄具静止（腰射）高度补偿（上游 idle_scope_height_adjust，消费端 /16 块）。 */
    public float getIdleScopeHeightAdjust() {
        return idleScopeHeightAdjust;
    }

    /** MZ：枪口效果沿枪管偏移（上游 muzzle_flash_offset，消费端 /16 块）。 */
    public float getMuzzleFlashOffset() {
        return muzzleFlashOffset;
    }

    public static final class LodModel {
        private final BedrockAttachmentModel model;
        private final ResourceLocation texture;

        private LodModel(BedrockAttachmentModel model, ResourceLocation texture) {
            this.model = model;
            this.texture = texture;
        }

        public BedrockAttachmentModel getModel() {
            return model;
        }

        public ResourceLocation getTexture() {
            return texture;
        }
    }
}

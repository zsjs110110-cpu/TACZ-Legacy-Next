package com.tacz.legacy.client.resource.pojo.display.attachment;

import com.google.gson.annotations.SerializedName;

/**
 * 镜片屏幕空间效果配置（上游 ScopeLensConfig 逐行移植；distortion/aberration/edgeWidth/
 * vignetteStrength/vignetteWidth/tint/tintStrength/visionMode/visionGain/visionNoise）。
 *
 * <p>init() 在 AttachmentDisplay.init() 链路里调用：非有限值回默认，范围外回边界默认。</p>
 */
public class ScopeLensConfig {
    @SerializedName("distortion")
    private float distortion = 0.05f;
    @SerializedName("aberration")
    private float aberration = 0.007f;
    @SerializedName("edge_width")
    private float edgeWidth = 0.35f;
    @SerializedName("vignette_strength")
    private float vignetteStrength = 1.0f;
    @SerializedName("vignette_width")
    private float vignetteWidth = 0.35f;
    @SerializedName("tint")
    private String tint = "#70AEE8";
    @SerializedName("tint_strength")
    private float tintStrength = 0.2f;
    @SerializedName("vision_mode")
    private ScopeVisionMode visionMode = ScopeVisionMode.NORMAL;
    @SerializedName("vision_gain")
    private float visionGain = 3.0f;
    @SerializedName("vision_noise")
    private float visionNoise = 0.025f;

    public void init() {
        this.distortion = clamp(distortion, 0.0f, 0.2f, 0.05f);
        this.aberration = clamp(aberration, 0.0f, 0.03f, 0.007f);
        this.edgeWidth = clamp(edgeWidth, 0.0f, 2.0f, 0.35f);
        this.vignetteStrength = clamp(vignetteStrength, 0.0f, 1.0f, 1.0f);
        this.vignetteWidth = clamp(vignetteWidth, 0.0f, 2.0f, 0.35f);
        this.tint = tint == null || tint.isEmpty() ? "#70AEE8" : tint;
        if (this.visionMode == null) {
            this.visionMode = ScopeVisionMode.NORMAL;
        }
        this.visionGain = clamp(visionGain, 1.0f, 12.0f, 3.0f);
        this.visionNoise = clamp(visionNoise, 0.0f, 0.2f, 0.025f);
        this.tintStrength = clamp(tintStrength, 0.0f, 1.0f, 0.2f);
    }

    /** 上游 hasEdgeEffects：有边缘柔化半径时存在畸变或暗角才需要 contour/边缘处理。 */
    public boolean hasEdgeEffects() {
        boolean distortionLike = edgeWidth > 0.0f && (distortion > 0.0f || aberration > 0.0f);
        boolean vignetteLike = vignetteStrength > 0.0f && vignetteWidth > 0.0f;
        return distortionLike || vignetteLike;
    }

    private static float clamp(float value, float min, float max, float fallback) {
        if (!Float.isFinite(value)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }

    public float getDistortion() {
        return distortion;
    }

    public float getAberration() {
        return aberration;
    }

    public float getEdgeWidth() {
        return edgeWidth;
    }

    public float getVignetteStrength() {
        return vignetteStrength;
    }

    public float getVignetteWidth() {
        return vignetteWidth;
    }

    public String getTint() {
        return tint;
    }

    public float getTintStrength() {
        return tintStrength;
    }

    public ScopeVisionMode getVisionMode() {
        return visionMode;
    }

    public float getVisionGain() {
        return visionGain;
    }

    public float getVisionNoise() {
        return visionNoise;
    }
}

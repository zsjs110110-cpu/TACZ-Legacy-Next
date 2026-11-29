package com.tacz.legacy.client.resource.pojo.display.attachment;

/**
 * 镜片视觉模式（上游 ScopeVisionMode 逐行移植）。
 *
 * <p>fsh 里的序数语义：0=NORMAL、1/2=夜视绿/白、3/4/5=热白/黑/ironbow。</p>
 */
public enum ScopeVisionMode {
    NORMAL,
    NIGHT_VISION_GREEN,
    NIGHT_VISION_WHITE,
    THERMAL_WHITE_HOT,
    THERMAL_BLACK_HOT,
    THERMAL_IRONBOW;

    public boolean isThermal() {
        return this == THERMAL_WHITE_HOT || this == THERMAL_BLACK_HOT || this == THERMAL_IRONBOW;
    }
}

package com.tacz.legacy.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

/**
 * Hex color parsing utility. Port of upstream TACZ ColorHex.
 */
public final class ColorHex {
    private static final Pattern COLOR_HEX = Pattern.compile("^#([0-9A-Fa-f]{6})$");

    public static int colorTextToRgbInt(String colorText) {
        Matcher matcher = COLOR_HEX.matcher(colorText);
        if (!matcher.find()) {
            return 0xFFFFFF;
        }
        return Integer.parseInt(matcher.group(1), 16);
    }

    /**
     * 解析 "#RRGGBB" 为 [r,g,b]（0-1 浮点，S4.5 命中粒子颜色）。
     * 不匹配时返回 null，由调用方应用默认色（对齐上游 colorOrDefault 包装）。
     */
    @Nullable
    public static float[] colorTextToRgbFloatArray(String colorText) {
        Matcher matcher = COLOR_HEX.matcher(colorText);
        if (!matcher.find()) {
            return null;
        }
        int rgb = Integer.parseInt(matcher.group(1), 16);
        return new float[]{
                ((rgb >> 16) & 0xFF) / 255.0f,
                ((rgb >> 8) & 0xFF) / 255.0f,
                (rgb & 0xFF) / 255.0f,
        };
    }

    /**
     * OPT05：镜片 tint 按 strength 从白色插值（上游 ScopeLensRenderer L251-256 等价）。
     * strength=0 保持原色、1 为完整 tint；非法 hex 视为白色（无染色）。
     */
    public static float[] lensTint(String colorText, float strength) {
        float s = Float.isFinite(strength) ? Math.max(0.0f, Math.min(1.0f, strength)) : 0.0f;
        float[] rgb = colorTextToRgbFloatArray(colorText);
        float r = rgb == null ? 1.0f : rgb[0];
        float g = rgb == null ? 1.0f : rgb[1];
        float b = rgb == null ? 1.0f : rgb[2];
        return new float[]{
                1.0f + (r - 1.0f) * s,
                1.0f + (g - 1.0f) * s,
                1.0f + (b - 1.0f) * s,
        };
    }

    private ColorHex() {}
}

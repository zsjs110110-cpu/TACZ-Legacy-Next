package com.tacz.legacy.client.resource.pojo.display.gun;

import org.apache.commons.lang3.StringUtils;

import java.util.Locale;

/**
 * Pure math helpers for the rangefinder, kept free of Minecraft/GL imports so they
 * can be unit tested without a client runtime.
 *
 * Formulas mirror upstream TACZ `RangefinderManager`:
 * - distance is rounded with floor(d + 0.5) and zero-padded to the digit count of
 *   floor(maxDistance + 0.5);
 * - projectile drop integrates step-by-step per tick with friction and gravity;
 * - the impact projection is tan(dropAngle) / tan(fov / 2), i.e. the NDC Y offset.
 */
public final class RangefinderMath {
    public static final String MISS_TEXT = "---";

    public static String formatDistance(double distance, float maxDistance) {
        if (!Double.isFinite(distance) || distance < 0.0) {
            return MISS_TEXT;
        }
        int rounded = (int) Math.floor(distance + 0.5);
        int digits = Integer.toString((int) Math.floor(maxDistance + 0.5)).length();
        String text = Integer.toString(rounded);
        return StringUtils.leftPad(text, digits, '0');
    }

    public static double calculateDrop(double distance, double lookY, float speedPerTick, float gravity, float friction) {
        double traveled = 0.0;
        double vertical = 0.0;
        double speed = speedPerTick;
        double verticalVelocity = lookY * speedPerTick;
        int maxTicks = 20 * 30;
        for (int i = 0; i < maxTicks && traveled < distance && speed > 1.0E-4; i++) {
            double step = Math.min(speed, distance - traveled);
            double ratio = step / speed;
            vertical += verticalVelocity * ratio;
            traveled += step;
            speed *= 1.0f - friction;
            verticalVelocity = verticalVelocity * (1.0f - friction) - gravity;
        }
        return vertical - lookY * distance;
    }

    /**
     * @return NDC Y offset of the impact point, or NaN when the input is not usable.
     */
    public static float projectionY(double drop, double distance, float tanHalfFov) {
        if (!Double.isFinite(drop) || !Float.isFinite(tanHalfFov) || tanHalfFov <= 1.0E-4f) {
            return Float.NaN;
        }
        double angle = Math.atan2(-drop, Math.max(distance, 0.001));
        float projection = (float) (Math.tan(angle) / tanHalfFov);
        return Float.isFinite(projection) ? projection : Float.NaN;
    }

    /**
     * Viewport-space Y (bottom-up, like gl_FragCoord) for an NDC Y offset.
     */
    public static float viewportY(float ndcY, int viewportY, int viewportHeight) {
        return viewportY + (ndcY + 1.0f) * 0.5f * viewportHeight;
    }

    /**
     * Convert a target viewport Y into the local model-unit Y that lands on it.
     * Falls back to the upstream constant projection when the two sample points
     * degenerate.
     */
    public static float calibratedLocalY(float originPx, float unitPx, float targetPx, float fallbackNdcY) {
        float pixelsPerUnit = unitPx - originPx;
        if (!Float.isFinite(originPx) || !Float.isFinite(unitPx) || Math.abs(pixelsPerUnit) < 1.0E-4f) {
            return fallbackNdcY * 80.0f;
        }
        float value = (targetPx - originPx) / pixelsPerUnit;
        if (!Float.isFinite(value)) {
            return fallbackNdcY * 80.0f;
        }
        return Math.max(-1000.0f, Math.min(1000.0f, value));
    }

    public static String debugFormat(float value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private RangefinderMath() {}
}

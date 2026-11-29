package com.tacz.legacy.util.math;

/**
 * Port of upstream TACZ Easing — easing functions for procedural animations.
 */
public class Easing {
    public static double easeOutCubic(double x) {
        return 1 - Math.pow(1 - x, 3);
    }

    /** CL02：上游 CameraSetupEvent.getFovProgress 的无曲线默认缓动。 */
    public static double easeInExpo(double x) {
        return x == 0 ? 0 : Math.pow(2, 10 * (x - 1));
    }
}

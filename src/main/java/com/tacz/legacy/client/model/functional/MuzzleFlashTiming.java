package com.tacz.legacy.client.model.functional;

/** Pure timing policy shared by rendering and regression tests. */
public final class MuzzleFlashTiming {
    private MuzzleFlashTiming() {}
    public static long age(long shot, long shotEpoch, long now, long epoch) {
        if (shot < 0 || shotEpoch != epoch || now < shot) return -1;
        long age = now - shot;
        return age <= 50 ? age : -1;
    }
    public static float scale(long age, float configured) {
        if (age < 0 || age > 50 || !Float.isFinite(configured) || configured <= 0) return 0;
        return 0.5f * configured * Math.min(1f, age / 25f);
    }
}

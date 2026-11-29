package com.tacz.legacy.util.math;

import java.util.Random;

/**
 * Port of upstream TACZ PerlinNoise — generates smooth random noise values
 * by interpolating between random endpoints over a time period.
 */
public class PerlinNoise {
    private final Random random = new Random();
    private final float rangeDown;
    private final float rangeUp;
    private final long periodMs;
    private float prevNum;
    private float num;
    /** SUP-09：与上游一致使用枪械时钟（暂停感知、跨世界 epoch），不用 wall clock。 */
    private long prevTime = com.tacz.legacy.common.foundation.LegacyGunClock.clientNowMillis();
    private long epoch = com.tacz.legacy.common.foundation.LegacyGunClock.currentEpoch();
    private boolean reverse = false;

    public PerlinNoise(float rangeDown, float rangeUp, long periodMs) {
        this.rangeDown = rangeDown;
        this.rangeUp = rangeUp;
        this.periodMs = periodMs;
        prevNum = random.nextFloat() * (rangeUp - rangeDown) + rangeDown;
        num = random.nextFloat() * (rangeUp - rangeDown) + rangeDown;
        if (reverse && prevNum * num > 0) {
            num = -num;
        }
    }

    private static double easeInterpolate(double x) {
        return (3 * Math.pow(x, 2) - 2 * Math.pow(x, 3));
    }

    public void setReverse(boolean reverse) {
        this.reverse = reverse;
    }

    public float getValue() {
        long now = com.tacz.legacy.common.foundation.LegacyGunClock.clientNowMillis();
        long currentEpoch = com.tacz.legacy.common.foundation.LegacyGunClock.currentEpoch();
        if (currentEpoch != epoch) {
            // 跨世界/重载后旧噪声相位失效：重置时间基准与端点，避免大跳变
            epoch = currentEpoch;
            prevTime = now;
            prevNum = random.nextFloat() * (rangeUp - rangeDown) + rangeDown;
            num = random.nextFloat() * (rangeUp - rangeDown) + rangeDown;
            if (reverse && prevNum * num > 0) {
                num = -num;
            }
        }
        long periodTime = now - prevTime;
        long repeat = periodTime / periodMs;
        long partialTime = periodTime % periodMs;
        prevTime += repeat * periodMs;
        double x = easeInterpolate((double) partialTime / (double) periodMs);
        if (repeat == 1) {
            prevNum = num;
            num = random.nextFloat() * (rangeUp - rangeDown) + rangeDown;
            if (reverse && prevNum * num > 0) {
                num = -num;
            }
        } else if (repeat > 1) {
            prevNum = random.nextFloat() * (rangeUp - rangeDown) + rangeDown;
            num = random.nextFloat() * (rangeUp - rangeDown) + rangeDown;
            if (reverse && prevNum * num > 0) {
                num = -num;
            }
        }
        return (float) (prevNum * (1 - x) + num * x);
    }
}

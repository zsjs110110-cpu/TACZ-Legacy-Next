package com.tacz.legacy.util.math;

/**
 * Port of upstream TACZ SecondOrderDynamics — a critically-damped spring system
 * that smoothly follows a target value.
 * <p>
 * Unlike upstream which runs on a background thread at ~6ms intervals, this
 * version is updated explicitly each render frame via {@link #update(float, float)}.
 */
public class SecondOrderDynamics {
    private final float k1;
    private final float k2;
    private final float k3;

    private float py;
    private float pyd;
    private float px;
    private long lastUpdateNanos;

    /**
     * @param f  Natural frequency
     * @param z  Damping coefficient
     * @param r  Initial velocity
     * @param x0 Initial position
     */
    public SecondOrderDynamics(float f, float z, float r, float x0) {
        k1 = (float) (z / (Math.PI * f));
        k2 = (float) (1 / ((2 * Math.PI * f) * (2 * Math.PI * f)));
        k3 = (float) (r * z / (2 * Math.PI * f));

        py = px = x0;
        pyd = 0;
    }

    /**
     * Step the dynamics with an explicit time delta.
     *
     * @param x  target value
     * @param dt time step in seconds (e.g. 0.05 for one tick, or render-frame delta)
     * @return smoothed output
     */
    public float update(float x, float dt) {
        if (Float.isNaN(py)) py = 0;
        if (Float.isNaN(pyd)) pyd = 0;
        if (dt <= 0) dt = 0.001f;

        float xd = (x - px) / dt;
        float y = py + dt * pyd;
        pyd = pyd + dt * (px + k3 * xd - py - k1 * pyd) / k2;
        px = x;
        py = y;
        return py + dt * pyd;
    }

    /**
     * Convenience: update at render frequency using the real elapsed time since the
     * previous call on this instance (SUP-08).
     *
     * 旧实现固定 dt=0.05，导致 60 FPS 下比真实时间快约 3 倍、144 FPS 下快约 7.2 倍；
     * 这里改为按实例上一次更新的纳秒差计算，并钳位到 [1ms, 100ms]，
     * 既保持与帧率无关，又避免暂停/切屏后的巨大跳跃。
     */
    public float update(float x) {
        long now = System.nanoTime();
        float dt = 1.0f / 60.0f;
        if (lastUpdateNanos != 0L) {
            dt = (now - lastUpdateNanos) / 1_000_000_000.0f;
            dt = Math.max(0.001f, Math.min(0.1f, dt));
        }
        lastUpdateNanos = now;
        return update(x, dt);
    }

    public float get() {
        if (Float.isNaN(py)) py = 0;
        if (Float.isNaN(pyd)) pyd = 0;
        return py + 0.05f * pyd;
    }
}

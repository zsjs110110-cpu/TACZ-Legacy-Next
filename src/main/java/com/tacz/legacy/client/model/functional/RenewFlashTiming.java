package com.tacz.legacy.client.model.functional;

/** Render-bound particle lifetime with an explicit pause boundary.
 * Minecraft's timer partial ticks keep moving during pause, so those samples
 * must not advance particle age. The first resumed frame reanchors the clock.
 */
public final class RenewFlashTiming {
    private boolean bound;
    private boolean wasPaused;
    private double last;
    private double age;

    public float alpha(double now) { return alpha(now, false); }

    public float alpha(double now, boolean paused) {
        if (!Double.isFinite(now)) return 0;
        if (paused) {
            wasPaused = true;
            // A queued shot must not acquire a visible lifetime while paused.
            return bound ? currentAlpha() : 0;
        }
        if (!bound) {
            bound = true;
            last = now;
        } else if (wasPaused) {
            // Drop the pause interval, including timer partial-tick drift.
            last = now;
        } else if (now > last) {
            age += now - last;
            last = now;
        }
        wasPaused = false;
        return currentAlpha();
    }

    private float currentAlpha() {
        return age >= 20 ? 0 : age <= 18 ? 1 : (float)((20 - age) / 2);
    }
}

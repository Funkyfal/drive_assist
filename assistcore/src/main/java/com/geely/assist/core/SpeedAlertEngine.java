package com.geely.assist.core;

/**
 * Pure-Java state machine for speed-limit alerts with crossing detection,
 * hysteresis, and a configurable cooldown (default 12s) so fluctuating around
 * the threshold in traffic never spams the driver.
 */
public final class SpeedAlertEngine {
    public static final float HYSTERESIS_KMH = 2.0f;

    private boolean armed = true;
    private long lastAlertMs = Long.MIN_VALUE;

    /**
     * Evaluates a new speed reading.
     *
     * @param enabled     whether speed alerts are enabled
     * @param speedKmh    current vehicle speed in km/h (NaN or <0 ignored)
     * @param limitKmh    configured speed limit in km/h (e.g. 70)
     * @param cooldownMs  minimum ms between consecutive alerts (e.g. 12_000)
     * @param nowMs       monotonic clock timestamp (SystemClock.elapsedRealtime())
     * @return true if an alert should fire right now
     */
    public boolean update(boolean enabled, float speedKmh, int limitKmh, long cooldownMs, long nowMs) {
        if (!enabled || Float.isNaN(speedKmh) || speedKmh < 0f || limitKmh <= 0) {
            return false;
        }
        if (speedKmh < limitKmh - HYSTERESIS_KMH) {
            armed = true;
            return false;
        }
        if (speedKmh >= limitKmh && armed) {
            long cd = Math.max(0L, cooldownMs);
            boolean inCooldown = (lastAlertMs != Long.MIN_VALUE) && (nowMs - lastAlertMs < cd);
            if (!inCooldown) {
                armed = false;
                lastAlertMs = nowMs;
                return true;
            }
            // In cooldown: disarm until speed drops below threshold again
            armed = false;
        }
        return false;
    }

    public void reset() {
        armed = true;
        lastAlertMs = Long.MIN_VALUE;
    }
}

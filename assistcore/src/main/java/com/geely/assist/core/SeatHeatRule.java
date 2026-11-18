package com.geely.assist.core;

/**
 * When a seat's heating should be switched on because someone sat down.
 * Plain Java, tested on a desktop JVM. One instance per seat; not thread-safe.
 * Times are milliseconds on one clock.
 *
 * Someone counts as sitting after SIT_MS of continuous "occupied", and as
 * gone after STAND_MS of continuous "vacant". Once per sit, if the function is
 * enabled and the heating is off, the chosen level is written (at most
 * MAX_WRITES times, SETTLE_MS apart). Heating that is already on is left alone.
 */
public final class SeatHeatRule {
    public static final long SIT_MS = 3_000L;
    public static final long STAND_MS = 5_000L;
    public static final long SETTLE_MS = 4_000L;
    public static final int MAX_WRITES = 3;

    private long occupiedSince = -1;
    private long vacantSince = -1;
    private boolean sitting;
    private boolean handled;
    private int writes;
    private long lastWriteMs = Long.MIN_VALUE / 2;

    public boolean isSitting() { return sitting; }

    /** The car was switched on: if someone is still sitting, apply once more. */
    public void onIgnitionOn() {
        handled = false;
        writes = 0;
    }

    /**
     * One observation.
     * @param occupied null if unreadable (the previous state is kept)
     * @param current  the seat's heating level 0..3, null if unreadable
     * @param level    the wanted level 1..3
     * @return the level to write, or null
     */
    public Integer step(Boolean occupied, Integer current, boolean enabled, int level, long now) {
        if (occupied != null) track(occupied, now);
        if (!sitting || !enabled || handled || current == null) return null;
        if (level < 1 || level > 3) return null;
        if (current != 0) {                          // already heating, or our write took
            handled = true;
            return null;
        }
        if (writes > 0) {
            if (now - lastWriteMs < SETTLE_MS) return null;
            if (writes >= MAX_WRITES) {
                handled = true;
                return null;
            }
        }
        writes++;
        lastWriteMs = now;
        return level;
    }

    private void track(boolean occupied, long now) {
        if (occupied) {
            vacantSince = -1;
            if (occupiedSince < 0) occupiedSince = now;
            if (!sitting && now - occupiedSince >= SIT_MS) {
                sitting = true;
                handled = false;
                writes = 0;
            }
        } else {
            occupiedSince = -1;
            if (vacantSince < 0) vacantSince = now;
            if (sitting && now - vacantSince >= STAND_MS) {
                sitting = false;
                handled = false;
                writes = 0;
            }
        }
    }
}
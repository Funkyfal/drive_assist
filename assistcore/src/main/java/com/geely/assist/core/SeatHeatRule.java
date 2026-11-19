package com.geely.assist.core;

/**
 * When a seat's heating is switched on because someone sat down, and off again
 * when they left. Plain Java, tested on a desktop JVM. One instance per seat;
 * not thread-safe. Times are milliseconds on one clock.
 *
 * Someone counts as sitting after SIT_MS of continuous presence, and as gone
 * after STAND_MS of continuous absence. Once per sit, if the function is
 * enabled and the heating is off, the chosen level is written (at most
 * MAX_WRITES times, SETTLE_MS apart). Heating that is already on is left alone.
 *
 * When the person leaves, heating that WE started is switched off, unless it was
 * changed by hand in the meantime or the function is disabled. Heating that was
 * already on, or that someone else switched on, is never switched off.
 */
public final class SeatHeatRule {
    public static final long SIT_MS = 3_000L;
    public static final long STAND_MS = 5_000L;
    public static final long SETTLE_MS = 4_000L;
    public static final int MAX_WRITES = 3;

    private long presentSince = -1;
    private long absentSince = -1;
    private boolean sitting;
    private boolean handled;
    private int writes;
    private long lastWriteMs = Long.MIN_VALUE / 2;

    // what we started on this sit
    private boolean started;
    private boolean overridden;
    private int ourLevel;

    // switching off after the person left
    private boolean pendingOff;
    private int offWrites;

    public boolean isSitting() { return sitting; }

    /** The car was switched on: if someone is still sitting, apply once more. */
    public void onIgnitionOn() {
        handled = false;
        writes = 0;
        pendingOff = false;
    }

    /**
     * One observation.
     * @param present null if unreadable (the previous state is kept)
     * @param current the seat's heating level 0..3, null if unreadable
     * @param level   the wanted level 1..3
     * @return the level to write (0 switches off), or null
     */
    public Integer step(Boolean present, Integer current, boolean enabled, int level, long now) {
        if (present != null) track(present, now);

        if (pendingOff) return off(current, enabled, now);
        if (!sitting) return null;

        if (started && current != null) {
            if (current == 0) {
                if (now - lastWriteMs >= SETTLE_MS) started = false;   // off by hand or by the car
            } else if (current != ourLevel) {
                overridden = true;                                      // the driver changed it
            }
        }

        if (!enabled || handled || current == null) return null;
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
        started = true;
        overridden = false;
        ourLevel = level;
        return level;
    }

    private Integer off(Integer current, boolean enabled, long now) {
        if (!enabled || (current != null && current == 0)) {
            pendingOff = false;
            return null;
        }
        if (current == null) return null;
        if (offWrites > 0) {
            if (now - lastWriteMs < SETTLE_MS) return null;
            if (offWrites >= MAX_WRITES) {
                pendingOff = false;
                return null;
            }
        }
        offWrites++;
        lastWriteMs = now;
        return 0;
    }

    private void track(boolean present, long now) {
        if (present) {
            absentSince = -1;
            if (presentSince < 0) presentSince = now;
            if (!sitting && now - presentSince >= SIT_MS) {
                sitting = true;
                handled = false;
                writes = 0;
                started = false;
                overridden = false;
                pendingOff = false;
            }
        } else {
            presentSince = -1;
            if (absentSince < 0) absentSince = now;
            if (sitting && now - absentSince >= STAND_MS) {
                sitting = false;
                handled = false;
                writes = 0;
                pendingOff = started && !overridden;
                offWrites = 0;
                started = false;
            }
        }
    }
}
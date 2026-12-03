package com.geely.assist.core;

/**
 * Seat heating that follows a person: switched on when someone sat down, stepped
 * through a plan, and switched off when they left. Plain Java, tested on a
 * desktop JVM. One instance per seat; not thread-safe. Times are milliseconds
 * on one clock.
 *
 * Someone counts as sitting after SIT_MS of continuous presence and as gone
 * after STAND_MS of continuous absence. Once per sit, if the function is enabled
 * and the heating is off, the plan starts. Each level is written at most
 * MAX_WRITES times, SETTLE_MS apart. Heating that is already on is left alone.
 *
 * The plan stops as soon as the level is changed by hand or switched off by hand
 * or by the car. When the person leaves, heating that WE started and nobody
 * changed is switched off, unless the function is disabled.
 */
public final class SeatHeatRule {
    public static final long SIT_MS = 3_000L;
    public static final long STAND_MS = 5_000L;
    public static final long SETTLE_MS = 4_000L;
    public static final int MAX_WRITES = 3;

    /** The levels to go through after sitting down. */
    public static final class Plan {
        private final int[] levels;
        private final long[] durationsMs;

        private Plan(int[] levels, long[] durationsMs) {
            this.levels = levels;
            this.durationsMs = durationsMs;
        }

        /** One level, kept until the person leaves. Null if the level is not 1..3. */
        public static Plan constant(int level) {
            if (level < 1 || level > 3) return null;
            return new Plan(new int[] {level}, new long[0]);
        }

        /**
         * Levels in order; durationsMs[i] is how long levels[i] is kept, so there is one entry
         * fewer than levels (the last level stays until the person leaves). Null if invalid.
         */
        public static Plan adaptive(int[] levels, long[] durationsMs) {
            if (levels == null || levels.length == 0) return null;
            if (durationsMs == null || durationsMs.length != levels.length - 1) return null;
            for (int l : levels) if (l < 1 || l > 3) return null;
            for (long d : durationsMs) if (d < 1_000L) return null;
            return new Plan(levels.clone(), durationsMs.clone());
        }

        int size() { return levels.length; }
        int level(int i) { return levels[i]; }
        long duration(int i) { return durationsMs[i]; }
    }

    private long presentSince = -1;
    private long absentSince = -1;
    private boolean sitting;

    private boolean applied;      // this sit's first apply has been decided (done, skipped or refused)
    private boolean started;      // we switched the heating on in this sit
    private boolean stuck;        // the car ignores our writes: no more tries
    private boolean overridden;   // changed by hand
    private boolean confirmed;    // the seat reached our current target
    private Plan plan;
    private int stage;
    private int target;
    private int previous;
    private int targetWrites;
    private long stageStartMs;
    private long lastWriteMs = Long.MIN_VALUE / 2;

    private boolean pendingOff;
    private int offWrites;

    public boolean isSitting() { return sitting; }

    /** The car was switched on: if someone is still sitting, start again. */
    public void onIgnitionOn() {
        applied = false;
        started = false;
        stuck = false;
        overridden = false;
        confirmed = false;
        pendingOff = false;
    }

    /** One observation, with a constant level (1..3; anything else does nothing). */
    public Integer step(Boolean present, Integer current, boolean enabled, int level, long now) {
        return step(present, current, enabled, Plan.constant(level), now);
    }

    /**
     * One observation.
     * @param present null if unreadable (the previous state is kept)
     * @param current the seat's heating level 0..3, null if unreadable
     * @param wanted  the plan to use for a new sit (a plan already running is not changed)
     * @return the level to write (0 switches off), or null
     */
    public Integer step(Boolean present, Integer current, boolean enabled, Plan wanted, long now) {
        if (present != null) track(present, now);

        if (pendingOff) return off(current, enabled, now);
        if (!sitting || !enabled || current == null || wanted == null) return null;

        if (!applied) {
            applied = true;
            if (current != 0) return null;                  // already heating: hands off
            plan = wanted;
            stage = 0;
            previous = 0;
            target = plan.level(0);
            started = true;
            stuck = false;
            overridden = false;
            confirmed = false;
            targetWrites = 1;
            lastWriteMs = now;
            stageStartMs = now;
            return target;
        }
        if (!started || stuck || overridden) return null;

        if (!confirmed) {
            if (current == target) {
                confirmed = true;
            } else {
                if (now - lastWriteMs < SETTLE_MS) return null;
                if (current != previous) {                  // someone chose another level
                    overridden = true;
                    return null;
                }
                if (targetWrites >= MAX_WRITES) {           // the car ignores us
                    stuck = true;
                    return null;
                }
                targetWrites++;
                lastWriteMs = now;
                return target;
            }
        }
        // the seat is at our target
        if (current == 0) {                                 // switched off by hand or by the car
            started = false;
            return null;
        }
        if (current != target) {                            // changed by hand
            overridden = true;
            return null;
        }
        if (stage + 1 < plan.size() && now - stageStartMs >= plan.duration(stage)) {
            previous = target;
            stage++;
            target = plan.level(stage);
            confirmed = false;
            targetWrites = 1;
            lastWriteMs = now;
            stageStartMs = now;
            return target;
        }
        return null;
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
                applied = false;
                started = false;
                stuck = false;
                overridden = false;
                confirmed = false;
                pendingOff = false;
            }
        } else {
            presentSince = -1;
            if (absentSince < 0) absentSince = now;
            if (sitting && now - absentSince >= STAND_MS) {
                sitting = false;
                pendingOff = started && !overridden;
                offWrites = 0;
                started = false;
            }
        }
    }
}
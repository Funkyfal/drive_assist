package com.geely.modehelper;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Executes user-configured multi-step heating programs (heat / pause / level / repeats)
 * when a heater is manually turned ON from Smart Geely.
 *
 * Strict safety bounds enforced on parse & save:
 *   - max 8 steps per heater
 *   - 1..30 minutes per step
 *   - 1..5 repeats
 *
 * Spec format stored in SharedPreferences ("heat_programs"):
 *   "<enabled 0|1>;<repeats 1..5>;<level:minutes>,<level:minutes>,..."
 *   where level == 0 means Pause (heater OFF), level >= 1 means Heat (1..3 for seats, 1 for binary heaters).
 */
final class HeatProgramRunner {
    private static final String TAG = CarMode.TAG;
    private static final String PREFS = "heat_programs";

    static final int MAX_STEPS = 8;
    static final int MIN_MINUTES = 1;
    static final int MAX_MINUTES = 30;
    static final int MIN_REPEATS = 1;
    static final int MAX_REPEATS = 5;

    static final String[] KEYS = {
            "front_heat", "rear_defrost", "defrost", "wheel_heat", "seat_driver", "seat_passenger"
    };

    static final class Step {
        final int level;   // 0 = pause (OFF), 1..3 = heat level
        final int minutes; // 1..30

        Step(int level, int minutes) {
            this.level = level;
            this.minutes = minutes;
        }
    }

    static final class Program {
        final boolean enabled;
        final int repeats;
        final List<Step> steps;

        Program(boolean enabled, int repeats, List<Step> steps) {
            this.enabled = enabled;
            this.repeats = repeats;
            this.steps = steps;
        }

        String encode() {
            StringBuilder sb = new StringBuilder();
            sb.append(enabled ? '1' : '0').append(';').append(repeats).append(';');
            for (int i = 0; i < steps.size(); i++) {
                if (i > 0) sb.append(',');
                Step s = steps.get(i);
                sb.append(s.level).append(':').append(s.minutes);
            }
            return sb.toString();
        }
    }

    private static final class ActiveRun {
        final String key;
        final Program program;
        int repeatIdx;
        int stepIdx;
        Runnable pendingTask;
        volatile boolean cancelled;

        ActiveRun(String key, Program program) {
            this.key = key;
            this.program = program;
        }
    }

    private static final Map<String, ActiveRun> active = new HashMap<>();
    private static HandlerThread thread;
    private static Handler handler;

    private HeatProgramRunner() { }

    private static synchronized Handler h() {
        if (handler == null) {
            thread = new HandlerThread("heat-programs");
            thread.start();
            handler = new Handler(thread.getLooper());
        }
        return handler;
    }

    static boolean isKnownKey(String key) {
        if (key == null) return false;
        for (String k : KEYS) if (k.equals(key)) return true;
        return false;
    }

    static boolean isSeatKey(String key) {
        return "seat_driver".equals(key) || "seat_passenger".equals(key);
    }

    static Program parse(String key, String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return new Program(false, 1, new ArrayList<>());
        }
        String[] parts = raw.trim().split(";", 3);
        boolean enabled = parts.length >= 1 && "1".equals(parts[0].trim());
        int repeats = 1;
        if (parts.length >= 2) {
            try {
                repeats = Integer.parseInt(parts[1].trim());
            } catch (NumberFormatException ignored) { }
        }
        repeats = Math.max(MIN_REPEATS, Math.min(MAX_REPEATS, repeats));

        int maxLvl = isSeatKey(key) ? 3 : 1;
        List<Step> steps = new ArrayList<>();
        if (parts.length >= 3 && !parts[2].trim().isEmpty()) {
            for (String tok : parts[2].trim().split(",")) {
                if (steps.size() >= MAX_STEPS) break;
                String[] kv = tok.trim().split(":", 2);
                if (kv.length != 2) continue;
                try {
                    int lvl = Math.max(0, Math.min(maxLvl, Integer.parseInt(kv[0].trim())));
                    int mins = Math.max(MIN_MINUTES, Math.min(MAX_MINUTES, Integer.parseInt(kv[1].trim())));
                    steps.add(new Step(lvl, mins));
                } catch (NumberFormatException ignored) { }
            }
        }
        return new Program(enabled, repeats, steps);
    }

    static synchronized String getRaw(Context ctx, String key) {
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return sp.getString(key, "");
    }

    static synchronized String save(Context ctx, String key, String rawSpec) {
        if (!isKnownKey(key)) return "";
        Program clean = parse(key, rawSpec);
        String encoded = clean.encode();
        ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(key, encoded).commit();
        cancel(key);
        Log.i(TAG, "heat_prog: saved " + key + " = " + encoded);
        return encoded;
    }

    static synchronized Bundle snapshot(Context ctx) {
        Bundle b = new Bundle();
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        for (String k : KEYS) {
            b.putString("prog_" + k, sp.getString(k, ""));
            ActiveRun r = active.get(k);
            if (r != null && !r.cancelled) {
                b.putString("active_" + k, "Шаг " + (r.stepIdx + 1) + "/" + r.program.steps.size()
                        + " · цикл " + (r.repeatIdx + 1) + "/" + r.program.repeats);
            }
        }
        return b;
    }

    /**
     * Starts the configured program for {@code key} if enabled and non-empty.
     * Returns true if a program took over control (already applying step 0).
     */
    static synchronized boolean startIfEnabled(Context ctx, String key) {
        if (!isKnownKey(key)) return false;
        Program prog = parse(key, getRaw(ctx, key));
        if (!prog.enabled || prog.steps.isEmpty()) return false;

        cancel(key);
        final Context app = ctx.getApplicationContext();
        final ActiveRun run = new ActiveRun(key, prog);
        active.put(key, run);
        Log.i(TAG, "heat_prog: starting " + key + " (" + prog.steps.size() + " steps x " + prog.repeats + ")");
        advance(app, run);
        return true;
    }

    static synchronized void cancel(String key) {
        ActiveRun r = active.remove(key);
        if (r != null) {
            r.cancelled = true;
            if (r.pendingTask != null && handler != null) {
                handler.removeCallbacks(r.pendingTask);
            }
            Log.i(TAG, "heat_prog: cancelled " + key);
        }
    }

    static synchronized void cancelAll() {
        List<String> keys = new ArrayList<>(active.keySet());
        for (String k : keys) cancel(k);
    }

    private static void advance(Context app, ActiveRun run) {
        synchronized (HeatProgramRunner.class) {
            if (run.cancelled || active.get(run.key) != run) return;
            if (run.stepIdx >= run.program.steps.size()) {
                run.stepIdx = 0;
                run.repeatIdx++;
            }
            if (run.repeatIdx >= run.program.repeats) {
                active.remove(run.key);
                Log.i(TAG, "heat_prog: finished " + run.key + " -> turning OFF");
                h().post(() -> applyLevel(app, run.key, 0));
                return;
            }
            final Step step = run.program.steps.get(run.stepIdx);
            final int sNum = run.stepIdx + 1;
            final int rNum = run.repeatIdx + 1;
            run.stepIdx++;
            Log.i(TAG, "heat_prog: " + run.key + " cycle " + rNum + "/" + run.program.repeats
                    + " step " + sNum + "/" + run.program.steps.size()
                    + " -> level=" + step.level + " for " + step.minutes + " min");

            h().post(() -> applyLevel(app, run.key, step.level));
            Runnable next = () -> advance(app, run);
            run.pendingTask = next;
            h().postDelayed(next, step.minutes * 60_000L);
        }
    }

    private static void applyLevel(Context app, String key, int level) {
        try {
            if ("front_heat".equals(key)) {
                CarStatus.get(app).writeHvacFlag("front_heat", level > 0);
            } else if ("rear_defrost".equals(key)) {
                CarStatus.get(app).writeHvacFlag("rear_defrost", level > 0);
            } else if ("defrost".equals(key)) {
                CarStatus.get(app).writeHvacFlag("defrost", level > 0);
            } else if ("wheel_heat".equals(key)) {
                CarStatus.get(app).writeWheelHeat(level > 0 ? 1 : 0);
            } else if ("seat_driver".equals(key)) {
                SeatHeatAutomation.start(app).applyNow(SeatHeatAutomation.DRIVER, level);
            } else if ("seat_passenger".equals(key)) {
                SeatHeatAutomation.start(app).applyNow(SeatHeatAutomation.PASSENGER, level);
            }
        } catch (Throwable t) {
            Log.w(TAG, "heat_prog: applyLevel(" + key + "," + level + ") failed: " + t);
        }
    }
}

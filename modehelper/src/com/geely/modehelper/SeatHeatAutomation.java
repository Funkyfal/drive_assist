package com.geely.modehelper;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import com.geely.assist.core.DoorPresence;
import com.geely.assist.core.OnOffTracker;
import com.geely.assist.core.SeatHeatRule;
import com.geely.assist.core.SeatPresence;

/**
 * Seat heating that follows a person (see SeatHeatRule). Settings per seat live
 * in SharedPreferences "seat": drv_/psg_ enabled, level (constant level 1..3),
 * adaptive (strong, medium, weak), a1 and a2 (minutes of the first two stages).
 * It acts only while the car is on, writes only the seat-heating property of the
 * two front seats, and logs every change of the signals it looks at to EventLog.
 *
 * "Someone is there": the driver's seat belt; for the passenger, who has no
 * working sensor on this car, the door (see DoorPresence), experimental.
 */
final class SeatHeatAutomation {
    static final String TAG = CarMode.TAG;

    /** HVAC_SEAT_TEMPERATURE per seat area: 0 off, 1 weak, 2 medium, 3 strong. */
    static final int PROP_SEAT_HEAT = 356517131;
    /** Seat-belt state, 0 when nobody is belted. Works for the driver only on this car. */
    static final int PROP_BELT_DRIVER = 557884820;
    static final int PROP_BELT_PASSENGER = 557884821;
    /** Front passenger occupancy sensor from the catalog; silent on this car. */
    static final int PROP_PASSENGER_OCCUPANCY = 557885046;
    /** Per door area (1, 4, 16, 64): 1 open, 2 closed. */
    static final int PROP_DOOR_OPEN = 641736873;
    static final int AREA_DRIVER = 1, AREA_PASSENGER = 4;
    static final String DRIVER = "drv", PASSENGER = "psg";

    private static final String PREFS = "seat";
    private static final long TICK_MS = 1_000L;
    private static final long RETRY_MS = 15_000L;
    private static final int DEFAULT_STAGE_MIN = 2;

    private static SeatHeatAutomation instance;

    /** Starts the automation once per process; later calls return the same one. */
    static synchronized SeatHeatAutomation start(Context ctx) {
        if (instance == null) {
            instance = new SeatHeatAutomation(ctx.getApplicationContext());
            instance.thread.start();
        }
        return instance;
    }

    private final SharedPreferences prefs;
    private final CarLink link;
    private final Thread thread;
    private volatile boolean running = true;
    private final OnOffTracker vehicle = new OnOffTracker(ModeMemory.VEHICLE_ON);
    private final Seat driver = new Seat(DRIVER, AREA_DRIVER, PROP_BELT_DRIVER, 0, false);
    private final Seat passenger = new Seat(PASSENGER, AREA_PASSENGER, PROP_BELT_PASSENGER,
            PROP_PASSENGER_OCCUPANCY, true);
    private int blindTicks;
    private boolean linked;

    private SeatHeatAutomation(Context app) {
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.link = new CarLink(app);
        this.thread = new Thread(this::loop, "seat-heat");
        this.thread.setDaemon(true);
    }

    // ---------------------------------------------------------------- settings

    private Seat seatByKey(String key) {
        if (DRIVER.equals(key)) return driver;
        if (PASSENGER.equals(key)) return passenger;
        return null;
    }

    /** Changes a seat's settings; null leaves a value alone. False if the input is not valid. */
    synchronized boolean set(String seat, Boolean enabled, Integer level, Boolean adaptive,
                             Integer a1, Integer a2) {
        Seat s = seatByKey(seat);
        boolean bad = s == null
                || (level != null && (level < 1 || level > 3))
                || (a1 != null && (a1 < 1 || a1 > 30))
                || (a2 != null && (a2 < 1 || a2 > 30));
        if (bad) {
            EventLog.i("seat: settings refused: seat=" + seat + " enabled=" + enabled + " level=" + level
                    + " adaptive=" + adaptive + " a1=" + a1 + " a2=" + a2);
            return false;
        }
        SharedPreferences.Editor e = prefs.edit();
        if (enabled != null) e.putBoolean(seat + "_enabled", enabled);
        if (level != null) e.putInt(seat + "_level", level);
        if (adaptive != null) e.putBoolean(seat + "_adaptive", adaptive);
        if (a1 != null) e.putInt(seat + "_a1", a1);
        if (a2 != null) e.putInt(seat + "_a2", a2);
        e.apply();
        EventLog.i("seat: " + seat + " settings enabled=" + enabled + " level=" + level
                + " adaptive=" + adaptive + " a1=" + a1 + " a2=" + a2);
        return true;
    }

    /** Writes a level to a seat right now (a manual test); only while the car is on. */
    synchronized boolean applyNow(String seat, int level) {
        Seat s = seatByKey(seat);
        if (s == null || level < 0 || level > 3) {
            EventLog.i("seat: manual write refused: seat=" + seat + " level=" + level);
            return false;
        }
        Integer v = vehicle.last();
        if (v == null || v != ModeMemory.VEHICLE_ON) {
            EventLog.i("seat: manual write refused, the car is not on (vehicle=" + v + ")");
            return false;
        }
        boolean ok = link.ensure() && link.writeInt(PROP_SEAT_HEAT, s.area, level);
        EventLog.i("seat: " + seat + " manual WRITE heat " + level + " ok=" + ok);
        return ok;
    }

    /** Settings plus the latest readings, for the app and adb. -1 means unknown. */
    synchronized Bundle snapshot() {
        Bundle b = new Bundle();
        for (Seat s : new Seat[] {driver, passenger}) {
            b.putBoolean(s.key + "_enabled", prefs.getBoolean(s.key + "_enabled", false));
            b.putInt(s.key + "_level", prefs.getInt(s.key + "_level", 1));
            b.putBoolean(s.key + "_adaptive", prefs.getBoolean(s.key + "_adaptive", false));
            b.putInt(s.key + "_a1", prefs.getInt(s.key + "_a1", DEFAULT_STAGE_MIN));
            b.putInt(s.key + "_a2", prefs.getInt(s.key + "_a2", DEFAULT_STAGE_MIN));
            b.putInt(s.key + "_occupied", s.lastPresent == null ? -1 : (s.lastPresent ? 1 : 0));
            b.putInt(s.key + "_heat", s.lastHeat == null ? -1 : s.lastHeat);
            b.putInt(s.key + "_belt", s.lastBelt == null ? -1 : s.lastBelt);
            b.putInt(s.key + "_occ", s.lastOcc == null ? -1 : s.lastOcc);
            b.putInt(s.key + "_door", s.lastDoor == null ? -1 : s.lastDoor);
        }
        Integer v = vehicle.last();
        b.putInt("vehicle", v == null ? -1 : v);
        b.putBoolean("linked", linked);
        return b;
    }

    // ---------------------------------------------------------------- loop

    private void loop() {
        while (running) {
            long sleep = TICK_MS;
            try {
                if (!link.ensure()) sleep = RETRY_MS;
                else tick(SystemClock.elapsedRealtime());
            } catch (Throwable t) { Log.w(TAG, "seat: " + t); }
            try { Thread.sleep(sleep); } catch (InterruptedException e) { return; }
        }
    }

    private synchronized void tick(long now) {
        Integer vs = link.readInt(ModeMemory.PROP_VEHICLE_STATE, 0);
        if (vehicle.update(vs) == OnOffTracker.Edge.TURNED_ON) {
            EventLog.i("seat: ignition on");
            driver.rule.onIgnitionOn();
            passenger.rule.onIgnitionOn();
        }
        boolean carOn = vs != null && vs == ModeMemory.VEHICLE_ON;
        boolean any = vs != null;
        any |= driver.observe(now, carOn);
        any |= passenger.observe(now, carOn);
        linked = any;
        if (any) {
            blindTicks = 0;
        } else if (++blindTicks >= 6) {
            // The binder may be dead after a suspend; reconnect.
            EventLog.i("seat: no readings, reconnecting");
            link.close();
            blindTicks = 0;
        }
    }

    // ---------------------------------------------------------------- one seat

    private final class Seat {
        final String key;
        final int area, beltProp, occProp;
        final boolean useDoor;
        final SeatHeatRule rule = new SeatHeatRule();
        final DoorPresence doorPresence = new DoorPresence();
        Integer lastBelt, lastOcc, lastDoor, lastHeat;
        Boolean lastPresent;

        Seat(String key, int area, int beltProp, int occProp, boolean useDoor) {
            this.key = key;
            this.area = area;
            this.beltProp = beltProp;
            this.occProp = occProp;
            this.useDoor = useDoor;
        }

        /** Logs a change of one signal and returns the value to remember. */
        private Integer note(String what, Integer last, Integer now) {
            if (now != null && !now.equals(last)) {
                EventLog.i("seat: " + key + " " + what + " " + last + " -> " + now);
                return now;
            }
            return last;
        }

        /** The plan for a new sit, from the settings. */
        private SeatHeatRule.Plan plan() {
            if (prefs.getBoolean(key + "_adaptive", false)) {
                long d1 = prefs.getInt(key + "_a1", DEFAULT_STAGE_MIN) * 60_000L;
                long d2 = prefs.getInt(key + "_a2", DEFAULT_STAGE_MIN) * 60_000L;
                return SeatHeatRule.Plan.adaptive(new int[] {3, 2, 1}, new long[] {d1, d2});
            }
            return SeatHeatRule.Plan.constant(prefs.getInt(key + "_level", 1));
        }

        /** Reads the seat and, when the car is on, lets the rule decide. True if anything was readable. */
        boolean observe(long now, boolean carOn) {
            Integer belt = link.readInt(beltProp, 0);
            Integer occ = occProp == 0 ? null : link.readInt(occProp, 0);
            Integer door = link.readInt(PROP_DOOR_OPEN, area);
            Integer heat = link.readInt(PROP_SEAT_HEAT, area);
            lastBelt = note("belt", lastBelt, belt);
            lastOcc = note("occupancy", lastOcc, occ);
            lastDoor = note("door", lastDoor, door);
            lastHeat = note("heat", lastHeat, heat);

            Boolean present = SeatPresence.of(belt, occ);
            if (useDoor) {
                Boolean byDoor = doorPresence.update(door);
                if ((present == null || !present) && byDoor != null) present = byDoor;
            }
            if (present != null && !present.equals(lastPresent)) {
                EventLog.i("seat: " + key + " present " + lastPresent + " -> " + present);
                lastPresent = present;
            }
            if (carOn) {
                boolean enabled = prefs.getBoolean(key + "_enabled", false);
                Integer w = rule.step(present, heat, enabled, plan(), now);
                if (w != null) {
                    boolean ok = link.writeInt(PROP_SEAT_HEAT, area, w);
                    EventLog.i("seat: " + key + " WRITE heat " + w + " ok=" + ok
                            + (w == 0 ? " (left the seat)" : " (plan)"));
                }
            }
            return belt != null || occ != null || heat != null || door != null;
        }
    }
}
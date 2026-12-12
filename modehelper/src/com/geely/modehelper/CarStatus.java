package com.geely.modehelper;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;

import com.geely.assist.core.StatusFormat;

/**
 * What the overlay shows, read from the car on demand (and cached for a third
 * of a second): outside temperature, battery percentage, gear, fan speed and
 * the cabin temperature setpoints of the two sides. Read-only.
 */
final class CarStatus {
    static final int PROP_OUTSIDE_TEMP = 557884279;     // int, degrees C = (raw - 80) / 2
    static final int PROP_SOC = 557885165;              // float, percent
    static final int PROP_GEAR = 289408001;             // 1 N, 2 R, 4 P, 8 D
    static final int PROP_SPEED = 291504647;            // PERF_VEHICLE_SPEED, float, km/h
    /** Cabin temperature setpoint, float degrees C; readable per seat area (1 driver, 4 passenger). */
    static final int PROP_HVAC_SETPOINT = 358614275;
    /** Fan speed; 0 while the climate is off (the stock bar then says OFF). */
    static final int PROP_FAN_SPEED = 356517120;
    static final int FAN_AREA = 117;
    /** Verified HVAC boolean properties (READ_WRITE on {75, 0, 1, 2}). */
    static final int PROP_HVAC_POWER = 354419984;
    static final int PROP_HVAC_AC = 354419973;
    static final int PROP_HVAC_DEFROST = 354419975;
    /** Electric window defroster (0x15200514, boolean): area 1 = front windshield, area 2 = rear window. */
    static final int PROP_HVAC_ELECTRIC_DEFROST = 354419988;
    /** Geely door lock state per door (0x264020aa, INT32, areas 1, 4, 16, 64). */
    static final int PROP_DOOR_LOCK = 641736874;
    /** Steering wheel heat (0x1140050d, INT32, area 0, -2..2; 0x2140a353 AC_SWHEAT). */
    static final int PROP_WHEEL_HEAT = 0x1140050d;
    static final int PROP_AC_SWHEAT = 0x2140a353;

    private static final int[] HVAC_FLAG_AREAS = {75, 0, 1, 2};
    private static final int[] REAR_DEFROST_AREAS = {2};
    private static final int[] FRONT_HEAT_AREAS = {1};
    private static final int[] LOCK_AREAS = {1, 4, 16, 64};

    private static CarStatus instance;

    static synchronized CarStatus get(Context ctx) {
        if (instance == null) instance = new CarStatus(ctx.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final CarLink link;
    private Bundle cache;
    private long cachedAt;

    private CarStatus(Context app) {
        this.app = app;
        this.link = new CarLink(app);
    }

    /** The readings; floats that cannot be read are NaN, the gear and the fan are -1. */
    synchronized Bundle read(int areaLeft, int areaRight) {
        long now = SystemClock.elapsedRealtime();
        if (cache != null && now - cachedAt < 300) return new Bundle(cache);
        Bundle b = new Bundle();
        boolean ok = link.ensure();
        b.putBoolean("linked", ok);
        Float outside = null, soc = null, speed = null, left = null, right = null;
        int gear = -1, fan = -1;
        int hvacPower = -1, hvacAc = -1, hvacDefrost = -1, hvacRearDefrost = -1, hvacFrontHeat = -1, doorLock = -1;
        int wheelHeat = -1, acSwHeat = -1;
        boolean doorLockAvail = false;
        if (ok) {
            outside = StatusFormat.outsideCelsius(link.readInt(PROP_OUTSIDE_TEMP, 0));
            soc = link.readFloat(PROP_SOC, 0);
            if (soc == null) soc = link.readFloat(PROP_SOC, 1);
            speed = link.readFloat(PROP_SPEED, 0);
            if (speed == null) speed = link.readFloat(PROP_SPEED, 1);
            for (int a : new int[] {0, 1, 16777216}) {
                Integer g = link.readInt(PROP_GEAR, a);
                if (g != null) { gear = g; break; }
            }
            Integer f = link.readInt(PROP_FAN_SPEED, FAN_AREA);
            if (f != null) fan = f;
            left = link.readNumber(PROP_HVAC_SETPOINT, areaLeft);
            right = link.readNumber(PROP_HVAC_SETPOINT, areaRight);

            hvacPower = readBoolFlag(PROP_HVAC_POWER, HVAC_FLAG_AREAS);
            hvacAc = readBoolFlag(PROP_HVAC_AC, HVAC_FLAG_AREAS);
            hvacDefrost = readBoolFlag(PROP_HVAC_DEFROST, HVAC_FLAG_AREAS);
            hvacRearDefrost = readBoolFlag(PROP_HVAC_ELECTRIC_DEFROST, REAR_DEFROST_AREAS);
            hvacFrontHeat = readBoolFlag(PROP_HVAC_ELECTRIC_DEFROST, FRONT_HEAT_AREAS);

            Integer wh = link.readInt(PROP_WHEEL_HEAT, 0);
            Integer acSw = link.readInt(PROP_AC_SWHEAT, 0);
            if (wh != null) wheelHeat = wh;
            else if (acSw != null) wheelHeat = acSw;
            if (acSw != null) acSwHeat = acSw;

            int[] lockAreas = link.areasFor(PROP_DOOR_LOCK);
            if (lockAreas == null || lockAreas.length == 0) lockAreas = LOCK_AREAS;
            Integer rawLock = readIntFirst(PROP_DOOR_LOCK, lockAreas);
            if (rawLock != null) {
                doorLockAvail = true;
                boolean invert = OverlayConfig.of(app).get("door_lock_inv") == 1;
                int normalized = (rawLock != 0) ? 1 : 0;
                doorLock = invert ? (1 - normalized) : normalized;
            }
        }
        b.putFloat("outside", outside == null ? Float.NaN : outside);
        b.putFloat("soc", soc == null ? Float.NaN : soc);
        b.putFloat("speed", speed == null ? Float.NaN : speed);
        b.putInt("gear", gear);
        b.putInt("fan", fan);
        b.putFloat("sp_l", left == null ? Float.NaN : left);
        b.putFloat("sp_r", right == null ? Float.NaN : right);
        b.putInt("hvac_power", hvacPower);
        b.putInt("hvac_ac", hvacAc);
        b.putInt("hvac_defrost", hvacDefrost);
        b.putInt("hvac_rear_defrost", hvacRearDefrost);
        b.putInt("hvac_front_heat", hvacFrontHeat);
        b.putInt("wheel_heat", wheelHeat);
        b.putInt("ac_swheat", acSwHeat);
        b.putInt("door_lock", doorLock);
        b.putBoolean("door_lock_avail", doorLockAvail);

        WifiControl.Summary wifi = WifiControl.summary(app);
        b.putBoolean("wifi_enabled", wifi.enabled);
        b.putBoolean("wifi_connected", wifi.connected);
        b.putString("wifi_ssid", wifi.ssid);
        b.putInt("wifi_level", wifi.level);

        DisplayState.Snapshot ds = DisplayState.read(app);
        b.putBoolean("dark", ds.dark);
        b.putBoolean("carplay", ds.carPlay);
        b.putBoolean("media_pill", ds.mediaPill);
        b.putString("fg_pkg", ds.fgPkg);
        b.putInt("ui_mode", ds.uiMode);
        b.putBoolean("cp_wireless", WirelessCarplay.isEnabled(app));
        b.putString("cp_target_mac", WirelessCarplay.getTargetMac(app));
        b.putString("cp_bt_devices", WirelessCarplay.encodeBondedDevices());

        cache = b;
        cachedAt = now;
        return new Bundle(b);
    }

    synchronized boolean writeHvacFlag(String which, boolean on) {
        if (!link.ensure()) return false;
        int prop;
        int[] areas = HVAC_FLAG_AREAS;
        if ("power".equals(which)) prop = PROP_HVAC_POWER;
        else if ("ac".equals(which)) prop = PROP_HVAC_AC;
        else if ("defrost".equals(which)) prop = PROP_HVAC_DEFROST;
        else if ("rear_defrost".equals(which)) { prop = PROP_HVAC_ELECTRIC_DEFROST; areas = REAR_DEFROST_AREAS; }
        else if ("front_heat".equals(which)) { prop = PROP_HVAC_ELECTRIC_DEFROST; areas = FRONT_HEAT_AREAS; }
        else return false;
        boolean ok = writeBoolFlag(prop, areas, on);
        if (ok) cache = null;
        return ok;
    }

    synchronized boolean writeWheelHeat(int level) {
        if (!link.ensure()) return false;
        int clamped = Math.max(0, Math.min(2, level));
        boolean ok = link.writeInt(PROP_WHEEL_HEAT, 0, clamped);
        if (!ok) ok = link.writeInt(PROP_AC_SWHEAT, 0, clamped > 0 ? 1 : 0);
        if (ok) cache = null;
        return ok;
    }

    private Integer readIntFirst(int prop, int[] areas) {
        for (int a : areas) {
            Integer v = link.readInt(prop, a);
            if (v != null) return v;
        }
        return null;
    }

    private int readBoolFlag(int prop, int[] areas) {
        for (int a : areas) {
            Boolean v = link.readBool(prop, a);
            if (v != null) return v ? 1 : 0;
        }
        return -1;
    }

    private boolean writeBoolFlag(int prop, int[] areas, boolean value) {
        for (int a : areas) {
            if (link.writeBool(prop, a, value)) return true;
        }
        return false;
    }
}
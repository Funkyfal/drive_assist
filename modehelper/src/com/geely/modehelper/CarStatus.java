package com.geely.modehelper;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;

import com.geely.assist.core.RangeEstimator;
import com.geely.assist.core.StatusFormat;

/**
 * What the overlay shows, read from the car on demand (and cached for a third
 * of a second): outside temperature, battery percentage, gear, fan speed and
 * the cabin temperature setpoints of the two sides. Read-only.
 */
final class CarStatus {
    static final int PROP_OUTSIDE_TEMP = 557884279;     // int, degrees C = (raw - 80) / 2
    static final int PROP_INFO_VIN = 0x11100100;        // 286261504, INFO_VIN String
    static final int PROP_SOC = 557885165;              // float, percent
    static final int PROP_ODOMETER = 289407492;         // float/int, cumulative km
    static final int PROP_GEAR = 289408001;             // 1 N, 2 R, 4 P, 8 D
    static final int PROP_SPEED = 291504647;            // PERF_VEHICLE_SPEED, float, km/h
    /** Cabin temperature setpoint, float degrees C; readable per seat area (1 driver, 4 passenger). */
    static final int PROP_HVAC_SETPOINT = 358614275;
    /** Fan speed; 0 while the climate is off (the stock bar then says OFF). */
    static final int PROP_FAN_SPEED = 356517120;
    /** Airflow direction bitmask (1=FACE, 2=FLOOR, 3=FACE|FLOOR, 4=DEFROST, 6=DEFROST|FLOOR). */
    static final int PROP_FAN_DIR = 356517121;
    static final int PROP_FAN_DIR_GEELY = 557846560;
    static final int FAN_AREA = 117;
    /** Verified HVAC boolean properties (READ_WRITE on {75, 0, 1, 2}). */
    static final int PROP_HVAC_POWER = 354419984;
    static final int PROP_HVAC_AC = 354419973;
    static final int PROP_HVAC_DEFROST = 354419975;
    /** Electric window defroster (0x15200514, boolean): area 2 = rear window. */
    static final int PROP_HVAC_ELECTRIC_DEFROST = 354419988;
    /** Front windshield electric heat (0x2140b041 MMI_WASH_HEAT, INT32, area 0x75: 1=ON, 2=OFF). */
    static final int PROP_FRONT_WIND_HEAT = 0x2140b041;
    /** Front windshield heat BCM status fallback (0x21401039 HVAC_FRONTWIND_SHIELD_WARM, INT32). */
    static final int PROP_FRONT_WIND_WARM_STS = 0x21401039;
    /** Geely door lock state per door (0x264020aa, INT32, areas 1, 4, 16, 64). */
    static final int PROP_DOOR_LOCK = 641736874;
    /** Power windows (0=closed, 100=open): areas 16=FL, 64=FR, 256=RL, 1024=RR. */
    static final int PROP_WINDOW_POS = 322964416;
    static final int PROP_WINDOW_POS_GEELY = 591405227;
    /** Trunk / hood latch actuation (DOOR_MOVE = 0x16400b01) and position (DOOR_POS = 373295872). */
    static final int PROP_DOOR_MOVE = 0x16400b01;
    static final int PROP_DOOR_POS = 373295872;
    static final int AREA_HOOD = 0x10000000;
    static final int AREA_REAR_TRUNK = 0x20000000;
    static final int PROP_HOOD_STATUS = 0x2140801e;
    /** Front wiper maintenance / service position (0x2140a80e FRONT_WIPER_MAINTAN_CYCLE, INT32, area 0). */
    static final int PROP_WIPER_SERVICE = 0x2140a80e;
    /** Ignition state (557875211: 4 = ON/READY when driver is inside, 3 = standby/exited). */
    static final int PROP_IGNITION_GEELY = 557875211;
    static final int PROP_IGNITION = 289408009;
    /** Steering wheel heat (0x1140050d, INT32, area 0, -2..2; 0x2140a353 AC_SWHEAT). */
    static final int PROP_WHEEL_HEAT = 0x1140050d;
    static final int PROP_AC_SWHEAT = 0x2140a353;
    /** Drive mode (0=ECO, 1=Comfort, 2=Sport) and regen level (0=Low, 1=Mid, 2=High). */
    static final int PROP_DRIVE = CarMode.PROP_DRIVE;
    static final int PROP_REGEN = CarMode.PROP_REGEN;

    private static final int[] HVAC_FLAG_AREAS = {75, 0, 1, 2};
    private static final int[] REAR_DEFROST_AREAS = {2};
    private static final int[] FRONT_HEAT_AREAS = {0x75, 0};
    private static final int[] LOCK_AREAS = {1, 4, 16, 64};

    private static CarStatus instance;

    static synchronized CarStatus get(Context ctx) {
        if (instance == null) instance = new CarStatus(ctx.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final CarLink link;
    private final SharedPreferences rangePrefs;
    private final RangeEstimator rangeEst = new RangeEstimator(39.4, 50.0);
    private long lastRangeSaveMs;
    private int lastWiperServiceSet = -1;
    private Bundle cache;
    private long cachedAt;

    private CarStatus(Context app) {
        this.app = app;
        this.link = new CarLink(app);
        this.rangePrefs = app.getSharedPreferences("range_est", Context.MODE_PRIVATE);
        String saved = rangePrefs.getString("win_v2", null);
        if (saved != null) rangeEst.load(saved);
    }

    /** The readings; floats that cannot be read are NaN, the gear and the fan are -1. */
    synchronized Bundle read(int areaLeft, int areaRight) {
        long now = SystemClock.elapsedRealtime();
        if (cache != null && now - cachedAt < 300) return new Bundle(cache);
        Bundle b = new Bundle();
        boolean ok = link.ensure();
        b.putBoolean("linked", ok);
        Float outside = null, soc = null, speed = null, left = null, right = null, odo = null;
        float chargeKw = Float.NaN;
        boolean charging = false;
        boolean drvDoorOpen = false;
        int gear = -1, fan = -1, fanDir = -1, ignition = -1;
        int hvacPower = -1, hvacAc = -1, hvacDefrost = -1, hvacRearDefrost = -1, hvacFrontHeat = -1, doorLock = -1;
        int wheelHeat = -1, acSwHeat = -1;
        int driveMode = -1, regenMode = -1, wiperService = -1;
        int hoodOpen = -1, trunkOpen = -1;
        boolean doorLockAvail = false;
        if (ok) {
            outside = StatusFormat.outsideCelsius(link.readInt(PROP_OUTSIDE_TEMP, 0));
            soc = link.readFloat(PROP_SOC, 0);
            if (soc == null) soc = link.readFloat(PROP_SOC, 1);
            odo = link.readNumber(PROP_ODOMETER, 0);
            if (odo == null) odo = link.readNumber(PROP_ODOMETER, 1);
            Integer chgSw = link.readInt(CarMode.CHARGE_SWITCH, 0);
            charging = (chgSw != null && chgSw == CarMode.CHARGE_ON);
            if (charging) {
                Float cAmp = link.readFloat(CarMode.CHARGE_CURRENT, 0);
                if (cAmp == null) cAmp = link.readFloat(CarMode.CHARGE_CURRENT, 1);
                Float cVolt = link.readFloat(CarMode.CHARGE_VOLTAGE, 0);
                if (cVolt == null) cVolt = link.readFloat(CarMode.CHARGE_VOLTAGE, 1);
                if (cAmp != null && cVolt != null && cAmp >= 0f && cVolt > 50f) {
                    chargeKw = (cAmp * cVolt) / 1000.0f;
                }
            }
            Integer drvDoor = link.readInt(SeatHeatAutomation.PROP_DOOR_OPEN, SeatHeatAutomation.AREA_DRIVER);
            if (drvDoor == null) drvDoor = link.readInt(PROP_DOOR_POS, SeatHeatAutomation.AREA_DRIVER);
            drvDoorOpen = (drvDoor != null && drvDoor == 1);
            speed = link.readFloat(PROP_SPEED, 0);
            if (speed == null) speed = link.readFloat(PROP_SPEED, 1);
            for (int a : new int[] {0, 1, 16777216}) {
                Integer g = link.readInt(PROP_GEAR, a);
                if (g != null) { gear = g; break; }
            }
            Integer ign = readIntFirst(PROP_IGNITION_GEELY, new int[] {0, 1});
            if (ign == null) ign = readIntFirst(PROP_IGNITION, new int[] {0, 1});
            if (ign != null) ignition = ign;
            Integer f = link.readInt(PROP_FAN_SPEED, FAN_AREA);
            if (f != null) fan = f;
            Integer fd = readIntFirst(PROP_FAN_DIR, new int[] {FAN_AREA, 0, 1});
            if (fd == null) fd = readIntFirst(PROP_FAN_DIR_GEELY, new int[] {0, FAN_AREA, 1});
            if (fd != null) fanDir = fd;
            left = link.readNumber(PROP_HVAC_SETPOINT, areaLeft);
            right = link.readNumber(PROP_HVAC_SETPOINT, areaRight);

            hvacPower = readBoolFlag(PROP_HVAC_POWER, HVAC_FLAG_AREAS);
            hvacAc = readBoolFlag(PROP_HVAC_AC, HVAC_FLAG_AREAS);
            hvacDefrost = readBoolFlag(PROP_HVAC_DEFROST, HVAC_FLAG_AREAS);
            hvacRearDefrost = readBoolFlag(PROP_HVAC_ELECTRIC_DEFROST, REAR_DEFROST_AREAS);
            hvacFrontHeat = readBoolFlag(PROP_FRONT_WIND_HEAT, FRONT_HEAT_AREAS);
            if (hvacFrontHeat < 0) {
                Integer fh = readIntFirst(PROP_FRONT_WIND_HEAT, FRONT_HEAT_AREAS);
                if (fh != null) hvacFrontHeat = (fh == 1) ? 1 : 0;
            }

            Integer wh = link.readInt(PROP_WHEEL_HEAT, 0);
            Integer acSw = link.readInt(PROP_AC_SWHEAT, 0);
            if (wh != null) wheelHeat = wh;
            else if (acSw != null) wheelHeat = acSw;
            if (acSw != null) acSwHeat = acSw;

            Integer dm = readIntFirst(PROP_DRIVE, CarMode.DRIVE_AREAS);
            if (dm != null) {
                if (dm == CarMode.DRIVE_ECO) driveMode = 0;
                else if (dm == CarMode.DRIVE_COMFORT) driveMode = 1;
                else if (dm == CarMode.DRIVE_SPORT) driveMode = 2;
            }
            Integer rm = readIntFirst(PROP_REGEN, CarMode.REGEN_AREAS);
            if (rm != null) {
                if (rm == CarMode.REGEN_LOW) regenMode = 0;
                else if (rm == CarMode.REGEN_MID) regenMode = 1;
                else if (rm == CarMode.REGEN_HIGH) regenMode = 2;
            }
            boolean inPark = (gear == CarMode.GEAR_PARK) && (speed == null || Float.isNaN(speed) || speed < 1.0f);
            if (!inPark && lastWiperServiceSet == 1) {
                lastWiperServiceSet = 0;
            }
            Integer ws = link.readInt(PROP_WIPER_SERVICE, 0);
            if (ws != null) {
                if (ws == 1) {
                    wiperService = 1;
                    lastWiperServiceSet = 1;
                } else if (ws == 2) {
                    wiperService = 0;
                    lastWiperServiceSet = 0;
                } else {
                    wiperService = (lastWiperServiceSet == 1 && inPark) ? 1 : 0;
                }
            } else {
                wiperService = (lastWiperServiceSet == 1 && inPark) ? 1 : 0;
            }
            Integer hs = link.readInt(PROP_HOOD_STATUS, 0);
            if (hs != null) {
                hoodOpen = (hs == 1) ? 1 : 0;
            } else {
                Integer hp = link.readInt(PROP_DOOR_POS, AREA_HOOD);
                if (hp != null) hoodOpen = (hp == 1) ? 1 : 0;
            }
            Integer ts = link.readInt(PROP_DOOR_POS, AREA_REAR_TRUNK);
            if (ts != null) trunkOpen = (ts == 1) ? 1 : 0;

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
        b.putFloat("odo_km", odo == null ? Float.NaN : odo);
        b.putBoolean("charging", charging);
        b.putFloat("charge_kw", chargeKw);
        b.putBoolean("drv_door_open", drvDoorOpen);
        b.putFloat("speed", speed == null ? Float.NaN : speed);

        // Real-world range estimation with weather + climate/heater prior and rolling trip learning
        double prior = 14.0;
        if (outside != null && outside < 15f) {
            prior += Math.min(8.0, (15.0 - outside) * 0.22);
        }
        if (hvacPower == 1 && (outside == null || outside < 12f)) {
            prior += 2.2;
        }
        if (wheelHeat > 0) prior += 0.6;
        if (hvacFrontHeat == 1) prior += 0.7;
        if (hvacRearDefrost == 1) prior += 0.6;
        rangeEst.setPriorKwh100(prior);

        if (ok && odo != null && soc != null && !charging) {
            double spdVal = (speed != null && !Float.isNaN(speed)) ? speed : 0.0;
            rangeEst.accept(now, odo, soc, gear >= 0 ? gear : null, spdVal);
            if (now - lastRangeSaveMs >= 30_000L) {
                lastRangeSaveMs = now;
                rangePrefs.edit().putString("win_v2", rangeEst.save()).apply();
            }
        }
        RangeEstimator.Estimate est = (soc != null) ? rangeEst.estimate(soc) : null;
        b.putDouble("odometer", odo == null ? Double.NaN : odo);
        updateDailyTrip(b, odo, soc, charging);
        b.putFloat("range_km", est == null ? Float.NaN : (float) est.rangeKm);
        b.putFloat("range_cons", est == null ? Float.NaN : (float) est.consumptionKwh100);
        b.putFloat("range_win_km", est == null ? 0f : (float) est.windowKm);
        b.putFloat("range_weight", est == null ? 0f : (float) est.recentWeight);
        b.putInt("gear", gear);
        b.putInt("ignition", ignition);
        b.putInt("fan", fan);
        b.putInt("fan_dir", fanDir);
        b.putFloat("sp_l", left == null ? Float.NaN : left);
        b.putFloat("sp_r", right == null ? Float.NaN : right);
        b.putInt("hvac_power", hvacPower);
        b.putInt("hvac_ac", hvacAc);
        b.putInt("hvac_defrost", hvacDefrost);
        b.putInt("hvac_rear_defrost", hvacRearDefrost);
        b.putInt("hvac_front_heat", hvacFrontHeat);
        b.putInt("wheel_heat", wheelHeat);
        b.putInt("ac_swheat", acSwHeat);
        b.putInt("drive_mode", driveMode);
        b.putInt("regen_mode", regenMode);
        b.putInt("wiper_service", wiperService);
        b.putInt("hood_open", hoodOpen);
        b.putInt("trunk_open", trunkOpen);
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
        MediaBridge.putStatus(app, b);

        cache = b;
        cachedAt = now;
        return new Bundle(b);
    }

    private double lastKnownOdo = Double.NaN;
    private float lastKnownSoc = Float.NaN;

    private void updateDailyTrip(Bundle b, Float odo, Float soc, boolean charging) {
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(new java.util.Date());
        String savedDate = rangePrefs.getString("daily_date", "");
        double startOdo = Double.longBitsToDouble(rangePrefs.getLong("daily_start_odo",
                Double.doubleToRawLongBits(Double.NaN)));
        float usedKwh = rangePrefs.getFloat("daily_used_kwh", 0f);

        if (odo != null && !Float.isNaN(odo) && odo > 0f) {
            double odoVal = odo.doubleValue();
            if (!today.equals(savedDate) || Double.isNaN(startOdo) || odoVal < startOdo) {
                startOdo = odoVal;
                usedKwh = 0f;
                rangePrefs.edit()
                        .putString("daily_date", today)
                        .putLong("daily_start_odo", Double.doubleToRawLongBits(startOdo))
                        .putFloat("daily_used_kwh", 0f)
                        .apply();
            } else if (soc != null && !Float.isNaN(lastKnownSoc) && !charging) {
                float dSoc = lastKnownSoc - soc;
                if (dSoc > 0.01f && dSoc < 5f) {
                    usedKwh += (dSoc / 100f) * 39.4f;
                    rangePrefs.edit().putFloat("daily_used_kwh", usedKwh).apply();
                }
            }
            lastKnownOdo = odoVal;
            if (soc != null) lastKnownSoc = soc;
            b.putFloat("daily_km", (float) Math.max(0.0, odoVal - startOdo));
            b.putFloat("daily_kwh", usedKwh);
        } else {
            b.putFloat("daily_km", Float.NaN);
            b.putFloat("daily_kwh", Float.NaN);
        }
    }

    synchronized void resetDailyTrip() {
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(new java.util.Date());
        double odo = lastKnownOdo;
        if (Double.isNaN(odo)) {
            Float cur = link.readNumber(PROP_ODOMETER, 0);
            if (cur == null) cur = link.readNumber(PROP_ODOMETER, 1);
            if (cur != null) odo = cur.doubleValue();
        }
        SharedPreferences.Editor e = rangePrefs.edit()
                .putString("daily_date", today)
                .putFloat("daily_used_kwh", 0f);
        if (!Double.isNaN(odo) && odo > 0.0) {
            e.putLong("daily_start_odo", Double.doubleToRawLongBits(odo));
        }
        e.apply();
        cachedAt = 0;
    }

    /** Reads car VIN, head unit firmware version, trim heuristic, and installed APK versions. */
    synchronized Bundle readDeviceSnapshot(Context ctx) {
        Bundle b = new Bundle();
        boolean ok = link.ensure();
        String vin = ok ? link.readString(PROP_INFO_VIN, 0) : null;
        if (vin == null || vin.length() < 5) vin = getSysProp("persist.sys.vin");
        if (vin == null || vin.length() < 5) vin = getSysProp("ro.vendor.vin");
        if (vin == null || vin.length() < 5) vin = getSysProp("ro.boot.serialno");
        if (vin == null || vin.length() < 5) vin = getSysProp("ro.serialno");
        if (vin == null || vin.length() < 5) {
            String aid = android.provider.Settings.Secure.getString(
                    ctx.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
            vin = (aid != null && !aid.isEmpty()) ? ("ID-" + aid.toUpperCase(java.util.Locale.US)) : "UNKNOWN";
        }
        b.putString("vin", vin.trim().toUpperCase(java.util.Locale.US));

        String disp = android.os.Build.DISPLAY != null ? android.os.Build.DISPLAY : "";
        String inc = android.os.Build.VERSION.INCREMENTAL != null ? android.os.Build.VERSION.INCREMENTAL : "";
        String huVer = !disp.isEmpty() ? (inc.isEmpty() || disp.contains(inc) ? disp : (disp + " / " + inc)) : inc;
        b.putString("hu_version", huVer);
        b.putString("fingerprint", android.os.Build.FINGERPRINT != null ? android.os.Build.FINGERPRINT : "");

        // Trim detection: check electric front windshield heat / wheel heat presence + model prop
        String trim = "PRO";
        if (ok) {
            Boolean fHeat = link.readBool(PROP_FRONT_WIND_HEAT, 0x75);
            Integer wHeat = link.readInt(PROP_WHEEL_HEAT, 0);
            if (fHeat != null || wHeat != null) trim = "MAX";
        }
        String modelProp = getSysProp("ro.product.model");
        if (modelProp != null && !modelProp.isEmpty()) {
            b.putString("model", modelProp);
        }
        b.putString("trim", trim);

        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            android.content.pm.PackageInfo hi = pm.getPackageInfo(ctx.getPackageName(), 0);
            b.putString("helper_version", hi.versionName != null ? hi.versionName : "");
            b.putInt("helper_version_code", hi.versionCode);
            try {
                android.content.pm.PackageInfo ai = pm.getPackageInfo("com.geely.assist.app", 0);
                b.putString("app_version", ai.versionName != null ? ai.versionName : "");
                b.putInt("app_version_code", ai.versionCode);
            } catch (Throwable ignored) { }
        } catch (Throwable ignored) { }
        return b;
    }

    private static String getSysProp(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object val = sp.getMethod("get", String.class, String.class).invoke(null, key, "");
            return val != null ? val.toString().trim() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    synchronized boolean writeHvacFlag(String which, boolean on) {
        if (!link.ensure()) return false;
        if ("front_heat".equals(which)) {
            int val = on ? 1 : 2; // MMI_WASH_HEAT: 1=ON, 2=OFF
            boolean ok = false;
            for (int a : FRONT_HEAT_AREAS) {
                if (link.writeInt(PROP_FRONT_WIND_HEAT, a, val)) { ok = true; break; }
            }
            if (!ok) {
                ok = link.writeInt(PROP_FRONT_WIND_WARM_STS, 0, on ? 1 : 0);
            }
            if (ok) cache = null;
            return ok;
        }
        int prop;
        int[] areas = HVAC_FLAG_AREAS;
        if ("power".equals(which)) prop = PROP_HVAC_POWER;
        else if ("ac".equals(which)) prop = PROP_HVAC_AC;
        else if ("defrost".equals(which)) prop = PROP_HVAC_DEFROST;
        else if ("rear_defrost".equals(which)) { prop = PROP_HVAC_ELECTRIC_DEFROST; areas = REAR_DEFROST_AREAS; }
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

    /** mask: 1=FACE, 2=FLOOR, 3=FACE|FLOOR, 4=DEFROST, 6=DEFROST|FLOOR (5 rejected by ECU). */
    synchronized boolean writeFanDirection(int mask) {
        if (mask != 1 && mask != 2 && mask != 3 && mask != 4 && mask != 6) return false;
        if (!link.ensure()) return false;
        // Avoid redundant damper writes when already in requested position
        Integer cur = readIntFirst(PROP_FAN_DIR, new int[] {FAN_AREA, 0, 1});
        if (cur == null) cur = readIntFirst(PROP_FAN_DIR_GEELY, new int[] {0, FAN_AREA, 1});
        if (cur != null && cur == mask) return true;
        boolean ok = false;
        for (int a : new int[] {FAN_AREA, 0, 1}) {
            if (link.writeInt(PROP_FAN_DIR, a, mask)) { ok = true; break; }
        }
        if (!ok) {
            for (int a : new int[] {0, FAN_AREA, 1}) {
                if (link.writeInt(PROP_FAN_DIR_GEELY, a, mask)) { ok = true; break; }
            }
        }
        if (ok) cache = null;
        return ok;
    }

    /** Moves front wipers to service/maintenance position (only when parked & stationary). */
    synchronized String writeWiperService(boolean on) {
        if (!link.ensure()) return "no_car";
        Integer gear = link.readInt(PROP_GEAR, 0);
        Float spd = link.readFloat(PROP_SPEED, 0);
        if ((gear != null && gear != CarMode.GEAR_PARK) || (spd != null && spd >= 1.0f)) {
            return "not_parked";
        }
        Integer before = link.readInt(PROP_WIPER_SERVICE, 0);
        boolean ok;
        if (on) {
            ok = link.writeInt(PROP_WIPER_SERVICE, 0, 1);
        } else {
            // Geely VHAL switches (like MMI_WASH_HEAT) use 1=ON, 2=OFF (0 is often ignored).
            ok = link.writeInt(PROP_WIPER_SERVICE, 0, 2);
            try { Thread.sleep(80); } catch (InterruptedException ignored) { }
            Integer after2 = link.readInt(PROP_WIPER_SERVICE, 0);
            if (!ok || (after2 != null && after2 == 1)) {
                boolean ok0 = link.writeInt(PROP_WIPER_SERVICE, 0, 0);
                ok = ok || ok0;
            }
        }
        Integer after = link.readInt(PROP_WIPER_SERVICE, 0);
        android.util.Log.i(CarMode.TAG, "wiper_service: write on=" + on
                + " before=" + before + " after=" + after + " -> ok=" + ok);
        if (ok) {
            lastWiperServiceSet = on ? 1 : 0;
            cache = null;
        }
        return ok ? "ok" : "write_failed";
    }

    /** mode: 0=ECO, 1=Comfort, 2=Sport. */
    synchronized boolean writeDriveMode(int mode) {
        if (!link.ensure()) return false;
        int raw;
        if (mode == 0) raw = CarMode.DRIVE_ECO;
        else if (mode == 1) raw = CarMode.DRIVE_COMFORT;
        else if (mode == 2) raw = CarMode.DRIVE_SPORT;
        else return false;
        boolean ok = false;
        for (int a : CarMode.DRIVE_AREAS) {
            if (link.writeInt(PROP_DRIVE, a, raw)) { ok = true; break; }
        }
        if (ok) cache = null;
        return ok;
    }

    /** level: 0=Low, 1=Mid, 2=High. */
    synchronized boolean writeRegenMode(int level) {
        if (!link.ensure()) return false;
        int raw;
        if (level == 0) raw = CarMode.REGEN_LOW;
        else if (level == 1) raw = CarMode.REGEN_MID;
        else if (level == 2) raw = CarMode.REGEN_HIGH;
        else return false;
        boolean ok = false;
        for (int a : CarMode.REGEN_AREAS) {
            if (link.writeInt(PROP_REGEN, a, raw)) { ok = true; break; }
        }
        if (ok) cache = null;
        return ok;
    }

    /** Sets cabin temperature setpoint (16..32 C) on driver/passenger areas. */
    synchronized boolean writeHvacTemp(float celsius) {
        if (!link.ensure()) return false;
        float clamped = Math.max(16f, Math.min(32f, Math.round(celsius)));
        boolean ok = false;
        for (int a : new int[] {1, 4, 31, 44, 0}) {
            if (link.writeFloat(PROP_HVAC_SETPOINT, a, clamped)) ok = true;
        }
        if (ok) cache = null;
        return ok;
    }

    /** Sets blower fan speed (0..8). */
    synchronized boolean writeFanSpeed(int speed) {
        if (!link.ensure()) return false;
        int clamped = Math.max(0, Math.min(8, speed));
        boolean ok = false;
        for (int a : new int[] {FAN_AREA, 0, 1}) {
            if (link.writeInt(PROP_FAN_SPEED, a, clamped)) { ok = true; break; }
        }
        if (ok) cache = null;
        return ok;
    }

    /** Sets window position (0=closed..100=open) for "all", "fl", "fr", "rl", or "rr". */
    synchronized boolean writeWindowPos(String which, int pos) {
        if (!link.ensure()) return false;
        int clamped = Math.max(0, Math.min(100, pos));
        int[] areas;
        if ("fl".equals(which)) areas = new int[] {16};
        else if ("fr".equals(which)) areas = new int[] {64};
        else if ("rl".equals(which)) areas = new int[] {256};
        else if ("rr".equals(which)) areas = new int[] {1024};
        else areas = new int[] {16, 64, 256, 1024};
        boolean ok = false;
        for (int a : areas) {
            boolean w = link.writeInt(PROP_WINDOW_POS, a, clamped);
            if (!w) w = link.writeInt(PROP_WINDOW_POS_GEELY, a, clamped);
            if (w) ok = true;
        }
        if (ok) cache = null;
        return ok;
    }

    /**
     * Opens front trunk ("front") or rear trunk ("rear") via DOOR_MOVE (0x16400b01).
     * Strictly gated to Park + stationary for safety.
     */
    synchronized String openTrunk(String which) {
        if (!link.ensure()) return "no_car";
        Integer gear = null;
        for (int a : new int[] {0, 1, 16777216}) {
            gear = link.readInt(PROP_GEAR, a);
            if (gear != null) break;
        }
        Float spd = link.readFloat(PROP_SPEED, 0);
        if ((gear != null && gear != CarMode.GEAR_PARK) || (spd != null && spd >= 1.0f)) {
            return "not_in_park";
        }
        int area = "front".equals(which) ? AREA_HOOD : AREA_REAR_TRUNK;
        boolean ok = link.writeInt(PROP_DOOR_MOVE, area, 1);
        if (!ok) ok = link.writeBool(PROP_DOOR_MOVE, area, true);
        if (ok) cache = null;
        return ok ? "ok" : "write_failed";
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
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
    /** Cabin temperature setpoint, float degrees C; readable per seat area (1 driver, 4 passenger). */
    static final int PROP_HVAC_SETPOINT = 358614275;
    /** Fan speed; 0 while the climate is off (the stock bar then says OFF). */
    static final int PROP_FAN_SPEED = 356517120;
    static final int FAN_AREA = 117;

    private static CarStatus instance;

    static synchronized CarStatus get(Context ctx) {
        if (instance == null) instance = new CarStatus(ctx.getApplicationContext());
        return instance;
    }

    private final CarLink link;
    private Bundle cache;
    private long cachedAt;

    private CarStatus(Context app) {
        this.link = new CarLink(app);
    }

    /** The readings; floats that cannot be read are NaN, the gear and the fan are -1. */
    synchronized Bundle read(int areaLeft, int areaRight) {
        long now = SystemClock.elapsedRealtime();
        if (cache != null && now - cachedAt < 300) return new Bundle(cache);
        Bundle b = new Bundle();
        boolean ok = link.ensure();
        b.putBoolean("linked", ok);
        Float outside = null, soc = null, left = null, right = null;
        int gear = -1, fan = -1;
        if (ok) {
            outside = StatusFormat.outsideCelsius(link.readInt(PROP_OUTSIDE_TEMP, 0));
            soc = link.readFloat(PROP_SOC, 0);
            if (soc == null) soc = link.readFloat(PROP_SOC, 1);
            for (int a : new int[] {0, 1, 16777216}) {
                Integer g = link.readInt(PROP_GEAR, a);
                if (g != null) { gear = g; break; }
            }
            Integer f = link.readInt(PROP_FAN_SPEED, FAN_AREA);
            if (f != null) fan = f;
            left = link.readNumber(PROP_HVAC_SETPOINT, areaLeft);
            right = link.readNumber(PROP_HVAC_SETPOINT, areaRight);
        }
        b.putFloat("outside", outside == null ? Float.NaN : outside);
        b.putFloat("soc", soc == null ? Float.NaN : soc);
        b.putInt("gear", gear);
        b.putInt("fan", fan);
        b.putFloat("sp_l", left == null ? Float.NaN : left);
        b.putFloat("sp_r", right == null ? Float.NaN : right);
        cache = b;
        cachedAt = now;
        return new Bundle(b);
    }
}
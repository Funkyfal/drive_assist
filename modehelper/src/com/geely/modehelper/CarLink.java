package com.geely.modehelper;

import android.car.Car;
import android.car.hardware.CarPropertyConfig;
import android.car.hardware.property.CarPropertyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;

import java.util.List;

/** A small connection to the car's property service: connect, read a number, write an int. */
final class CarLink {
    static final String TAG = CarMode.TAG;

    private final Context app;
    private Car car;
    private volatile CarPropertyManager cpm;

    CarLink(Context app) { this.app = app; }

    /** True when connected (connects first if needed; may take up to 6 s). */
    synchronized boolean ensure() {
        if (cpm != null) return true;
        close();
        try {
            car = Car.createCar(app, new ServiceConnection() {
                public void onServiceConnected(ComponentName n, IBinder b) { }
                public void onServiceDisconnected(ComponentName n) { cpm = null; }
            });
            car.connect();
            for (int i = 0; i < 60 && !car.isConnected(); i++) Thread.sleep(100);
            if (!car.isConnected()) return false;
            cpm = (CarPropertyManager) car.getCarManager(Car.PROPERTY_SERVICE);
            return cpm != null;
        } catch (Throwable t) {
            Log.w(TAG, "carlink: " + t);
            return false;
        }
    }

    /** The value, or null when it cannot be read as an int. */
    Integer readInt(int prop, int area) {
        CarPropertyManager m = cpm;
        if (m == null) return null;
        try {
            return m.getIntProperty(prop, area);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The value, or null when it cannot be read as a float. */
    Float readFloat(int prop, int area) {
        CarPropertyManager m = cpm;
        if (m == null) return null;
        try {
            return m.getFloatProperty(prop, area);
        } catch (Throwable t) {
            return null;
        }
    }

    /** A number stored as a float or as an int, whichever answers. */
    Float readNumber(int prop, int area) {
        Float f = readFloat(prop, area);
        if (f != null) return f;
        Integer i = readInt(prop, area);
        return i == null ? null : Float.valueOf(i);
    }

    boolean writeInt(int prop, int area, int value) {
        CarPropertyManager m = cpm;
        if (m == null) return false;
        try {
            m.setIntProperty(prop, area, value);
            Log.i(TAG, "carlink: writeInt " + prop + "@" + area + " = " + value);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "carlink: write " + prop + "@" + area + ": " + t);
            return false;
        }
    }

    boolean writeFloat(int prop, int area, float value) {
        CarPropertyManager m = cpm;
        if (m == null) return false;
        try {
            m.setFloatProperty(prop, area, value);
            Log.i(TAG, "carlink: writeFloat " + prop + "@" + area + " = " + value);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "carlink: writeFloat " + prop + "@" + area + ": " + t);
            return false;
        }
    }

    Boolean readBool(int prop, int area) {
        CarPropertyManager m = cpm;
        if (m == null) return null;
        try {
            return m.getBooleanProperty(prop, area);
        } catch (Throwable t) {
            return null;
        }
    }

    String readString(int prop, int area) {
        CarPropertyManager m = cpm;
        if (m == null) return null;
        try {
            android.car.hardware.CarPropertyValue<String> v = m.getProperty(String.class, prop, area);
            if (v != null && v.getValue() != null) return v.getValue().trim();
        } catch (Throwable ignored) { }
        return null;
    }

    boolean writeBool(int prop, int area, boolean value) {
        CarPropertyManager m = cpm;
        if (m == null) return false;
        try {
            m.setBooleanProperty(prop, area, value);
            Log.i(TAG, "carlink: writeBool " + prop + "@" + area + " = " + value);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "carlink: writeBool " + prop + "@" + area + ": " + t);
            return false;
        }
    }

    @SuppressWarnings("rawtypes")
    int[] areasFor(int prop) {
        CarPropertyManager m = cpm;
        if (m == null) return null;
        try {
            List<CarPropertyConfig> all = m.getPropertyList();
            if (all == null) return null;
            for (CarPropertyConfig cfg : all) {
                if (cfg != null && cfg.getPropertyId() == prop) return cfg.getAreaIds();
            }
        } catch (Throwable t) {
            Log.w(TAG, "carlink: areasFor " + prop + ": " + t);
        }
        return null;
    }

    synchronized void close() {
        try { if (car != null) car.disconnect(); } catch (Throwable ignored) { }
        car = null;
        cpm = null;
    }
}
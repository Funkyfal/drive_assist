package com.geely.modehelper;

import android.app.Application;
import android.content.Intent;
import android.util.Log;

/**
 * Starts the background workers whenever the MAIN process starts (boot, restart,
 * any receiver). Other processes of this app (the overlay) start nothing here.
 */
public class HelperApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        String proc = Application.getProcessName();
        if (proc != null && !proc.equals(getPackageName())) return;

        try {
            EventLog.start(this);
        } catch (Throwable t) {
            Log.w(CarMode.TAG, "event log did not start: " + t);
        }
        try {
            RangeTracker.start(this);
        } catch (Throwable t) {
            Log.w(CarMode.TAG, "range tracker did not start: " + t);
        }
        try {
            BluetoothKeeper.start(this);
        } catch (Throwable t) {
            Log.w(CarMode.TAG, "bluetooth keeper did not start: " + t);
        }
        try {
            ModeMemory.start(this);
        } catch (Throwable t) {
            Log.w(CarMode.TAG, "mode memory did not start: " + t);
        }
        try {
            SeatHeatAutomation.start(this);
        } catch (Throwable t) {
            Log.w(CarMode.TAG, "seat heat did not start: " + t);
        }
        try {
            startForegroundService(new Intent(this, OverlayService.class));
        } catch (Throwable t) {
            Log.w(CarMode.TAG, "overlay did not start: " + t);
        }
    }
}
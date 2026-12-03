package com.geely.modehelper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.geely.assist.core.StatusFormat;

/**
 * Draws small, untouchable windows on top of the stock interface: the outside
 * temperature (top left), the battery with its percentage (top right, left of
 * the stock icons) and the cabin temperature numbers (bottom). It runs in its
 * own process (":overlay"), so a failure here cannot take down the helper, and
 * gets its data from the helper's SettingsProvider ("status"). Everything is
 * hidden in reverse, so the camera picture stays clean.
 */
public class OverlayService extends Service {
    private static final String TAG = CarMode.TAG;
    private static final Uri HELPER = Uri.parse("content://com.geely.modehelper.settings");
    private static final long POLL_MS = 2_000L;
    private static final int GEAR_REVERSE = 2;
    /** Window types tried in turn until the system accepts one. */
    @SuppressWarnings("deprecation")
    private static final int[] TYPES = {
            WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT};

    private WindowManager wm;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private HandlerThread worker;
    private Handler bg;
    private volatile boolean running;

    private Piece outside, battery, left, right;
    private TextView outsideText, percentText, leftText, rightText;
    private BatteryIconView batteryIcon;

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (!running) {
            running = true;
            startAsForeground();
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            buildViews();
            worker = new HandlerThread("overlay-poll");
            worker.start();
            bg = new Handler(worker.getLooper());
            bg.post(this::poll);
            Log.i(TAG, "overlay: started");
        }
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onDestroy() {
        running = false;
        if (worker != null) worker.quit();
        ui.post(() -> {
            if (outside != null) outside.remove();
            if (battery != null) battery.remove();
            if (left != null) left.remove();
            if (right != null) right.remove();
        });
        super.onDestroy();
    }

    private void startAsForeground() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel(
                    "overlay", "Оверлей", NotificationManager.IMPORTANCE_MIN));
            Notification n = new Notification.Builder(this, "overlay")
                    .setContentTitle("Оверлей")
                    .setContentText("Температура, заряд батареи")
                    .setSmallIcon(android.R.drawable.ic_menu_info_details)
                    .build();
            startForeground(52, n);
        } catch (Throwable t) { Log.w(TAG, "overlay: foreground: " + t); }
    }

    // ---------------------------------------------------------------- views

    private TextView label() {
        TextView t = new TextView(this);
        t.setTextColor(0xFFFFFFFF);
        t.setShadowLayer(4f, 0f, 0f, 0xCC000000);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        return t;
    }

    private void buildViews() {
        outsideText = label();
        outside = new Piece("outside", outsideText);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        percentText = label();
        batteryIcon = new BatteryIconView(this);
        box.addView(percentText);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ip.leftMargin = 8;
        box.addView(batteryIcon, ip);
        battery = new Piece("battery", box);

        leftText = label();
        leftText.setGravity(Gravity.CENTER);
        left = new Piece("hvac-left", leftText);
        rightText = label();
        rightText.setGravity(Gravity.CENTER);
        right = new Piece("hvac-right", rightText);
    }

    // ---------------------------------------------------------------- polling

    private void poll() {
        if (!running) return;
        Bundle b = null;
        try {
            b = getContentResolver().call(HELPER, "status", null, null);
        } catch (RuntimeException e) {
            Log.w(TAG, "overlay: status: " + e);
        }
        final Bundle result = b;
        ui.post(() -> apply(result));
        if (running) bg.postDelayed(this::poll, POLL_MS);
    }

    private static int cfg(Bundle b, String key) { return b.getInt("cfg_" + key, 0); }

    private static Float boxed(Bundle b, String key) {
        float v = b.getFloat(key, Float.NaN);
        return Float.isNaN(v) ? null : v;
    }

    private void apply(Bundle b) {
        if (!running) return;
        boolean reverse = b != null && b.getInt("gear", -1) == GEAR_REVERSE;
        if (b == null || reverse) {
            outside.apply(false, 0, 0, 0, 0, 0);
            battery.apply(false, 0, 0, 0, 0, 0);
            left.apply(false, 0, 0, 0, 0, 0);
            right.apply(false, 0, 0, 0, 0, 0);
            return;
        }
        boolean top = cfg(b, "top_on") == 1;
        boolean hvac = cfg(b, "hvac_on") == 1;
        final int wrap = ViewGroup.LayoutParams.WRAP_CONTENT;

        // outside temperature, top left
        outsideText.setTextSize(TypedValue.COMPLEX_UNIT_PX, cfg(b, "t_sp"));
        outsideText.setText(StatusFormat.temperatureText(boxed(b, "outside"), true));
        outside.apply(top, Gravity.TOP | Gravity.LEFT, cfg(b, "t_x"), cfg(b, "t_y"), wrap, wrap);

        // battery, top right, to the left of the stock icons
        Float soc = boxed(b, "soc");
        percentText.setTextSize(TypedValue.COMPLEX_UNIT_PX, cfg(b, "b_sp"));
        percentText.setText(StatusFormat.percentText(soc));
        batteryIcon.setIconHeight(cfg(b, "b_sp"));
        batteryIcon.setCharge(StatusFormat.fill(soc), StatusFormat.isLow(soc));
        battery.apply(top, Gravity.TOP | Gravity.RIGHT, cfg(b, "b_r"), cfg(b, "b_y"), wrap, wrap);

        // cabin temperature numbers, bottom
        int boxW = cfg(b, "h_w") > 0 && cfg(b, "h_h") > 0 ? cfg(b, "h_w") : wrap;
        int boxH = boxW == wrap ? wrap : cfg(b, "h_h");
        for (TextView t : new TextView[] {leftText, rightText}) {
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, cfg(b, "h_sp"));
            t.setBackgroundColor(cfg(b, "h_bg"));
        }
        Float l = boxed(b, "sp_l"), r = boxed(b, "sp_r");
        leftText.setText(StatusFormat.temperatureText(l, false));
        rightText.setText(StatusFormat.temperatureText(r, false));
        left.apply(hvac && l != null, Gravity.TOP | Gravity.LEFT, cfg(b, "hl_x"), cfg(b, "hl_y"), boxW, boxH);
        right.apply(hvac && r != null, Gravity.TOP | Gravity.LEFT, cfg(b, "hr_x"), cfg(b, "hr_y"), boxW, boxH);
    }

    // ---------------------------------------------------------------- one window

    private final class Piece {
        final String name;
        final View view;
        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        boolean added;
        boolean failedLogged;
        String applied = "";

        Piece(String name, View view) {
            this.name = name;
            this.view = view;
            lp.setTitle("assist-" + name);
        }

        void apply(boolean show, int gravity, int x, int y, int w, int h) {
            if (!show) {
                if (added) remove();
                return;
            }
            lp.gravity = gravity;
            lp.x = x;
            lp.y = y;
            lp.width = w;
            lp.height = h;
            String key = gravity + "," + x + "," + y + "," + w + "," + h;
            if (!added) {
                add();
                applied = key;
            } else if (!key.equals(applied)) {
                try {
                    wm.updateViewLayout(view, lp);
                    applied = key;
                } catch (RuntimeException e) {
                    Log.w(TAG, "overlay: update " + name + ": " + e);
                }
            }
        }

        private void add() {
            for (int type : TYPES) {
                lp.type = type;
                try {
                    wm.addView(view, lp);
                    added = true;
                    Log.i(TAG, "overlay: " + name + " added, window type " + type);
                    return;
                } catch (RuntimeException e) {
                    if (!failedLogged) Log.w(TAG, "overlay: " + name + " type " + type + " refused: " + e);
                }
            }
            failedLogged = true;
        }

        void remove() {
            try { wm.removeView(view); } catch (RuntimeException ignored) { }
            added = false;
        }
    }
}
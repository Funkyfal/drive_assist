package com.geely.modehelper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.geely.assist.core.StatusFormat;

/**
 * Draws small, untouchable windows on top of the stock interface: the outside
 * temperature (top left), the battery with its percentage (top right, left of
 * the stock icons) and the cabin temperature number that replaces the stock
 * coloured sticks (bottom). It runs in its own process (":overlay"), so a
 * failure here cannot take down the helper, and gets its data from the
 * helper's SettingsProvider ("status"). Everything is hidden in reverse, so the
 * camera picture stays clean. Touches pass through every window.
 */
public class OverlayService extends Service {
    private static final String TAG = CarMode.TAG;
    private static final Uri HELPER = Uri.parse("content://com.geely.modehelper.settings");
    private static final long POLL_MS = 1_000L;
    /** Window types tried in turn until the system accepts one. */
    @SuppressWarnings("deprecation")
    private static final int[] TYPES = {
            WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT};
    /** Touchable windows try TYPE_SYSTEM_ERROR first so StatusBar never steals clicks. */
    @SuppressWarnings("deprecation")
    private static final int[] TOUCHABLE_TYPES = {
            WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT};

    private WindowManager wm;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private HandlerThread worker;
    private Handler bg;
    private volatile boolean running;

    private static final int WIFI_PAD_H = 14;
    private static final int WIFI_PAD_V = 10;

    private Piece outside, battery, wifi, cabin;
    private TextView outsideText, percentText, cabinText;
    private LinearLayout batteryBox;
    private BatteryIconView batteryIcon;
    private WifiIconView wifiIcon;
    private Boolean batteryVertical;
    private int batteryChildGap = -1;
    private String lastLayoutSig = "";
    private volatile boolean useNativeWifi = true;
    private Bundle lastBundle;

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

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (running && bg != null) bg.post(this::pollOnce);
    }

    @Override public void onDestroy() {
        running = false;
        if (worker != null) worker.quit();
        ui.post(() -> {
            if (outside != null) outside.remove();
            if (battery != null) battery.remove();
            if (wifi != null) wifi.remove();
            if (cabin != null) cabin.remove();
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

    /** White text with a soft shadow, for the top elements that sit on the wallpaper. */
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
        outside = new Piece("outside", outsideText, false);

        batteryBox = new LinearLayout(this);
        batteryBox.setGravity(Gravity.CENTER);
        percentText = label();
        batteryIcon = new BatteryIconView(this);
        setBatteryLayout(false, 8);
        battery = new Piece("battery", batteryBox, false);

        FrameLayout wifiBox = new FrameLayout(this);
        wifiBox.setPadding(WIFI_PAD_H, WIFI_PAD_V, WIFI_PAD_H, WIFI_PAD_V);
        wifiIcon = new WifiIconView(this);
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        wifiBox.addView(wifiIcon, wlp);
        wifiBox.setOnClickListener(v -> openWifiPanel());
        wifi = new Piece("wifi", wifiBox, true);

        // plain text on the bar's own colour, no shadow: it replaces the sticks
        cabinText = new TextView(this);
        cabinText.setSingleLine(true);
        cabinText.setIncludeFontPadding(false);
        cabinText.setGravity(Gravity.CENTER);
        cabin = new Piece("cabin", cabinText, false);
    }

    private void openWifiPanel() {
        if (useNativeWifi) {
            Intent sys = new Intent(Settings.ACTION_WIFI_SETTINGS);
            sys.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            try {
                startActivity(sys);
                return;
            } catch (RuntimeException e) {
                Log.w(TAG, "overlay: native wifi settings failed, falling back: " + e);
            }
        }
        Intent i = new Intent();
        i.setClassName("com.geely.assist.app", "com.geely.assist.app.WifiActivity");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            Log.w(TAG, "overlay: openWifiPanel: " + e);
        }
    }

    // ---------------------------------------------------------------- polling

    private void poll() {
        if (!running) return;
        pollOnce();
        if (running) bg.postDelayed(this::poll, POLL_MS);
    }

    private void pollOnce() {
        if (!running) return;
        Bundle b = null;
        try {
            b = getContentResolver().call(HELPER, "status", null, null);
        } catch (RuntimeException e) {
            Log.w(TAG, "overlay: status: " + e);
        }
        final Bundle result = b;
        ui.post(() -> apply(result));
    }

    private static int cfg(Bundle b, String key) { return b.getInt("cfg_" + key, 0); }

    private static Float boxed(Bundle b, String key) {
        float v = b.getFloat(key, Float.NaN);
        return Float.isNaN(v) ? null : v;
    }

    private void setBatteryLayout(boolean vertical, int gapPx) {
        if (batteryVertical != null && batteryVertical == vertical && batteryChildGap == gapPx) return;
        batteryVertical = vertical;
        batteryChildGap = gapPx;
        batteryBox.removeAllViews();
        batteryBox.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        batteryBox.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams firstLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        LinearLayout.LayoutParams secondLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (vertical) {
            secondLp.topMargin = gapPx;
            batteryBox.addView(batteryIcon, firstLp);
            batteryBox.addView(percentText, secondLp);
        } else {
            secondLp.leftMargin = gapPx;
            batteryBox.addView(percentText, firstLp);
            batteryBox.addView(batteryIcon, secondLp);
        }
    }

    private void apply(Bundle b) {
        if (!running) return;
        lastBundle = b;
        int gear = b == null ? -1 : b.getInt("gear", -1);
        if (b == null || gear == StatusFormat.GEAR_REVERSE) {
            outside.apply(false, 0, 0, 0, 0, 0);
            battery.apply(false, 0, 0, 0, 0, 0);
            wifi.apply(false, 0, 0, 0, 0, 0);
            cabin.apply(false, 0, 0, 0, 0, 0);
            return;
        }
        useNativeWifi = cfg(b, "w_native") != 0;
        final int wrap = ViewGroup.LayoutParams.WRAP_CONTENT;
        boolean top = cfg(b, "top_on") == 1;
        int cpMode = cfg(b, "cp_mode");
        boolean carPlay = cpMode == 2 || (cpMode == 0 && b.getBoolean("carplay"));
        int darkMode = cfg(b, "dark_mode");
        boolean serviceDark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        boolean dark = darkMode == 2 || (darkMode == 0 && (b.getBoolean("dark") || serviceDark));

        int tSp = cfg(b, carPlay ? "cp_t_sp" : "t_sp");
        int bSp = cfg(b, carPlay ? "cp_b_sp" : "b_sp");
        int bIconH = carPlay
                ? cfg(b, "cp_b_icon")
                : (cfg(b, "b_icon") > 0 ? cfg(b, "b_icon") : bSp);
        int wSp = cfg(b, carPlay ? "cp_w_sp" : "w_sp");
        int dockW = cfg(b, "cp_dock_w");
        int cpX = cfg(b, "cp_x");
        int cpTopY = cfg(b, "cp_top_y");
        int cpGap = cfg(b, "cp_gap");
        int cpBGap = cfg(b, "cp_b_gap");

        Float soc = boxed(b, "soc");
        String outStr = StatusFormat.temperatureText(boxed(b, "outside"), true);
        String pctStr = StatusFormat.percentText(soc);

        outsideText.setTextSize(TypedValue.COMPLEX_UNIT_PX, tSp);
        outsideText.setGravity(carPlay ? Gravity.CENTER : Gravity.LEFT);
        outsideText.setText(outStr);

        setBatteryLayout(carPlay, carPlay ? cpBGap : 8);
        percentText.setTextSize(TypedValue.COMPLEX_UNIT_PX, bSp);
        percentText.setText(pctStr);
        batteryIcon.setIconHeight(bIconH);
        batteryIcon.setCharge(StatusFormat.fill(soc), StatusFormat.isLow(soc));

        wifiIcon.setIconHeight(wSp);
        wifiIcon.setState(b.getBoolean("wifi_enabled"),
                b.getBoolean("wifi_connected"), b.getInt("wifi_level", 0));

        if (carPlay) {
            outside.apply(top, Gravity.TOP | Gravity.LEFT, cpX, cpTopY, dockW, wrap);
            int outH = outsideText.getHeight() > 0 ? outsideText.getHeight() : Math.round(tSp * 1.25f);
            int battY = cpTopY + outH + cpGap;
            battery.apply(top, Gravity.TOP | Gravity.LEFT, cpX, battY, dockW, wrap);
            int battH = batteryBox.getHeight() > 0
                    ? batteryBox.getHeight()
                    : bIconH + cpBGap + Math.round(bSp * 1.25f);
            int wifiY = battY + battH + cpGap - WIFI_PAD_V;
            boolean showWifi = top && cfg(b, "w_on") == 1;
            wifi.apply(showWifi, Gravity.TOP | Gravity.LEFT, cpX, wifiY, dockW, wrap);
        } else {
            outside.apply(top, Gravity.TOP | Gravity.LEFT,
                    cfg(b, "t_x"), cfg(b, "t_y"), wrap, wrap);

            int bRight = b.getBoolean("media_pill") && cfg(b, "b_r_media") > 0
                    ? cfg(b, "b_r_media")
                    : cfg(b, "b_r");
            battery.apply(top, Gravity.TOP | Gravity.RIGHT,
                    bRight, cfg(b, "b_y"), wrap, wrap);

            int wrManual = cfg(b, "w_r");
            int battW = batteryBox.getWidth();
            int normalWr = wrManual > 0
                    ? wrManual
                    : bRight + (battW > 0 ? battW : 115) + cfg(b, "w_gap");
            boolean showWifi = top && cfg(b, "w_on") == 1;
            wifi.apply(showWifi, Gravity.TOP | Gravity.RIGHT,
                    normalWr, cfg(b, "w_y"), wrap, wrap);
        }

        // Re-apply once after size/text changes so measured heights/widths settle without overlap.
        String layoutSig = carPlay + "|" + tSp + "|" + bSp + "|" + bIconH + "|" + wSp
                + "|" + cpBGap + "|" + cpGap + "|" + outStr + "|" + pctStr;
        if (top && (!layoutSig.equals(lastLayoutSig)
                || outsideText.getHeight() <= 0 || batteryBox.getWidth() <= 0)) {
            lastLayoutSig = layoutSig;
            ui.postDelayed(() -> { if (running && lastBundle != null) apply(lastBundle); }, 80);
        }

        // cabin temperature number, bottom, over the stock sticks (light or dark bar colour)
        Float setpoint = boxed(b, "sp_l");
        boolean showCabin = cfg(b, "hvac_on") == 1 && StatusFormat.cabinNumberVisible(
                cfg(b, "gate_fan") == 1, b.getInt("fan", -1), setpoint, gear);
        cabinText.setTextSize(TypedValue.COMPLEX_UNIT_PX, cfg(b, "h_sp"));
        cabinText.setTextColor(StatusFormat.themeColor(dark, cfg(b, "h_fg"), cfg(b, "h_fg_dark")));
        cabinText.setBackgroundColor(StatusFormat.themeColor(dark, cfg(b, "h_bg"), cfg(b, "h_bg_dark")));
        cabinText.setText(StatusFormat.temperatureText(setpoint, true));
        boolean fixed = cfg(b, "h_w") > 0 && cfg(b, "h_h") > 0;
        cabin.apply(showCabin, Gravity.TOP | Gravity.LEFT, cfg(b, "h_x"), cfg(b, "h_y"),
                fixed ? cfg(b, "h_w") : wrap, fixed ? cfg(b, "h_h") : wrap);
    }

    // ---------------------------------------------------------------- one window

    private final class Piece {
        final String name;
        final View view;
        final boolean touchable;
        final WindowManager.LayoutParams lp;
        boolean added;
        boolean failedLogged;
        String applied = "";

        Piece(String name, View view, boolean touchable) {
            this.name = name;
            this.view = view;
            this.touchable = touchable;
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            if (!touchable) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            int initialType = touchable
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY;
            this.lp = new WindowManager.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    initialType, flags, PixelFormat.TRANSLUCENT);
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
            for (int type : (touchable ? TOUCHABLE_TYPES : TYPES)) {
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
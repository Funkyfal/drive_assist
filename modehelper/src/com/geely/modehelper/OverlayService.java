package com.geely.modehelper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.car.Car;
import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.CarPropertyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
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

import com.geely.assist.core.SpeedAlertEngine;
import com.geely.assist.core.StatusFormat;

import java.io.File;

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

    private Piece outside, battery, wifi, cabin, speedBanner;
    private TextView outsideText, percentText, cabinText;
    private TextView speedBadgeText, speedMsgText;
    private final SpeedAlertEngine speedEngine = new SpeedAlertEngine();
    private final Runnable hideSpeedBannerTask = this::hideSpeedBanner;
    private MediaPlayer customPlayer;
    private MediaPlayer avasPlayer;
    private MediaPlayer lockPlayer;
    private boolean avasPlaying;
    private int lastDoorLock = -1;
    private final Runnable stopAvasTestTask = this::stopAvasLoop;
    private boolean avasTestActive;
    private BroadcastReceiver voiceKeyReceiver;
    private Car voiceKeyCar;
    private CarPropertyManager voiceKeyCpm;
    private long lastVoiceTriggerMs;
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
            registerVoiceKeyReceiver();
            Log.i(TAG, "overlay: started");
        }
        if (i != null && i.getBooleanExtra("test_speed_alert", false)) {
            final int lim = i.getIntExtra("test_spd_kmh", 70);
            final int snd = i.getIntExtra("test_spd_snd", 2);
            ui.post(() -> showSpeedBanner(lim, lim + 5, snd));
        }
        if (i != null && i.hasExtra("test_ext_sound")) {
            final String target = i.getStringExtra("test_ext_sound");
            final int volPct = i.getIntExtra("test_ext_vol", 85);
            ui.post(() -> testExternalSound(target, volPct));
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
        unregisterVoiceKeyReceiver();
        if (worker != null) worker.quit();
        ui.post(() -> {
            if (outside != null) outside.remove();
            if (battery != null) battery.remove();
            if (wifi != null) wifi.remove();
            if (cabin != null) cabin.remove();
            if (speedBanner != null) speedBanner.remove();
            releasePlayer();
            stopAvasLoop();
            releaseLockPlayer();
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

        // Speed-limit alert banner (top-center, touchable close button, 2s auto-dismiss)
        LinearLayout sbBox = new LinearLayout(this);
        sbBox.setOrientation(LinearLayout.HORIZONTAL);
        sbBox.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable sbBg = new GradientDrawable();
        sbBg.setColor(0xEE181C24);
        sbBg.setCornerRadius(28f);
        sbBg.setStroke(3, 0xFFFF453A);
        sbBox.setBackground(sbBg);
        sbBox.setPadding(18, 12, 16, 12);

        speedBadgeText = new TextView(this);
        speedBadgeText.setGravity(Gravity.CENTER);
        speedBadgeText.setTextColor(0xFF111111);
        speedBadgeText.setTextSize(TypedValue.COMPLEX_UNIT_PX, 26);
        speedBadgeText.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable signBg = new GradientDrawable();
        signBg.setShape(GradientDrawable.OVAL);
        signBg.setColor(0xFFFFFFFF);
        signBg.setStroke(6, 0xFFE53935);
        speedBadgeText.setBackground(signBg);
        sbBox.addView(speedBadgeText, new LinearLayout.LayoutParams(58, 58));

        speedMsgText = new TextView(this);
        speedMsgText.setTextColor(0xFFFFFFFF);
        speedMsgText.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24);
        speedMsgText.setTypeface(Typeface.DEFAULT_BOLD);
        speedMsgText.setPadding(16, 0, 18, 0);
        sbBox.addView(speedMsgText);

        TextView closeX = new TextView(this);
        closeX.setText("✕");
        closeX.setTextColor(0xCCFFFFFF);
        closeX.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24);
        closeX.setGravity(Gravity.CENTER);
        GradientDrawable xBg = new GradientDrawable();
        xBg.setShape(GradientDrawable.OVAL);
        xBg.setColor(0x33FFFFFF);
        closeX.setBackground(xBg);
        closeX.setOnClickListener(v -> hideSpeedBanner());
        sbBox.addView(closeX, new LinearLayout.LayoutParams(44, 44));

        speedBanner = new Piece("speed_alert", sbBox, true);
    }

    private void showSpeedBanner(int limitKmh, int currentKmh, int soundMode) {
        if (!running || speedBanner == null) return;
        speedBadgeText.setText(String.valueOf(limitKmh));
        speedMsgText.setText("Превышение  •  " + currentKmh + " км/ч");
        speedBanner.apply(true, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 74,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ui.removeCallbacks(hideSpeedBannerTask);
        ui.postDelayed(hideSpeedBannerTask, 2_000L);
        playSpeedAlertSound(soundMode);
    }

    private void hideSpeedBanner() {
        ui.removeCallbacks(hideSpeedBannerTask);
        if (speedBanner != null) {
            speedBanner.apply(false, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 74,
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private void releasePlayer() {
        if (customPlayer != null) {
            try { customPlayer.stop(); } catch (Throwable ignored) { }
            try { customPlayer.release(); } catch (Throwable ignored) { }
            customPlayer = null;
        }
    }

    private void playSpeedAlertSound(int soundMode) {
        if (soundMode <= 0) return; // 0 = mute
        if (soundMode == 4) {
            File f = new File(getFilesDir(), "speed_alert_custom.audio");
            if (f.isFile() && f.length() > 0) {
                try {
                    releasePlayer();
                    MediaPlayer mp = new MediaPlayer();
                    mp.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build());
                    mp.setDataSource(f.getAbsolutePath());
                    mp.setOnCompletionListener(p -> releasePlayer());
                    mp.setOnErrorListener((p, w, e) -> { releasePlayer(); return true; });
                    mp.prepare();
                    mp.start();
                    customPlayer = mp;
                    return;
                } catch (Throwable t) {
                    Log.w(TAG, "speed_alert: custom sound failed: " + t);
                    releasePlayer();
                }
            }
        }
        // Synthesize 3 clearly distinct chimes via PCM AudioTrack (works reliably on Geely)
        final int mode = soundMode;
        new Thread(() -> playSynthesizedChime(mode), "speed-chime").start();
    }

    private void playSynthesizedChime(int mode) {
        final int sr = 44100;
        short[] pcm;
        if (mode == 1) {
            // "Динь-дон": warm 2-note descending chime (880 Hz -> 659 Hz)
            int n1 = (int) (sr * 0.22);
            int n2 = (int) (sr * 0.34);
            pcm = new short[n1 + n2];
            fillTone(pcm, 0, n1, sr, 880.0, 0.45, 7.0);
            fillTone(pcm, n1, n2, sr, 659.25, 0.45, 5.5);
        } else if (mode == 3) {
            // "Двойной": crisp radar-style double pip (1480 Hz x2)
            int beep = (int) (sr * 0.09);
            int gap = (int) (sr * 0.07);
            pcm = new short[beep * 2 + gap];
            fillTone(pcm, 0, beep, sr, 1480.0, 0.50, 3.0);
            fillTone(pcm, beep + gap, beep, sr, 1480.0, 0.50, 3.0);
        } else {
            // "Мягкий" (mode 2): single soft crystal bell ping (1046.5 Hz C6)
            int n = (int) (sr * 0.32);
            pcm = new short[n];
            fillTone(pcm, 0, n, sr, 1046.5, 0.42, 8.5);
        }
        AudioTrack at = null;
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            AudioFormat fmt = new AudioFormat.Builder()
                    .setSampleRate(sr)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();
            int minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufBytes = Math.max(minBuf, pcm.length * 2);
            at = new AudioTrack(attrs, fmt, bufBytes, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE);
            at.write(pcm, 0, pcm.length);
            at.play();
            Thread.sleep((pcm.length * 1000L) / sr + 120L);
        } catch (Throwable t) {
            Log.w(TAG, "speed_alert: synth chime failed: " + t);
        } finally {
            if (at != null) {
                try { at.stop(); } catch (Throwable ignored) { }
                try { at.release(); } catch (Throwable ignored) { }
            }
        }
    }

    private static void fillTone(short[] dst, int offset, int count, int sr,
                                 double freqHz, double amp, double decayRate) {
        int attack = Math.min(count / 8, sr / 100);
        for (int i = 0; i < count; i++) {
            double t = (double) i / sr;
            double env = Math.exp(-decayRate * t);
            if (i < attack) env *= (double) i / attack;
            // Fundamental + soft 2nd harmonic for pleasant bell timbre
            double wave = Math.sin(2.0 * Math.PI * freqHz * t)
                    + 0.22 * Math.sin(4.0 * Math.PI * freqHz * t);
            double v = wave * env * amp * 32767.0;
            if (v > 32767.0) v = 32767.0;
            if (v < -32767.0) v = -32767.0;
            dst[offset + i] = (short) v;
        }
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
        if (b == null) {
            outside.apply(false, 0, 0, 0, 0, 0);
            battery.apply(false, 0, 0, 0, 0, 0);
            wifi.apply(false, 0, 0, 0, 0, 0);
            cabin.apply(false, 0, 0, 0, 0, 0);
            return;
        }
        if (gear == StatusFormat.GEAR_REVERSE) {
            outside.apply(false, 0, 0, 0, 0, 0);
            battery.apply(false, 0, 0, 0, 0, 0);
            wifi.apply(false, 0, 0, 0, 0, 0);
            cabin.apply(false, 0, 0, 0, 0, 0);
            // Still run AVAS / alerts in Reverse!
            updateAudioAndAlerts(b, gear);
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
        } else if (cfg(b, "top_center") == 1) {
            // Centered cluster in the empty middle of the top status bar (never collides with left/right stock icons)
            int outW = outsideText.getWidth() > 0 ? outsideText.getWidth() : 82;
            int battW = batteryBox.getWidth() > 0 ? batteryBox.getWidth() : 118;
            boolean showWifi = top && cfg(b, "w_on") == 1;
            int wifiW = showWifi ? (wSp + WIFI_PAD_H * 2) : 0;
            int gap = 22;
            int totalW = outW + gap + battW + (showWifi ? (gap + wifiW) : 0);
            int screenW = getResources().getDisplayMetrics().widthPixels;
            if (screenW <= 0) screenW = 1920;
            int startX = (screenW - totalW) / 2;

            outside.apply(top, Gravity.TOP | Gravity.LEFT,
                    startX, cfg(b, "t_y"), wrap, wrap);
            battery.apply(top, Gravity.TOP | Gravity.LEFT,
                    startX + outW + gap, cfg(b, "b_y"), wrap, wrap);
            wifi.apply(showWifi, Gravity.TOP | Gravity.LEFT,
                    startX + outW + gap + battW + gap - WIFI_PAD_H, cfg(b, "w_y"), wrap, wrap);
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

        updateAudioAndAlerts(b, gear);
    }

    private void updateAudioAndAlerts(Bundle b, int gear) {
        // Speed-limit alert check (crossing-triggered + cooldown)
        boolean spdOn = cfg(b, "spd_on") == 1;
        int spdLimit = cfg(b, "spd_kmh");
        long spdCdMs = Math.max(5, cfg(b, "spd_cd")) * 1_000L;
        int spdSound = cfg(b, "spd_snd");
        float curSpd = b.getFloat("speed", Float.NaN);
        if (speedEngine.update(spdOn, curSpd, spdLimit, spdCdMs, SystemClock.elapsedRealtime())) {
            Log.i(TAG, "speed_alert: TRIGGER speed=" + curSpd + " limit=" + spdLimit + " snd=" + spdSound);
            showSpeedBanner(spdLimit, Math.round(curSpd), spdSound);
        }

        // Custom AVAS playback on exterior bus6_avas_out (1..maxKmh in D or R)
        boolean avasOn = cfg(b, "avas_on") == 1 && b.getBoolean("avas_snd_custom", false);
        int avasMax = Math.max(10, cfg(b, "avas_max_kmh"));
        int avasVol = Math.max(10, Math.min(100, cfg(b, "avas_vol")));
        boolean movingGear = (gear == CarMode.GEAR_DRIVE || gear == StatusFormat.GEAR_REVERSE);
        boolean shouldAvas = avasOn && movingGear && !Float.isNaN(curSpd)
                && curSpd >= 1.0f && curSpd <= (float) avasMax;
        if (!avasTestActive) {
            if (shouldAvas) {
                float vol = (avasVol / 100f);
                if (curSpd > avasMax - 5f) {
                    vol *= Math.max(0.2f, (avasMax - curSpd) / 5f);
                }
                startOrUpdateAvasLoop(vol);
            } else if (avasPlaying) {
                stopAvasLoop();
            }
        }

        // Custom Car Lock sound on exterior bus6_avas_out:
        // Only play when locked from OUTSIDE (gear == P, stationary, ignition != 4/ON),
        // skipping cabin button locks and auto-lock while driving.
        int doorLock = b.getInt("door_lock", -1);
        int ignition = b.getInt("ignition", -1);
        boolean lockSndOn = cfg(b, "lock_snd_on") == 1 && b.getBoolean("lock_snd_custom", false);
        if (doorLock >= 0) {
            if (lastDoorLock == 0 && doorLock == 1) {
                boolean parked = (gear == CarMode.GEAR_PARK || gear < 0);
                boolean stopped = Float.isNaN(curSpd) || curSpd < 1.0f;
                boolean outsideLock = parked && stopped && (ignition != 4);
                Log.i(TAG, "ext_audio: door_lock 0->1 gear=" + gear + " spd=" + curSpd
                        + " ign=" + ignition + " outside=" + outsideLock + " enabled=" + lockSndOn);
                if (lockSndOn && outsideLock) {
                    int lockVol = Math.max(10, Math.min(100, cfg(b, "lock_vol")));
                    playExternalOneShot(new File(getFilesDir(), "lock_custom.audio"), lockVol / 100f);
                }
            }
            lastDoorLock = doorLock;
        }
    }

    // ---------------------------------------------------------------- exterior bus6_avas_out audio

    private AudioDeviceInfo findAvasBusDevice() {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return null;
            AudioDeviceInfo[] outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo d : outs) {
                if (d.getType() == AudioDeviceInfo.TYPE_BUS && "bus6_avas_out".equals(d.getAddress())) {
                    return d;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "ext_audio: findAvasBusDevice: " + t);
        }
        return null;
    }

    private static AudioAttributes externalAvasAttrs() {
        // Geely IHU629G routes AudioAttributes.USAGE_AVAS (STREAM_AVAS) to exterior speaker bus6_avas_out!
        try {
            int usageAvas = AudioAttributes.class.getField("USAGE_AVAS").getInt(null);
            AudioAttributes aa = new AudioAttributes.Builder()
                    .setUsage(usageAvas)
                    .setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN)
                    .build();
            Log.i(TAG, "ext_audio: built AudioAttributes with USAGE_AVAS=" + usageAvas);
            return aa;
        } catch (Throwable t) {
            Log.w(TAG, "ext_audio: USAGE_AVAS reflection failed: " + t);
        }
        try {
            int streamAvas = AudioManager.class.getField("STREAM_AVAS").getInt(null);
            AudioAttributes aa = new AudioAttributes.Builder()
                    .setLegacyStreamType(streamAvas)
                    .build();
            Log.i(TAG, "ext_audio: built AudioAttributes with STREAM_AVAS=" + streamAvas);
            return aa;
        } catch (Throwable t) {
            Log.w(TAG, "ext_audio: STREAM_AVAS reflection failed: " + t);
        }
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
    }

    private void testExternalSound(String target, int volPct) {
        float vol = Math.max(0.1f, Math.min(1f, volPct / 100f));
        if ("avas".equals(target)) {
            File f = new File(getFilesDir(), "avas_custom.audio");
            if (!f.isFile() || f.length() == 0) {
                Log.w(TAG, "ext_audio: test avas — no file uploaded");
                return;
            }
            avasTestActive = true;
            ui.removeCallbacks(stopAvasTestTask);
            startOrUpdateAvasLoop(vol);
            ui.postDelayed(() -> {
                avasTestActive = false;
                stopAvasLoop();
            }, 3_500L);
        } else {
            File f = new File(getFilesDir(), "lock_custom.audio");
            if (!f.isFile() || f.length() == 0) {
                Log.w(TAG, "ext_audio: test lock — no file uploaded");
                return;
            }
            playExternalOneShot(f, vol);
        }
    }

    private void startOrUpdateAvasLoop(float vol) {
        if (avasPlaying && avasPlayer != null) {
            try { avasPlayer.setVolume(vol, vol); } catch (Throwable ignored) { }
            return;
        }
        File f = new File(getFilesDir(), "avas_custom.audio");
        if (!f.isFile() || f.length() == 0) return;
        stopAvasLoop();
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(externalAvasAttrs());
            AudioDeviceInfo bus6 = findAvasBusDevice();
            if (bus6 != null) mp.setPreferredDevice(bus6);
            mp.setDataSource(f.getAbsolutePath());
            mp.setLooping(true);
            mp.setVolume(vol, vol);
            mp.setOnErrorListener((p, w, e) -> { stopAvasLoop(); return true; });
            mp.prepare();
            mp.start();
            avasPlayer = mp;
            avasPlaying = true;
            Log.i(TAG, "ext_audio: AVAS loop started on bus6=" + (bus6 != null));
        } catch (Throwable t) {
            Log.w(TAG, "ext_audio: AVAS start failed: " + t);
            stopAvasLoop();
        }
    }

    private void stopAvasLoop() {
        avasPlaying = false;
        if (avasPlayer != null) {
            try { avasPlayer.stop(); } catch (Throwable ignored) { }
            try { avasPlayer.release(); } catch (Throwable ignored) { }
            avasPlayer = null;
        }
    }

    private void playExternalOneShot(File f, float vol) {
        if (f == null || !f.isFile() || f.length() == 0) return;
        releaseLockPlayer();
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(externalAvasAttrs());
            AudioDeviceInfo bus6 = findAvasBusDevice();
            if (bus6 != null) mp.setPreferredDevice(bus6);
            mp.setDataSource(f.getAbsolutePath());
            mp.setVolume(vol, vol);
            mp.setOnCompletionListener(p -> releaseLockPlayer());
            mp.setOnErrorListener((p, w, e) -> { releaseLockPlayer(); return true; });
            mp.prepare();
            mp.start();
            lockPlayer = mp;
            Log.i(TAG, "ext_audio: one-shot started (" + f.getName() + ") bus6=" + (bus6 != null));
        } catch (Throwable t) {
            Log.w(TAG, "ext_audio: one-shot failed: " + t);
            releaseLockPlayer();
        }
    }

    private void releaseLockPlayer() {
        if (lockPlayer != null) {
            try { lockPlayer.stop(); } catch (Throwable ignored) { }
            try { lockPlayer.release(); } catch (Throwable ignored) { }
            lockPlayer = null;
        }
    }

    // ---------------------------------------------------------------- steering-wheel voice button

    private static final int PROP_MCU_VOICE_KEY = 0x2140a635; // MCU_KEY_CODE_VOICE_CTRL (1=press, 3=release)

    private void triggerVoiceAssistant(String source) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastVoiceTriggerMs < 800L) return;
        lastVoiceTriggerMs = now;
        Log.i(TAG, "voice_key(" + source + "): launching VoiceControlService");
        Intent svc = new Intent("com.geely.assist.app.VOICE_LISTEN");
        svc.setComponent(new ComponentName("com.geely.assist.app", "com.geely.assist.app.VoiceControlService"));
        try {
            startForegroundService(svc);
        } catch (Throwable t) {
            try { startService(svc); } catch (Throwable ignored) { }
        }
    }

    private void registerVoiceKeyReceiver() {
        if (voiceKeyReceiver == null) {
            voiceKeyReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent intent) {
                    triggerVoiceAssistant("broadcast");
                }
            };
            try {
                IntentFilter f = new IntentFilter("ecarx.intent.action.ECARX_KEY_RVOICEASSIST_EVENT");
                registerReceiver(voiceKeyReceiver, f);
            } catch (Throwable t) {
                Log.w(TAG, "voice_key: broadcast register failed: " + t);
            }
        }
        // Subscribe directly to VHAL MCU_KEY_CODE_VOICE_CTRL (0x2140a635) on a background thread
        new Thread(() -> {
            try {
                voiceKeyCar = Car.createCar(getApplicationContext(), new ServiceConnection() {
                    public void onServiceConnected(ComponentName n, IBinder b) { }
                    public void onServiceDisconnected(ComponentName n) { voiceKeyCpm = null; }
                });
                voiceKeyCar.connect();
                for (int i = 0; i < 60 && running && !voiceKeyCar.isConnected(); i++) Thread.sleep(100);
                if (!running || !voiceKeyCar.isConnected()) return;
                voiceKeyCpm = (CarPropertyManager) voiceKeyCar.getCarManager(Car.PROPERTY_SERVICE);
                if (voiceKeyCpm == null) return;
                voiceKeyCpm.registerCallback(new CarPropertyManager.CarPropertyEventCallback() {
                    @Override public void onChangeEvent(CarPropertyValue value) {
                        if (value == null || value.getValue() == null) return;
                        Object v = value.getValue();
                        int code = (v instanceof Number) ? ((Number) v).intValue() : -1;
                        Log.i(TAG, "voice_key: VHAL 0x2140a635 value=" + code);
                        if (code == 1) {
                            ui.post(() -> triggerVoiceAssistant("vhal"));
                        }
                    }
                    @Override public void onErrorEvent(int propId, int zone) { }
                }, PROP_MCU_VOICE_KEY, CarPropertyManager.SENSOR_RATE_ONCHANGE);
                Log.i(TAG, "voice_key: VHAL 0x2140a635 callback registered");
            } catch (Throwable t) {
                Log.w(TAG, "voice_key: VHAL register failed: " + t);
            }
        }, "voice-key-vhal").start();
    }

    private void unregisterVoiceKeyReceiver() {
        if (voiceKeyReceiver != null) {
            try { unregisterReceiver(voiceKeyReceiver); } catch (Throwable ignored) { }
            voiceKeyReceiver = null;
        }
        try { if (voiceKeyCar != null) voiceKeyCar.disconnect(); } catch (Throwable ignored) { }
        voiceKeyCar = null;
        voiceKeyCpm = null;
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
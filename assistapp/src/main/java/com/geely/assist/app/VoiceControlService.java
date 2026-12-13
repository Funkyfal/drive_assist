package com.geely.assist.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.geely.assist.core.VoiceCommandParser;
import com.geely.assist.core.VoiceCommandParser.Action;
import com.geely.assist.core.VoiceCommandParser.Command;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Offline Russian voice control service powered by Vosk.
 * Triggered by the steering-wheel Voice button (VoiceKeyReceiver) or the dashboard "Голос" widget.
 * Displays a sleek floating overlay pill while listening and executes commands via modehelper.
 */
public class VoiceControlService extends Service {
    private static final String TAG = "DriveAssistVoice";
    static final String ACTION_LISTEN = "com.geely.assist.app.VOICE_LISTEN";
    static final String ACTION_STOP = "com.geely.assist.app.VOICE_STOP";
    private static final Uri HELPER = Uri.parse("content://com.geely.modehelper.settings");
    private static final int SAMPLE_RATE = 16000;
    private static final long LISTEN_TIMEOUT_MS = 5_000L;
    private static final long PARTIAL_STABLE_MS = 550L;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean listening;
    private volatile Model voskModel;
    private WindowManager wm;
    private LinearLayout pillView;
    private TextView badgeTv, statusTv;
    private boolean pillAdded;
    private final Runnable hidePillTask = this::hidePill;

    @Override public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        startForegroundSafe();
        buildPillView();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String act = intent != null ? intent.getAction() : ACTION_LISTEN;
        if (ACTION_STOP.equals(act)) {
            listening = false;
            hidePill();
            return START_NOT_STICKY;
        }
        if (listening) {
            // Second press cancels listening cleanly
            listening = false;
            hidePill();
            return START_NOT_STICKY;
        }
        startListeningSession();
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        listening = false;
        hidePill();
        worker.shutdownNow();
        Model m = voskModel;
        voskModel = null;
        if (m != null) {
            try { m.close(); } catch (Throwable ignored) { }
        }
        super.onDestroy();
    }

    private void startForegroundSafe() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel(
                    "voice", "Голосовое управление", NotificationManager.IMPORTANCE_LOW));
            Notification n = new Notification.Builder(this, "voice")
                    .setContentTitle("Голосовое управление")
                    .setContentText("Офлайн Vosk (русский)")
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .build();
            startForeground(61, n);
        } catch (Throwable t) {
            Log.w(TAG, "foreground: " + t);
        }
    }

    private void buildPillView() {
        pillView = new LinearLayout(this);
        pillView.setOrientation(LinearLayout.HORIZONTAL);
        pillView.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xEE141923);
        bg.setCornerRadius(32f);
        bg.setStroke(3, 0xFF1366F5);
        pillView.setBackground(bg);
        pillView.setPadding(20, 14, 18, 14);

        badgeTv = new TextView(this);
        badgeTv.setText("🎤");
        badgeTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 26);
        badgeTv.setGravity(Gravity.CENTER);
        GradientDrawable bBg = new GradientDrawable();
        bBg.setShape(GradientDrawable.OVAL);
        bBg.setColor(0xFF1366F5);
        badgeTv.setBackground(bBg);
        pillView.addView(badgeTv, new LinearLayout.LayoutParams(54, 54));

        statusTv = new TextView(this);
        statusTv.setTextColor(Color.WHITE);
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24);
        statusTv.setTypeface(Typeface.DEFAULT_BOLD);
        statusTv.setPadding(18, 0, 20, 0);
        pillView.addView(statusTv);

        TextView closeX = new TextView(this);
        closeX.setText("✕");
        closeX.setTextColor(0xCCFFFFFF);
        closeX.setTextSize(TypedValue.COMPLEX_UNIT_PX, 22);
        closeX.setGravity(Gravity.CENTER);
        GradientDrawable xBg = new GradientDrawable();
        xBg.setShape(GradientDrawable.OVAL);
        xBg.setColor(0x33FFFFFF);
        closeX.setBackground(xBg);
        closeX.setOnClickListener(v -> {
            listening = false;
            hidePill();
        });
        pillView.addView(closeX, new LinearLayout.LayoutParams(42, 42));
    }

    private void showPill(String badge, int accentColor, String text, long autoHideMs) {
        ui.post(() -> {
            ui.removeCallbacks(hidePillTask);
            badgeTv.setText(badge);
            GradientDrawable bBg = new GradientDrawable();
            bBg.setShape(GradientDrawable.OVAL);
            bBg.setColor(accentColor);
            badgeTv.setBackground(bBg);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xEE141923);
            bg.setCornerRadius(32f);
            bg.setStroke(3, accentColor);
            pillView.setBackground(bg);
            statusTv.setText(text);

            if (!pillAdded && wm != null && Settings.canDrawOverlays(this)) {
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                lp.y = 104;
                try {
                    wm.addView(pillView, lp);
                    pillAdded = true;
                } catch (Throwable t) {
                    Log.w(TAG, "addView overlay failed: " + t);
                }
            }
            if (autoHideMs > 0) {
                ui.postDelayed(hidePillTask, autoHideMs);
            }
        });
    }

    private void hidePill() {
        ui.post(() -> {
            ui.removeCallbacks(hidePillTask);
            if (pillAdded && wm != null) {
                try { wm.removeView(pillView); } catch (Throwable ignored) { }
                pillAdded = false;
            }
        });
    }

    private void startListeningSession() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showPill("!", 0xFFFF453A, "Нет разрешения на микрофон (RECORD_AUDIO)", 3_000L);
            return;
        }
        listening = true;
        showPill("🎤", 0xFF1366F5, voskModel == null ? "Загрузка модели..." : "Слушаю...", 0);

        worker.execute(() -> {
            Model model = ensureModel();
            if (model == null) {
                listening = false;
                showPill("!", 0xFFFF9F0A, "Нет модели в /sdcard/vosk-model-ru", 3_500L);
                return;
            }
            if (!listening) return;

            playChime(true);
            showPill("🎤", 0xFF1366F5, "Говорите команду...", 0);

            AudioRecord rec = null;
            Recognizer recognizer = null;
            try {
                int minBuf = AudioRecord.getMinBufferSize(
                        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                int bufSize = Math.max(minBuf * 2, 8192);
                rec = new AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufSize);
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                    showPill("!", 0xFFFF453A, "Микрофон недоступен", 2_500L);
                    return;
                }
                recognizer = new Recognizer(model, (float) SAMPLE_RATE, VoiceCommandParser.VOSK_GRAMMAR_JSON);
                rec.startRecording();

                short[] pcm = new short[2048];
                long deadline = SystemClock.elapsedRealtime() + LISTEN_TIMEOUT_MS;
                String bestText = "";
                Command pendingCmd = null;
                long pendingSinceMs = 0L;
                Command matched = null;

                while (listening && SystemClock.elapsedRealtime() < deadline) {
                    int n = rec.read(pcm, 0, pcm.length);
                    if (n <= 0) continue;
                    long now = SystemClock.elapsedRealtime();
                    boolean isFinal = recognizer.acceptWaveForm(pcm, n);
                    String text = extractText(isFinal ? recognizer.getResult() : recognizer.getPartialResult(),
                            isFinal ? "text" : "partial");
                    if (!text.isEmpty() && !text.equals(bestText)) {
                        bestText = text;
                        showPill("🎤", 0xFF1366F5, text, 0);
                        Command c = VoiceCommandParser.parse(text);
                        if (c != null) {
                            pendingCmd = c;
                            pendingSinceMs = now;
                            if (isFinal) {
                                matched = c;
                                break;
                            }
                        } else {
                            pendingCmd = null;
                        }
                    } else if (pendingCmd != null && (isFinal || (now - pendingSinceMs >= PARTIAL_STABLE_MS))) {
                        matched = pendingCmd;
                        break;
                    }
                }

                if (matched == null && listening) {
                    String finalTxt = extractText(recognizer.getFinalResult(), "text");
                    if (!finalTxt.isEmpty()) bestText = finalTxt;
                    matched = VoiceCommandParser.parse(bestText);
                }

                if (!listening) return;
                if (matched != null) {
                    Log.i(TAG, "Recognized: '" + bestText + "' -> " + matched.action + " (" + matched.confirmation + ")");
                    executeCommand(matched);
                    playChime(false);
                    showPill("✓", 0xFF16A34A, matched.confirmation, 1_400L);
                } else {
                    String msg = bestText.isEmpty() ? "Команда не услышана" : ("Не понял: " + bestText);
                    showPill("?", 0xFFFF9F0A, msg, 1_800L);
                }
            } catch (Throwable t) {
                Log.w(TAG, "listen error: " + t);
                showPill("!", 0xFFFF453A, "Ошибка микрофона", 2_500L);
            } finally {
                listening = false;
                if (rec != null) {
                    try { rec.stop(); } catch (Throwable ignored) { }
                    try { rec.release(); } catch (Throwable ignored) { }
                }
                if (recognizer != null) {
                    try { recognizer.close(); } catch (Throwable ignored) { }
                }
            }
        });
    }

    private Model ensureModel() {
        if (voskModel != null) return voskModel;
        File[] candidates = {
                new File(Environment.getExternalStorageDirectory(), "vosk-model-ru"),
                new File("/sdcard/vosk-model-ru"),
                new File("/sdcard/Download/vosk-model-ru"),
                new File(getFilesDir(), "vosk-model-ru")
        };
        for (File dir : candidates) {
            if (dir.isDirectory() && new File(dir, "am").isDirectory()) {
                try {
                    Log.i(TAG, "Loading Vosk model from " + dir.getAbsolutePath());
                    voskModel = new Model(dir.getAbsolutePath());
                    Log.i(TAG, "Vosk model loaded OK");
                    return voskModel;
                } catch (Throwable t) {
                    Log.w(TAG, "Failed to load Vosk model from " + dir + ": " + t);
                }
            }
        }
        return null;
    }

    private static String extractText(String json, String key) {
        if (json == null || json.isEmpty()) return "";
        try {
            return new JSONObject(json).optString(key, "").trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private void executeCommand(Command c) {
        try {
            switch (c.action) {
                case HVAC_POWER:
                    callHelper("hvac_toggle", "power:" + c.argInt, null);
                    break;
                case HVAC_AC:
                    callHelper("hvac_toggle", "ac:" + c.argInt, null);
                    break;
                case HVAC_DEFROST:
                    callHelper("hvac_toggle", "defrost:" + c.argInt, null);
                    break;
                case HVAC_REAR_DEFROST:
                    callHelper("hvac_toggle", "rear_defrost:" + c.argInt, null);
                    break;
                case HVAC_FRONT_HEAT:
                    callHelper("hvac_toggle", "front_heat:" + c.argInt, null);
                    break;
                case HVAC_FAN_DIR:
                    callHelper("fan_dir", String.valueOf(c.argInt), null);
                    break;
                case HVAC_TEMP_SET:
                    callHelper("hvac_temp", String.valueOf(c.argInt), null);
                    break;
                case HVAC_TEMP_DELTA: {
                    Bundle st = callHelper("status", null, null);
                    float cur = st != null ? st.getFloat("sp_l", 22f) : 22f;
                    if (Float.isNaN(cur)) cur = 22f;
                    callHelper("hvac_temp", String.valueOf(Math.round(cur) + c.argInt), null);
                    break;
                }
                case HVAC_FAN_SET:
                    callHelper("hvac_fan", String.valueOf(c.argInt), null);
                    break;
                case HVAC_FAN_DELTA: {
                    Bundle st = callHelper("status", null, null);
                    int cur = st != null ? st.getInt("fan", 2) : 2;
                    if (cur < 0) cur = 2;
                    callHelper("hvac_fan", String.valueOf(Math.max(1, Math.min(8, cur + c.argInt))), null);
                    break;
                }
                case WHEEL_HEAT:
                    callHelper("wheel_heat", String.valueOf(c.argInt), null);
                    break;
                case SEAT_HEAT:
                    if ("all".equals(c.argStr)) {
                        callHelper("seat_apply", "drv:" + c.argInt, null);
                        callHelper("seat_apply", "psg:" + c.argInt, null);
                    } else {
                        callHelper("seat_apply", c.argStr + ":" + c.argInt, null);
                    }
                    break;
                case DRIVE_MODE:
                    callHelper("drive_mode", String.valueOf(c.argInt), null);
                    break;
                case REGEN_MODE:
                    callHelper("regen_mode", String.valueOf(c.argInt), null);
                    break;
                case WINDOW_POS:
                    callHelper("window_pos", c.argStr + ":" + c.argInt, null);
                    break;
                case TRUNK_OPEN:
                    callHelper("trunk_open", c.argStr, null);
                    break;
                case OPEN_CARPLAY: {
                    Intent i = new Intent();
                    i.setComponent(new ComponentName("com.njda.adapter", "com.njda.adapter.view.CarplayMainActivity"));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    break;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "executeCommand failed: " + t);
        }
    }

    private Bundle callHelper(String method, String arg, Bundle extras) {
        try {
            return getContentResolver().call(HELPER, method, arg, extras);
        } catch (Throwable t) {
            Log.w(TAG, "callHelper " + method + ": " + t);
            return null;
        }
    }

    /** Subtle cabin chime (start=ascending, ok=warm confirmation). */
    private void playChime(boolean start) {
        new Thread(() -> {
            final int sr = 44100;
            int n = (int) (sr * 0.14);
            short[] pcm = new short[n];
            double f = start ? 784.0 : 1046.5;
            for (int i = 0; i < n; i++) {
                double t = (double) i / sr;
                double env = Math.exp(-14.0 * t);
                pcm[i] = (short) (Math.sin(2.0 * Math.PI * f * t) * env * 0.35 * 32767.0);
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
                at = new AudioTrack(attrs, fmt, Math.max(minBuf, pcm.length * 2),
                        AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE);
                at.write(pcm, 0, pcm.length);
                at.play();
                Thread.sleep(180);
            } catch (Throwable ignored) {
            } finally {
                if (at != null) {
                    try { at.stop(); } catch (Throwable ignored) { }
                    try { at.release(); } catch (Throwable ignored) { }
                }
            }
        }, "voice-chime").start();
    }
}

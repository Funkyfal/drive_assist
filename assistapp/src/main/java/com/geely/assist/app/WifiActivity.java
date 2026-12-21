package com.geely.assist.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Compact Wi-Fi manager opened from the top-bar Wi-Fi button (or MainActivity):
 * toggle Wi-Fi on/off, scan, connect to saved/open networks, or enter a
 * password in a modal dialog for new secured networks.
 */
public class WifiActivity extends Activity {
    private static final Uri HELPER = Uri.parse("content://com.geely.modehelper.settings");
    private static final int BACKDROP = 0x99000000;
    private static final int CARD = 0xFF1C232B, ROW = 0xFF242D38, ROW_ACTIVE = 0xFF23382E;
    private static final int BUTTON = 0xFF2E3A47, ACCENT = 0xFFFF8A3D;
    private static final int TEXT = 0xFFF2F4F6, MUTED = 0xFF9AA5B1;
    private static final int GOOD = 0xFF5CC27A, BAD = 0xFFE5604D;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            callHelper("wifi_list", null, null);
            ui.postDelayed(this, 2_500);
        }
    };
    private final Runnable rescan = new Runnable() {
        @Override public void run() {
            callHelper("wifi_scan", null, null);
            ui.postDelayed(this, 10_000);
        }
    };

    private TextView subtitle, notice;
    private Switch wifiSwitch;
    private Button scanBtn;
    private LinearLayout listContainer;
    private boolean updatingSwitch;
    private boolean scanning;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout backdrop = new FrameLayout(this);
        backdrop.setBackgroundColor(BACKDROP);
        backdrop.setOnClickListener(v -> finish());

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(CARD, 24));
        card.setPadding(dp(28), dp(24), dp(28), dp(24));
        card.setClickable(true);

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(label("Wi-Fi", 34, TEXT, true));
        subtitle = label("Загрузка...", 20, MUTED, false);
        titleCol.addView(subtitle);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        scanBtn = actionButton("Обновить", BUTTON, TEXT, v -> {
            scanning = true;
            setNotice("Сканируем сети...", MUTED);
            callHelper("wifi_scan", null, null);
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(56));
        sp.rightMargin = dp(18);
        header.addView(scanBtn, sp);

        wifiSwitch = AppTheme.createSwitch(this);
        wifiSwitch.setScaleX(1.35f);
        wifiSwitch.setScaleY(1.35f);
        wifiSwitch.setOnCheckedChangeListener((v, checked) -> {
            if (updatingSwitch) return;
            Bundle ex = new Bundle();
            ex.putBoolean("enabled", checked);
            setNotice(checked ? "Включаем Wi-Fi..." : "Выключаем Wi-Fi...", MUTED);
            callHelper("wifi_toggle", checked ? "on" : "off", ex);
        });
        LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swp.leftMargin = dp(8);
        swp.rightMargin = dp(24);
        header.addView(wifiSwitch, swp);

        Button closeBtn = actionButton("Закрыть", BUTTON, TEXT, v -> finish());
        header.addView(closeBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(56)));
        card.addView(header);

        notice = label("", 20, ACCENT, false);
        notice.setPadding(0, dp(10), 0, 0);
        notice.setVisibility(View.GONE);
        card.addView(notice);

        ScrollView scroll = new ScrollView(this);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        listLp.topMargin = dp(16);
        card.addView(scroll, listLp);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(dp(980), dp(760));
        cardLp.gravity = Gravity.CENTER;
        backdrop.addView(card, cardLp);
        setContentView(backdrop);
    }

    @Override protected void onResume() {
        super.onResume();
        callHelper("wifi_scan", null, null);
        ui.postDelayed(poll, 1_500);
        ui.postDelayed(rescan, 10_000);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(poll);
        ui.removeCallbacks(rescan);
        super.onPause();
    }

    @Override protected void onDestroy() {
        io.shutdown();
        super.onDestroy();
    }

    private void callHelper(String method, String arg, Bundle extras) {
        io.execute(() -> {
            Bundle r = null;
            try {
                r = getContentResolver().call(HELPER, method, arg, extras);
            } catch (RuntimeException ignored) { }
            final Bundle result = r;
            ui.post(() -> render(method, result));
        });
    }

    private void setNotice(String text, int color) {
        if (text == null || text.isEmpty()) {
            notice.setVisibility(View.GONE);
            notice.setText("");
        } else {
            notice.setVisibility(View.VISIBLE);
            notice.setText(text);
            notice.setTextColor(color);
        }
    }

    private void render(String method, Bundle b) {
        if (b == null) {
            subtitle.setText(Strings.tr("Нет связи с ModeHelper"));
            subtitle.setTextColor(BAD);
            return;
        }
        String err = b.getString("error");
        if (err != null && !err.isEmpty()) {
            setNotice(err, BAD);
        } else if ("wifi_scan".equals(method) && scanning) {
            scanning = false;
            setNotice("", MUTED);
        } else if ("wifi_connect".equals(method) && b.getBoolean("ok")) {
            setNotice("Подключение запущено...", GOOD);
        }

        boolean enabled = b.getBoolean("enabled");
        boolean connected = b.getBoolean("connected");
        String activeSsid = b.getString("ssid", "");
        String ip = b.getString("ip", "");

        updatingSwitch = true;
        wifiSwitch.setChecked(enabled);
        updatingSwitch = false;
        scanBtn.setEnabled(enabled);
        scanBtn.setAlpha(enabled ? 1f : 0.45f);

        if (!enabled) {
            subtitle.setText(Strings.tr("Wi-Fi выключен"));
            subtitle.setTextColor(MUTED);
        } else if (connected && !activeSsid.isEmpty()) {
            subtitle.setText(Strings.tr("Подключено: " + activeSsid + (ip.isEmpty() ? "" : " · " + ip)));
            subtitle.setTextColor(GOOD);
        } else {
            subtitle.setText(Strings.tr("Включён, сеть не выбрана"));
            subtitle.setTextColor(MUTED);
        }

        listContainer.removeAllViews();
        if (!enabled) {
            TextView empty = label("Включите Wi-Fi тумблером справа вверху, чтобы выбрать сеть.", 22, MUTED, false);
            empty.setPadding(0, dp(36), 0, 0);
            listContainer.addView(empty);
            return;
        }

        String[] ssids = b.getStringArray("ssids");
        int[] levels = b.getIntArray("levels");
        boolean[] secured = b.getBooleanArray("secured");
        boolean[] eap = b.getBooleanArray("eap");
        boolean[] saved = b.getBooleanArray("saved");
        boolean[] connFlags = b.getBooleanArray("connected_flags");
        int[] netIds = b.getIntArray("net_ids");
        String[] caps = b.getStringArray("caps");

        if (ssids == null || ssids.length == 0) {
            TextView empty = label("Сети пока не найдены — нажмите «Обновить».", 22, MUTED, false);
            empty.setPadding(0, dp(36), 0, 0);
            listContainer.addView(empty);
            return;
        }

        for (int i = 0; i < ssids.length; i++) {
            final String ssid = ssids[i];
            final int level = levels != null && i < levels.length ? levels[i] : 0;
            final boolean isSec = secured != null && i < secured.length && secured[i];
            final boolean isEap = eap != null && i < eap.length && eap[i];
            final boolean isSaved = saved != null && i < saved.length && saved[i];
            final boolean isConn = connFlags != null && i < connFlags.length && connFlags[i];
            final int netId = netIds != null && i < netIds.length ? netIds[i] : -1;
            final String cap = caps != null && i < caps.length ? caps[i] : "";

            listContainer.addView(buildRow(ssid, level, isSec, isEap, isSaved, isConn, netId, cap));
        }
    }

    private View buildRow(String ssid, int level, boolean secured, boolean eap,
                          boolean saved, boolean connected, int netId, String caps) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(rounded(connected ? ROW_ACTIVE : ROW, 16));
        row.setPadding(dp(20), dp(14), dp(20), dp(14));

        SignalBarsView bars = new SignalBarsView(this, level, connected);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(34), dp(28));
        bp.rightMargin = dp(18);
        row.addView(bars, bp);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.addView(label(ssid, 25, TEXT, connected || saved));

        String state;
        int stateColor = MUTED;
        if (connected) {
            state = "Подключено";
            stateColor = GOOD;
        } else if (saved) {
            state = secured ? "Сохранена · защищена" : "Сохранена · открытая";
        } else if (eap) {
            state = "Корпоративная (802.1X)";
        } else if (secured) {
            state = "Защищена паролем";
        } else {
            state = "Открытая сеть";
        }
        info.addView(label(state, 19, stateColor, false));
        row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (secured) {
            TextView lock = label("🔒", 22, MUTED, false);
            lock.setPadding(0, 0, dp(16), 0);
            row.addView(lock);
        }

        if (saved || connected) {
            Button forgetBtn = actionButton("Забыть", BUTTON, MUTED,
                    v -> confirmForget(ssid, netId));
            row.addView(forgetBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)));
        }

        row.setOnClickListener(v -> onRowClicked(ssid, secured, eap, saved, connected, netId, caps));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        row.setLayoutParams(lp);
        return row;
    }

    private void onRowClicked(String ssid, boolean secured, boolean eap,
                              boolean saved, boolean connected, int netId, String caps) {
        if (connected) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(ssid)
                    .setMessage(subtitle.getText())
                    .setNegativeButton(Strings.tr("Забыть сеть"), (d, w) -> doForget(ssid, netId))
                    .setPositiveButton(Strings.tr("Закрыть"), null)
                    .show();
            return;
        }
        if (saved && netId >= 0) {
            setNotice("Подключаемся к " + ssid + "...", MUTED);
            Bundle ex = new Bundle();
            ex.putString("ssid", ssid);
            ex.putInt("net_id", netId);
            ex.putString("caps", caps);
            callHelper("wifi_connect", ssid, ex);
            return;
        }
        if (eap) {
            setNotice("Корпоративные сети (802.1X) настраиваются в системных настройках.", ACCENT);
            return;
        }
        if (!secured) {
            setNotice("Подключаемся к " + ssid + "...", MUTED);
            Bundle ex = new Bundle();
            ex.putString("ssid", ssid);
            ex.putString("caps", caps);
            callHelper("wifi_connect", ssid, ex);
            return;
        }
        showPasswordDialog(ssid, caps);
    }

    private void showPasswordDialog(String ssid, String caps) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(28), dp(18), dp(28), dp(8));

        final EditText input = new EditText(this);
        input.setHint(Strings.tr("Пароль Wi-Fi"));
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSingleLine(true);
        box.addView(input);

        CheckBox showPw = new CheckBox(this);
        showPw.setText(Strings.tr("Показать пароль"));
        showPw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        showPw.setPadding(0, dp(12), 0, 0);
        showPw.setOnCheckedChangeListener((btn, checked) -> {
            int pos = input.getSelectionStart();
            input.setInputType(InputType.TYPE_CLASS_TEXT | (checked
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            if (pos >= 0) input.setSelection(pos);
        });
        box.addView(showPw);

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(Strings.tr("Подключение к «" + ssid + "»"))
                .setView(box)
                .setNegativeButton(Strings.tr("Отмена"), null)
                .setPositiveButton(Strings.tr("Подключиться"), (d, w) -> {
                    String pw = input.getText() != null ? input.getText().toString() : "";
                    if (pw.isEmpty()) {
                        setNotice("Введите пароль для " + ssid, BAD);
                        return;
                    }
                    setNotice("Подключаемся к " + ssid + "...", MUTED);
                    Bundle ex = new Bundle();
                    ex.putString("ssid", ssid);
                    ex.putString("password", pw);
                    ex.putString("caps", caps);
                    callHelper("wifi_connect", ssid, ex);
                })
                .show();
    }

    private void confirmForget(String ssid, int netId) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(Strings.tr("Забыть сеть?"))
                .setMessage(Strings.tr("Удалить сохранённый пароль для «" + ssid + "»?"))
                .setNegativeButton(Strings.tr("Отмена"), null)
                .setPositiveButton(Strings.tr("Забыть"), (d, w) -> doForget(ssid, netId))
                .show();
    }

    private void doForget(String ssid, int netId) {
        setNotice("Удаляем сеть " + ssid + "...", MUTED);
        Bundle ex = new Bundle();
        ex.putInt("net_id", netId);
        callHelper("wifi_forget", ssid, ex);
    }

    // ---------------------------------------------------------------- UI helpers

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    private TextView label(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button actionButton(String text, int bg, int fg, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        b.setTextColor(fg);
        b.setBackground(rounded(bg, 12));
        b.setPadding(dp(22), 0, dp(22), 0);
        b.setOnClickListener(click);
        return b;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    /** Four vertical signal bars for the network row. */
    private static final class SignalBarsView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int level;
        private final boolean connected;

        SignalBarsView(Context c, int level, boolean connected) {
            super(c);
            this.level = Math.max(0, Math.min(4, level));
            this.connected = connected;
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float barW = w / 7f;
            float gap = barW * 0.75f;
            for (int i = 0; i < 4; i++) {
                float frac = (i + 1) * 0.25f;
                float top = h * (1f - frac);
                float left = i * (barW + gap);
                boolean active = level >= (i + 1);
                paint.setColor(active ? (connected ? GOOD : Color.WHITE) : 0x44FFFFFF);
                canvas.drawRoundRect(left, top, left + barW, h, 2f, 2f, paint);
            }
        }
    }
}

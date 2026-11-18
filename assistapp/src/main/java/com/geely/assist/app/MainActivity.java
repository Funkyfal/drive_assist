package com.geely.assist.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Seat heating settings: one card per front seat with an on/off switch for
 * "heat when someone sits down" and the level to use. Everything is stored and
 * carried out by the helper (com.geely.modehelper); this screen only shows its
 * state and sends changes.
 */
public class MainActivity extends Activity {
    private static final Uri HELPER = Uri.parse("content://com.geely.modehelper.settings");
    private static final String[] LEVELS = {"Слабый", "Средний", "Сильный"};
    private static final int BG = 0xFF101418, CARD = 0xFF1C232B, BUTTON = 0xFF2B3540;
    private static final int ACCENT = 0xFFFF8A3D, TEXT = 0xFFF2F4F6, MUTED = 0xFF9AA5B1;
    private static final int GOOD = 0xFF5CC27A, BAD = 0xFFE5604D;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            refresh();
            ui.postDelayed(this, 2_000);
        }
    };

    private SeatCard driver, passenger;
    private TextView link;
    private boolean updating;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(40), dp(32), dp(40), dp(24));

        root.addView(text("Подогрев сидений", 42, TEXT, true));
        root.addView(text("Включается, когда на сиденье сели и подогрев был выключен.", 24, MUTED, false));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        driver = new SeatCard("drv", "Водитель");
        passenger = new SeatCard("psg", "Пассажир");
        row.addView(driver.root, cardParams(0, dp(12)));
        row.addView(passenger.root, cardParams(dp(12), 0));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        rp.topMargin = dp(24);
        root.addView(row, rp);

        link = text("", 22, MUTED, false);
        root.addView(link);
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        ui.post(poll);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(poll);
        super.onPause();
    }

    @Override protected void onDestroy() {
        io.shutdown();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- helper calls

    private void refresh() {
        io.execute(() -> {
            Bundle r = null;
            try {
                r = getContentResolver().call(HELPER, "seat_get", null, null);
            } catch (RuntimeException ignored) { }
            final Bundle result = r;
            ui.post(() -> render(result));
        });
    }

    private void send(String seat, Boolean enabled, Integer level) {
        io.execute(() -> {
            Bundle extras = new Bundle();
            if (enabled != null) extras.putBoolean("enabled", enabled);
            if (level != null) extras.putInt("level", level);
            Bundle r = null;
            try {
                r = getContentResolver().call(HELPER, "seat_set", seat, extras);
            } catch (RuntimeException ignored) { }
            final Bundle result = r;
            ui.post(() -> render(result));
        });
    }

    private void render(Bundle b) {
        if (b == null) {
            link.setText("Нет связи с помощником: он установлен и запущен?");
            link.setTextColor(BAD);
            return;
        }
        boolean linked = b.getBoolean("linked");
        link.setText(linked ? "Связь с машиной есть" : "Машина не отвечает");
        link.setTextColor(linked ? GOOD : BAD);
        updating = true;
        driver.bind(b);
        passenger.bind(b);
        updating = false;
    }

    // ---------------------------------------------------------------- one seat

    private final class SeatCard {
        final String key;
        final LinearLayout root;
        final Switch sw;
        final Button[] levels = new Button[3];
        final TextView status;

        SeatCard(String key, String title) {
            this.key = key;
            root = new LinearLayout(MainActivity.this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackground(rounded(CARD, 20));
            root.setPadding(dp(28), dp(24), dp(28), dp(24));

            root.addView(text(title, 36, TEXT, true));

            sw = new Switch(MainActivity.this);
            sw.setText("Включать при посадке");
            sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
            sw.setTextColor(TEXT);
            sw.setPadding(0, dp(20), 0, dp(20));
            sw.setOnCheckedChangeListener((v, checked) -> {
                if (!updating) send(key, checked, null);
            });
            root.addView(sw);

            root.addView(text("Уровень подогрева", 24, MUTED, false));
            LinearLayout buttons = new LinearLayout(MainActivity.this);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < 3; i++) {
                final int level = i + 1;
                Button btn = new Button(MainActivity.this);
                btn.setText(LEVELS[i]);
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
                btn.setAllCaps(false);
                btn.setTextColor(TEXT);
                btn.setOnClickListener((View v) -> send(key, null, level));
                levels[i] = btn;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, dp(96), 1f);
                lp.setMargins(dp(4), dp(12), dp(4), dp(12));
                buttons.addView(btn, lp);
            }
            root.addView(buttons);

            status = text("", 24, MUTED, false);
            root.addView(status);
        }

        void bind(Bundle b) {
            boolean enabled = b.getBoolean(key + "_enabled");
            int level = b.getInt(key + "_level", 1);
            sw.setChecked(enabled);
            for (int i = 0; i < 3; i++) {
                boolean selected = (i + 1) == level;
                levels[i].setBackground(rounded(selected ? ACCENT : BUTTON, 14));
                levels[i].setTextColor(selected ? Color.BLACK : TEXT);
                levels[i].setAlpha(enabled ? 1f : 0.55f);
            }
            int occupied = b.getInt(key + "_occupied", -1);
            int heat = b.getInt(key + "_heat", -1);
            status.setText("Сейчас: " + (occupied == 1 ? "занято" : occupied == 0 ? "свободно" : "нет данных")
                    + ", подогрев: " + (heat == 0 ? "выкл" : heat >= 1 && heat <= 3 ? LEVELS[heat - 1].toLowerCase() : "?"));
        }
    }

    // ---------------------------------------------------------------- view helpers

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(Gravity.START);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private LinearLayout.LayoutParams cardParams(int left, int right) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lp.leftMargin = left;
        lp.rightMargin = right;
        return lp;
    }
}
package com.geely.assist.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact centered modal dialog for configuring custom multi-step heating programs
 * (duration, heat level for seats, pauses, and cycle repeats) per heating widget.
 *
 * Dismissable via the X button OR by tapping outside the modal window.
 * Enforces strict bounds: max 8 steps, 1..30 min per step, 1..5 repeats.
 */
final class HeatProgramDialog {
    private static final Uri HELPER = Uri.parse("content://com.geely.modehelper.settings");
    private static final int MAX_STEPS = 8;
    private static final int MIN_MIN = 1;
    private static final int MAX_MIN = 30;
    private static final int MIN_REP = 1;
    private static final int MAX_REP = 5;

    private static final class StepItem {
        int level;   // 0 = pause, 1..3 = heat
        int minutes; // 1..30

        StepItem(int level, int minutes) {
            this.level = level;
            this.minutes = minutes;
        }
    }

    private HeatProgramDialog() { }

    static boolean isConfigurableWidget(String widgetId) {
        return "hvac_front_heat".equals(widgetId)
                || "hvac_rear_defrost".equals(widgetId)
                || "hvac_defrost".equals(widgetId)
                || "wheel_heat".equals(widgetId)
                || "seat_heat".equals(widgetId);
    }

    private static String widgetTitle(String widgetId) {
        if ("hvac_front_heat".equals(widgetId)) return "Подогрев лобового стекла";
        if ("hvac_rear_defrost".equals(widgetId)) return "Обогрев заднего стекла";
        if ("hvac_defrost".equals(widgetId)) return "Обдув лобового стекла";
        if ("wheel_heat".equals(widgetId)) return "Подогрев руля";
        if ("seat_heat".equals(widgetId)) return "Подогрев сидений";
        return "Настройка обогрева";
    }

    private static String defaultKeyForWidget(String widgetId) {
        if ("hvac_front_heat".equals(widgetId)) return "front_heat";
        if ("hvac_rear_defrost".equals(widgetId)) return "rear_defrost";
        if ("hvac_defrost".equals(widgetId)) return "defrost";
        if ("wheel_heat".equals(widgetId)) return "wheel_heat";
        return "seat_driver";
    }

    static void show(Activity act, SharedPreferences prefs, String widgetId) {
        if (!isConfigurableWidget(widgetId)) return;

        final boolean isSeatWidget = "seat_heat".equals(widgetId);
        final String[] currentKey = { defaultKeyForWidget(widgetId) };
        final boolean[] enabled = { false };
        final int[] repeats = { 1 };
        final List<StepItem> steps = new ArrayList<>();

        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCanceledOnTouchOutside(true);

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(AppTheme.cardDrawable(act, AppTheme.settingsBg, AppTheme.cardBorder, 22));
        card.setPadding(dp(act, 24), dp(act, 20), dp(act, 24), dp(act, 20));

        // Header with title + close X
        LinearLayout hdr = new LinearLayout(act);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleCol = new LinearLayout(act);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(lbl(act, widgetTitle(widgetId), 24, AppTheme.settingsText, true));
        titleCol.addView(lbl(act, "Сценарий работы при ручном включении из Smart Geely", 14, AppTheme.settingsMuted, false));
        hdr.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button closeBtn = btn(act, "✕", AppTheme.settingsPanel, AppTheme.settingsText, v -> dlg.dismiss());
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        closeBtn.setPadding(0, 0, 0, 0);
        hdr.addView(closeBtn, new LinearLayout.LayoutParams(dp(act, 48), dp(act, 48)));
        card.addView(hdr);

        // Optional Driver / Passenger tabs for seat_heat
        final Button[] seatTabBtns = isSeatWidget ? new Button[2] : null;
        if (isSeatWidget) {
            LinearLayout tabRow = new LinearLayout(act);
            tabRow.setOrientation(LinearLayout.HORIZONTAL);
            tabRow.setBackground(AppTheme.rounded(act, AppTheme.settingsPanel, 12));
            tabRow.setPadding(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 48));
            tlp.topMargin = dp(act, 14);
            String[] tabNames = { "Водитель", "Пассажир" };
            for (int i = 0; i < 2; i++) {
                Button tb = btn(act, tabNames[i], Color.TRANSPARENT, AppTheme.settingsText, null);
                tb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                seatTabBtns[i] = tb;
                tabRow.addView(tb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            }
            card.addView(tabRow, tlp);
        }

        // Master enable switch row
        LinearLayout enRow = new LinearLayout(act);
        enRow.setOrientation(LinearLayout.HORIZONTAL);
        enRow.setGravity(Gravity.CENTER_VERTICAL);
        enRow.setBackground(AppTheme.rounded(act, AppTheme.settingsPanel, 14));
        enRow.setPadding(dp(act, 16), dp(act, 12), dp(act, 16), dp(act, 12));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = dp(act, 14);
        enRow.addView(lbl(act, "Включить сценарий обогрева", 19, AppTheme.settingsText, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Switch enSw = AppTheme.createSwitch(act);
        enRow.addView(enSw);
        card.addView(enRow, elp);

        // Scrollable steps list
        ScrollView scroll = new ScrollView(act);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 290));
        slp.topMargin = dp(act, 12);
        final LinearLayout stepsBox = new LinearLayout(act);
        stepsBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(stepsBox);
        card.addView(scroll, slp);

        // Add step / preset bar
        LinearLayout addRow = new LinearLayout(act);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 46));
        alp.topMargin = dp(act, 10);

        final Button addHeatBtn = btn(act, "+ Нагрев", AppTheme.GEELY_BLUE, Color.WHITE, null);
        addHeatBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        final Button addPauseBtn = btn(act, "+ Пауза", AppTheme.settingsPanel, AppTheme.settingsText, null);
        addPauseBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        final Button presetBtn = btn(act, "Пример 3→1→2", AppTheme.settingsPanel, AppTheme.GEELY_BLUE, null);
        presetBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        final Button clearBtn = btn(act, "Очистить", AppTheme.badBg, AppTheme.bad, null);
        clearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);

        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        b1.rightMargin = dp(act, 8);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        b2.rightMargin = dp(act, 8);
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.25f);
        b3.rightMargin = dp(act, 8);
        addRow.addView(addHeatBtn, b1);
        addRow.addView(addPauseBtn, b2);
        addRow.addView(presetBtn, b3);
        addRow.addView(clearBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.95f));
        card.addView(addRow, alp);

        // Repeats + total summary row
        LinearLayout repRow = new LinearLayout(act);
        repRow.setOrientation(LinearLayout.HORIZONTAL);
        repRow.setGravity(Gravity.CENTER_VERTICAL);
        repRow.setBackground(AppTheme.rounded(act, AppTheme.settingsPanel, 14));
        repRow.setPadding(dp(act, 16), dp(act, 10), dp(act, 16), dp(act, 10));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(act, 10);

        final TextView summaryTv = lbl(act, "", 16, AppTheme.settingsMuted, false);
        repRow.addView(summaryTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        repRow.addView(lbl(act, "Повторы:", 16, AppTheme.settingsText, true));

        Button repMinus = btn(act, "−", AppTheme.settingsRow, AppTheme.settingsText, null);
        repMinus.setPadding(0, 0, 0, 0);
        final TextView repValTv = lbl(act, "1", 19, AppTheme.GEELY_BLUE, true);
        repValTv.setGravity(Gravity.CENTER);
        Button repPlus = btn(act, "+", AppTheme.settingsRow, AppTheme.settingsText, null);
        repPlus.setPadding(0, 0, 0, 0);

        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(dp(act, 42), dp(act, 38));
        mLp.leftMargin = dp(act, 10);
        repRow.addView(repMinus, mLp);
        repRow.addView(repValTv, new LinearLayout.LayoutParams(dp(act, 42), dp(act, 38)));
        repRow.addView(repPlus, new LinearLayout.LayoutParams(dp(act, 42), dp(act, 38)));
        card.addView(repRow, rlp);

        // Footer buttons
        LinearLayout foot = new LinearLayout(act);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.END);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 50));
        flp.topMargin = dp(act, 14);
        Button cancelBtn = btn(act, "Отмена", AppTheme.settingsPanel, AppTheme.settingsText, v -> dlg.dismiss());
        Button saveBtn = btn(act, "Сохранить сценарий", AppTheme.GEELY_BLUE, Color.WHITE, null);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(act, 160), ViewGroup.LayoutParams.MATCH_PARENT);
        clp.rightMargin = dp(act, 10);
        foot.addView(cancelBtn, clp);
        foot.addView(saveBtn, new LinearLayout.LayoutParams(dp(act, 260), ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(foot, flp);

        final Runnable[] renderAll = new Runnable[1];

        final Runnable loadCurrent = () -> {
            String raw = loadSpec(act, prefs, currentKey[0]);
            parseInto(currentKey[0], raw, enabled, repeats, steps);
            enSw.setChecked(enabled[0]);
            renderAll[0].run();
        };

        renderAll[0] = () -> {
            if (isSeatWidget && seatTabBtns != null) {
                boolean drv = "seat_driver".equals(currentKey[0]);
                seatTabBtns[0].setBackground(AppTheme.rounded(act, drv ? AppTheme.GEELY_BLUE : Color.TRANSPARENT, 10));
                seatTabBtns[0].setTextColor(drv ? Color.WHITE : AppTheme.settingsText);
                seatTabBtns[1].setBackground(AppTheme.rounded(act, !drv ? AppTheme.GEELY_BLUE : Color.TRANSPARENT, 10));
                seatTabBtns[1].setTextColor(!drv ? Color.WHITE : AppTheme.settingsText);
            }

            boolean seatKey = isSeatKey(currentKey[0]);
            stepsBox.removeAllViews();
            if (steps.isEmpty()) {
                TextView empty = lbl(act,
                        "Шагов пока нет. Нажмите «+ Нагрев» или «Пример 3→1→2», чтобы собрать сценарий (до 8 шагов).",
                        16, AppTheme.settingsMuted, false);
                empty.setPadding(dp(act, 8), dp(act, 28), dp(act, 8), dp(act, 28));
                empty.setGravity(Gravity.CENTER);
                stepsBox.addView(empty);
            } else {
                for (int i = 0; i < steps.size(); i++) {
                    final int idx = i;
                    final StepItem st = steps.get(i);
                    LinearLayout row = new LinearLayout(act);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setBackground(AppTheme.rounded(act, AppTheme.settingsPanel, 12));
                    row.setPadding(dp(act, 12), dp(act, 8), dp(act, 10), dp(act, 8));
                    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0) rowLp.topMargin = dp(act, 8);

                    TextView numTv = lbl(act, (i + 1) + ".", 16, AppTheme.settingsMuted, true);
                    row.addView(numTv, new LinearLayout.LayoutParams(dp(act, 28), ViewGroup.LayoutParams.WRAP_CONTENT));

                    // Toggle Heat / Pause badge
                    boolean isHeat = st.level > 0;
                    Button typeBtn = btn(act, isHeat ? "🔥 Нагрев" : "⏸ Пауза",
                            isHeat ? AppTheme.heatActiveBg : AppTheme.settingsRow,
                            isHeat ? AppTheme.warm : AppTheme.settingsMuted, v -> {
                                st.level = (st.level > 0) ? 0 : (seatKey ? 2 : 1);
                                renderAll[0].run();
                            });
                    typeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                    typeBtn.setPadding(dp(act, 12), 0, dp(act, 12), 0);
                    LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(dp(act, 134), dp(act, 40));
                    tpLp.rightMargin = dp(act, 8);
                    row.addView(typeBtn, tpLp);

                    // Seat level selector (1 / 2 / 3) when heat is ON for seats
                    if (seatKey && isHeat) {
                        for (int lv = 1; lv <= 3; lv++) {
                            final int flv = lv;
                            boolean sel = (st.level == lv);
                            Button lb = btn(act, String.valueOf(lv),
                                    sel ? AppTheme.warm : AppTheme.settingsRow,
                                    sel ? Color.WHITE : AppTheme.settingsText, v -> {
                                        st.level = flv;
                                        renderAll[0].run();
                                    });
                            lb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                            lb.setPadding(0, 0, 0, 0);
                            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(act, 38), dp(act, 38));
                            llp.rightMargin = dp(act, 5);
                            row.addView(lb, llp);
                        }
                    }

                    // Spacer
                    row.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1f));

                    // Duration stepper
                    Button mBtn = btn(act, "−", AppTheme.settingsRow, AppTheme.settingsText, v -> {
                        st.minutes = Math.max(MIN_MIN, st.minutes - 1);
                        renderAll[0].run();
                    });
                    mBtn.setPadding(0, 0, 0, 0);
                    TextView minTv = lbl(act, st.minutes + " мин", 16, AppTheme.settingsText, true);
                    minTv.setGravity(Gravity.CENTER);
                    Button pBtn = btn(act, "+", AppTheme.settingsRow, AppTheme.settingsText, v -> {
                        st.minutes = Math.min(MAX_MIN, st.minutes + 1);
                        renderAll[0].run();
                    });
                    pBtn.setPadding(0, 0, 0, 0);

                    row.addView(mBtn, new LinearLayout.LayoutParams(dp(act, 38), dp(act, 38)));
                    row.addView(minTv, new LinearLayout.LayoutParams(dp(act, 72), dp(act, 38)));
                    row.addView(pBtn, new LinearLayout.LayoutParams(dp(act, 38), dp(act, 38)));

                    // Remove step
                    Button delBtn = btn(act, "✕", AppTheme.badBg, AppTheme.bad, v -> {
                        steps.remove(idx);
                        renderAll[0].run();
                    });
                    delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                    delBtn.setPadding(0, 0, 0, 0);
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(act, 38), dp(act, 38));
                    dlp.leftMargin = dp(act, 8);
                    row.addView(delBtn, dlp);

                    stepsBox.addView(row, rowLp);
                }
            }

            boolean full = steps.size() >= MAX_STEPS;
            addHeatBtn.setEnabled(!full);
            addHeatBtn.setAlpha(full ? 0.45f : 1f);
            addPauseBtn.setEnabled(!full);
            addPauseBtn.setAlpha(full ? 0.45f : 1f);

            int cycleMin = 0;
            for (StepItem s : steps) cycleMin += s.minutes;
            int totalMin = cycleMin * repeats[0];
            repValTv.setText(String.valueOf(repeats[0]));
            summaryTv.setText(Strings.tr(
                    "Шагов: " + steps.size() + "/" + MAX_STEPS + " · Итого: " + totalMin + " мин"));
            Strings.translateTree(card);
        };

        enSw.setOnCheckedChangeListener((v, ch) -> enabled[0] = ch);

        addHeatBtn.setOnClickListener(v -> {
            if (steps.size() >= MAX_STEPS) return;
            steps.add(new StepItem(isSeatKey(currentKey[0]) ? 3 : 1, 3));
            enabled[0] = true;
            enSw.setChecked(true);
            renderAll[0].run();
        });

        addPauseBtn.setOnClickListener(v -> {
            if (steps.size() >= MAX_STEPS) return;
            steps.add(new StepItem(0, 1));
            renderAll[0].run();
        });

        presetBtn.setOnClickListener(v -> {
            steps.clear();
            if (isSeatKey(currentKey[0])) {
                steps.add(new StepItem(3, 4));
                steps.add(new StepItem(2, 5));
                steps.add(new StepItem(1, 5));
                repeats[0] = 1;
            } else {
                steps.add(new StepItem(1, 3));
                steps.add(new StepItem(0, 1));
                steps.add(new StepItem(1, 2));
                repeats[0] = 2;
            }
            enabled[0] = true;
            enSw.setChecked(true);
            renderAll[0].run();
        });

        clearBtn.setOnClickListener(v -> {
            steps.clear();
            enabled[0] = false;
            repeats[0] = 1;
            enSw.setChecked(false);
            renderAll[0].run();
        });

        repMinus.setOnClickListener(v -> {
            repeats[0] = Math.max(MIN_REP, repeats[0] - 1);
            renderAll[0].run();
        });
        repPlus.setOnClickListener(v -> {
            repeats[0] = Math.min(MAX_REP, repeats[0] + 1);
            renderAll[0].run();
        });

        if (isSeatWidget && seatTabBtns != null) {
            seatTabBtns[0].setOnClickListener(v -> {
                saveSpec(act, prefs, currentKey[0], encode(enabled[0], repeats[0], steps));
                currentKey[0] = "seat_driver";
                loadCurrent.run();
            });
            seatTabBtns[1].setOnClickListener(v -> {
                saveSpec(act, prefs, currentKey[0], encode(enabled[0], repeats[0], steps));
                currentKey[0] = "seat_passenger";
                loadCurrent.run();
            });
        }

        saveBtn.setOnClickListener(v -> {
            String spec = encode(enabled[0], repeats[0], steps);
            saveSpec(act, prefs, currentKey[0], spec);
            Toast.makeText(act, Strings.tr("Сценарий обогрева сохранён"), Toast.LENGTH_SHORT).show();
            dlg.dismiss();
        });

        loadCurrent.run();

        dlg.setContentView(card);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = dp(act, 780);
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.dimAmount = 0.62f;
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setAttributes(lp);
        }
        dlg.show();
    }

    private static boolean isSeatKey(String key) {
        return "seat_driver".equals(key) || "seat_passenger".equals(key);
    }

    private static String encode(boolean en, int rep, List<StepItem> steps) {
        StringBuilder sb = new StringBuilder();
        sb.append(en && !steps.isEmpty() ? '1' : '0').append(';')
          .append(Math.max(MIN_REP, Math.min(MAX_REP, rep))).append(';');
        int limit = Math.min(MAX_STEPS, steps.size());
        for (int i = 0; i < limit; i++) {
            if (i > 0) sb.append(',');
            StepItem s = steps.get(i);
            sb.append(s.level).append(':').append(s.minutes);
        }
        return sb.toString();
    }

    private static void parseInto(String key, String raw, boolean[] enOut, int[] repOut, List<StepItem> out) {
        enOut[0] = false;
        repOut[0] = 1;
        out.clear();
        if (raw == null || raw.trim().isEmpty()) return;
        String[] parts = raw.trim().split(";", 3);
        enOut[0] = parts.length >= 1 && "1".equals(parts[0].trim());
        if (parts.length >= 2) {
            try { repOut[0] = Math.max(MIN_REP, Math.min(MAX_REP, Integer.parseInt(parts[1].trim()))); }
            catch (NumberFormatException ignored) { }
        }
        int maxLvl = isSeatKey(key) ? 3 : 1;
        if (parts.length >= 3 && !parts[2].trim().isEmpty()) {
            for (String tok : parts[2].trim().split(",")) {
                if (out.size() >= MAX_STEPS) break;
                String[] kv = tok.trim().split(":", 2);
                if (kv.length != 2) continue;
                try {
                    int lvl = Math.max(0, Math.min(maxLvl, Integer.parseInt(kv[0].trim())));
                    int mins = Math.max(MIN_MIN, Math.min(MAX_MIN, Integer.parseInt(kv[1].trim())));
                    out.add(new StepItem(lvl, mins));
                } catch (NumberFormatException ignored) { }
            }
        }
    }

    private static String loadSpec(Context ctx, SharedPreferences prefs, String key) {
        try {
            Bundle b = ctx.getContentResolver().call(HELPER, "heat_prog_get", null, null);
            if (b != null && b.containsKey("prog_" + key)) {
                String s = b.getString("prog_" + key, "");
                if (s != null && !s.isEmpty()) return s;
            }
        } catch (Throwable ignored) { }
        return prefs.getString("heat_prog_" + key, "");
    }

    private static void saveSpec(Context ctx, SharedPreferences prefs, String key, String spec) {
        prefs.edit().putString("heat_prog_" + key, spec).commit();
        try {
            Bundle ex = new Bundle();
            ex.putString("spec", spec);
            ctx.getContentResolver().call(HELPER, "heat_prog_set", key, ex);
        } catch (Throwable ignored) { }
    }

    private static int dp(Context ctx, int v) {
        return AppTheme.dp(ctx, v);
    }

    private static TextView lbl(Context ctx, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(Strings.tr(s));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(AppTheme.font(bold));
        return t;
    }

    private static Button btn(Context ctx, String text, int bg, int fg, View.OnClickListener click) {
        Button b = new Button(ctx);
        b.setText(Strings.tr(text));
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setTextColor(fg);
        b.setTypeface(AppTheme.font(true));
        b.setBackground(AppTheme.rounded(ctx, bg, 12));
        b.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0);
        if (click != null) b.setOnClickListener(click);
        AppTheme.attachPressScale(b, 1.055f);
        return b;
    }
}

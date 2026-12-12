package com.geely.assist.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.geely.assist.core.DashboardGrid.Placed;
import com.geely.assist.core.StatusFormat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Modular widget catalog and renderers for the 10x5 car dashboard.
 */
final class DashboardWidgets {
    static final int CARD = 0xFF1C232B, SUBCARD = 0xFF232C36, BUTTON = 0xFF2B3540;
    static final int CARD_TRANSLUCENT = 0xCC161C23;
    static final int ACCENT = 0xFFFF8A3D, COOL = 0xFF3A8DDE;
    static final int TEXT = 0xFFF2F4F6, MUTED = 0xFF9AA5B1;
    static final int GOOD = 0xFF5CC27A, BAD = 0xFFE5604D;
    static final int ACTIVE_GREEN_BG = 0xFF21362B, ACTIVE_BLUE_BG = 0xFF1D3145, ACTIVE_AMBER_BG = 0xFF3B2B1C;
    static volatile boolean wallpaperActive = false;

    interface WidgetHolder {
        View root();
        void bind(Bundle status, Bundle seat);
    }

    interface Callbacks {
        void onApplySeat(String seat, int level);
        void onOpenSeatDetails();
        void onToggleHvac(String which, boolean on);
        void onToggleWheelHeat(int level);
        void onOpenCarPlay();
        void onOpenWifi();
        void onToggleOverlayTop(boolean on);
        void onOpenStockHome();
    }

    static final class WidgetDef {
        final String id;
        final String title;
        final String desc;
        final int defaultSpanX;
        final int defaultSpanY;
        final int[][] sizes;

        WidgetDef(String id, String title, String desc, int defaultSpanX, int defaultSpanY, int[][] sizes) {
            this.id = id;
            this.title = title;
            this.desc = desc;
            this.defaultSpanX = defaultSpanX;
            this.defaultSpanY = defaultSpanY;
            this.sizes = sizes;
        }
    }

    private static final int[][] CARD_SIZES = {{2, 2}, {3, 2}, {4, 2}, {5, 2}, {4, 3}};
    private static final int[][] TILE_SIZES = {{1, 1}, {2, 1}, {2, 2}};
    private static final int[][] SPEED_SIZES = {{2, 1}, {2, 2}, {3, 2}, {4, 2}};
    private static final int[][] CLOCK_SIZES = {{2, 1}, {3, 1}, {2, 2}, {3, 2}, {4, 2}};

    static final WidgetDef[] CATALOG = {
            new WidgetDef("car_status", "Заряд и машина", "Заряд, температура, климат и передача", 4, 2, CARD_SIZES),
            new WidgetDef("speed", "Скорость ТС", "Текущая скорость автомобиля (км/ч)", 2, 2, SPEED_SIZES),
            new WidgetDef("clock", "Часы и дата", "Текущее время, день недели и дата", 3, 2, CLOCK_SIZES),
            new WidgetDef("seat_heat", "Подогрев сидений", "Водитель и пассажир: уровни 0..3", 4, 2, CARD_SIZES),
            new WidgetDef("hvac_power", "Обдув (климат)", "Включение и выключение климата", 2, 1, TILE_SIZES),
            new WidgetDef("hvac_ac", "Кондиционер A/C", "Включение и выключение A/C", 2, 1, TILE_SIZES),
            new WidgetDef("hvac_defrost", "Обдув лобового", "Максимальный обдув переднего стекла", 2, 1, TILE_SIZES),
            new WidgetDef("hvac_rear_defrost", "Обогрев заднего", "Обогрев заднего стекла", 2, 1, TILE_SIZES),
            new WidgetDef("hvac_front_heat", "Подогрев лобового", "Электроподогрев переднего стекла", 2, 1, TILE_SIZES),
            new WidgetDef("wheel_heat", "Обогрев руля", "Включение и выключение обогрева руля", 2, 1, TILE_SIZES),
            new WidgetDef("carplay", "Apple CarPlay", "Быстрый переход в CarPlay", 2, 1, TILE_SIZES),
            new WidgetDef("door_lock", "Замок дверей", "Статус замков дверей (только чтение)", 2, 1, TILE_SIZES),
            new WidgetDef("quick_actions", "Быстрые действия", "Wi-Fi, шторка, настройки, выход", 4, 2,
                    new int[][]{{2, 1}, {2, 2}, {4, 2}})
    };

    private DashboardWidgets() { }

    static WidgetDef findDef(String id) {
        for (WidgetDef d : CATALOG) {
            if (d.id.equals(id)) return d;
        }
        return null;
    }

    static WidgetHolder create(Context ctx, Placed p, Callbacks cb) {
        if ("car_status".equals(p.id)) return new CarStatusWidget(ctx, p.spanX, p.spanY);
        if ("speed".equals(p.id)) return new SpeedWidget(ctx, p.spanX, p.spanY);
        if ("clock".equals(p.id)) return new ClockWidget(ctx, p.spanX, p.spanY);
        if ("seat_heat".equals(p.id)) return new SeatHeatWidget(ctx, p.spanX, p.spanY, cb);
        if ("hvac_power".equals(p.id)) return new HvacToggleWidget(ctx, p, "power", "Обдув", "Климат", ACTIVE_GREEN_BG, GOOD, cb);
        if ("hvac_ac".equals(p.id)) return new HvacToggleWidget(ctx, p, "ac", "A/C", "Кондиционер", ACTIVE_BLUE_BG, COOL, cb);
        if ("hvac_defrost".equals(p.id)) return new HvacToggleWidget(ctx, p, "defrost", "Лобовое", "Обдув стекла", ACTIVE_AMBER_BG, ACCENT, cb);
        if ("hvac_rear_defrost".equals(p.id)) return new HvacToggleWidget(ctx, p, "rear_defrost", "Заднее", "Обогрев стекла", ACTIVE_AMBER_BG, ACCENT, cb);
        if ("hvac_front_heat".equals(p.id)) return new HvacToggleWidget(ctx, p, "front_heat", "Подогрев", "Переднее стекло", ACTIVE_AMBER_BG, ACCENT, cb);
        if ("wheel_heat".equals(p.id)) return new WheelHeatWidget(ctx, p, cb);
        if ("carplay".equals(p.id)) return new CarPlayWidget(ctx, p, cb);
        if ("door_lock".equals(p.id)) return new DoorLockWidget(ctx, p);
        if ("quick_actions".equals(p.id)) return new QuickActionsWidget(ctx, p.spanX, p.spanY, cb);
        return null;
    }

    // ---------------------------------------------------------------- car status

    private static final class CarStatusWidget implements WidgetHolder {
        final LinearLayout card;
        final TextView socText, outsideText, cabinText, gearText;
        final View barFill;

        CarStatusWidget(Context ctx, int sx, int sy) {
            boolean compact = sx <= 2;
            card = widgetCard(ctx, compact ? "Заряд" : "Заряд и машина", sx + "×" + sy);

            socText = label(ctx, "--%", compact ? 40 : 54, TEXT, true);
            socText.setPadding(0, dp(ctx, 4), 0, dp(ctx, 6));
            card.addView(socText);

            FrameLayout barBg = new FrameLayout(ctx);
            barBg.setBackground(rounded(ctx, SUBCARD, 8));
            barFill = new View(ctx);
            barFill.setBackground(rounded(ctx, GOOD, 8));
            barBg.addView(barFill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 12));
            bp.bottomMargin = dp(ctx, 12);
            card.addView(barBg, bp);

            LinearLayout metricsRow = new LinearLayout(ctx);
            metricsRow.setOrientation(compact ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            int mSp = compact ? 18 : 21;
            outsideText = label(ctx, "Улица: --", mSp, MUTED, false);
            cabinText = label(ctx, "Климат: --", mSp, MUTED, false);
            gearText = label(ctx, "Режим: --", mSp, MUTED, false);

            if (compact) {
                metricsRow.addView(outsideText);
                metricsRow.addView(cabinText);
                metricsRow.addView(gearText);
            } else {
                metricsRow.addView(outsideText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                metricsRow.addView(cabinText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                metricsRow.addView(gearText);
            }
            card.addView(metricsRow);
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            float socRaw = status.getFloat("soc", Float.NaN);
            Float soc = Float.isNaN(socRaw) ? null : socRaw;
            socText.setText(StatusFormat.percentText(soc));
            boolean low = StatusFormat.isLow(soc);
            socText.setTextColor(low ? BAD : TEXT);

            final float frac = StatusFormat.fill(soc);
            final View parent = (View) barFill.getParent();
            int pw = parent.getWidth();
            if (pw > 0) {
                ViewGroup.LayoutParams flp = barFill.getLayoutParams();
                flp.width = Math.max(0, Math.round(pw * frac));
                barFill.setLayoutParams(flp);
            } else {
                parent.post(() -> {
                    int w = parent.getWidth();
                    if (w > 0) {
                        ViewGroup.LayoutParams flp = barFill.getLayoutParams();
                        flp.width = Math.max(0, Math.round(w * frac));
                        barFill.setLayoutParams(flp);
                    }
                });
            }
            barFill.setBackground(rounded(ctx, low ? BAD : GOOD, 8));

            float outRaw = status.getFloat("outside", Float.NaN);
            Float out = Float.isNaN(outRaw) ? null : outRaw;
            outsideText.setText("Улица: " + StatusFormat.temperatureText(out, true));

            float spRaw = status.getFloat("sp_l", Float.NaN);
            Float sp = Float.isNaN(spRaw) ? null : spRaw;
            int fan = status.getInt("fan", -1);
            cabinText.setText("Климат: " + (fan == 0 ? "OFF"
                    : StatusFormat.temperatureText(sp, true) + (fan > 0 ? " · " + fan : "")));

            int g = status.getInt("gear", -1);
            String gs = g == 1 ? "N" : g == 2 ? "R" : g == 4 ? "P" : g == 8 ? "D" : "--";
            gearText.setText("КПП: " + gs);
        }
    }

    // ---------------------------------------------------------------- seat heat

    private static final class SeatHeatWidget implements WidgetHolder {
        final LinearLayout card;
        final SeatRow driver, passenger;

        SeatHeatWidget(Context ctx, int sx, int sy, Callbacks cb) {
            boolean sideBySide = sx >= 4;
            card = widgetCard(ctx, sx <= 2 ? "Подогрев" : "Подогрев сидений", null);

            LinearLayout header = (LinearLayout) card.getChildAt(0);
            Button details = actionButton(ctx, sx <= 2 ? "⋯" : "Настройки", BUTTON, TEXT,
                    v -> cb.onOpenSeatDetails());
            details.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            details.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0);
            header.addView(details, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40)));

            LinearLayout container = new LinearLayout(ctx);
            container.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            boolean compact = sx <= 3;
            driver = new SeatRow(ctx, "drv", compact ? "Вод." : "Водитель", compact, cb);
            passenger = new SeatRow(ctx, "psg", compact ? "Пасс." : "Пассажир", compact, cb);

            if (sideBySide) {
                LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                lp1.rightMargin = dp(ctx, 6);
                LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                lp2.leftMargin = dp(ctx, 6);
                container.addView(driver.root, lp1);
                container.addView(passenger.root, lp2);
            } else {
                LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
                lp1.bottomMargin = dp(ctx, 6);
                container.addView(driver.root, lp1);
                container.addView(passenger.root, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            }
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            cp.topMargin = dp(ctx, 8);
            card.addView(container, cp);
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (seat == null) return;
            driver.bind(seat);
            passenger.bind(seat);
        }

        private static final class SeatRow {
            final String key;
            final LinearLayout root;
            final TextView state;
            final Button[] btns = new Button[4];

            SeatRow(Context ctx, String key, String title, boolean compact, Callbacks cb) {
                this.key = key;
                root = new LinearLayout(ctx);
                root.setOrientation(LinearLayout.VERTICAL);
                root.setBackground(rounded(ctx, SUBCARD, 14));
                root.setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8));

                LinearLayout top = new LinearLayout(ctx);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);
                top.addView(label(ctx, title, compact ? 18 : 22, TEXT, true),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                state = label(ctx, "", compact ? 14 : 17, MUTED, false);
                top.addView(state);
                root.addView(top);

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                String[] labels = {"0", "1", "2", "3"};
                for (int i = 0; i < 4; i++) {
                    final int lvl = i;
                    Button b = actionButton(ctx, labels[i], BUTTON, TEXT, v -> cb.onApplySeat(key, lvl));
                    b.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 17 : 20);
                    b.setPadding(0, 0, 0, 0);
                    btns[i] = b;
                    LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    bp.setMargins(dp(ctx, 3), dp(ctx, 6), dp(ctx, 3), 0);
                    row.addView(b, bp);
                }
                root.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            }

            void bind(Bundle b) {
                Context ctx = root.getContext();
                int heat = b.getInt(key + "_heat", -1);
                boolean auto = b.getBoolean(key + "_enabled");
                state.setText(auto ? "Авто" : "Ручн.");
                state.setTextColor(auto ? GOOD : MUTED);
                for (int i = 0; i < 4; i++) {
                    boolean active = (heat == i);
                    btns[i].setBackground(rounded(ctx, active ? (i == 0 ? BUTTON : ACCENT) : 0xFF1D242C, 10));
                    btns[i].setTextColor(active && i > 0 ? Color.BLACK : (active ? TEXT : MUTED));
                }
            }
        }
    }

    // ---------------------------------------------------------------- HVAC toggle tile

    private static final class HvacToggleWidget implements WidgetHolder {
        final String which;
        final int activeBg, activeTint;
        final LinearLayout card;
        final TextView titleView, stateView;
        boolean currentOn;

        HvacToggleWidget(Context ctx, Placed p, String which, String shortTitle,
                         String longTitle, int activeBg, int activeTint, Callbacks cb) {
            this.which = which;
            this.activeBg = activeBg;
            this.activeTint = activeTint;

            boolean tiny = p.spanX == 1 && p.spanY == 1;
            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(rounded(ctx, CARD, 18));
            card.setPadding(dp(ctx, tiny ? 14 : 20), dp(ctx, 12), dp(ctx, tiny ? 14 : 20), dp(ctx, 12));

            titleView = label(ctx, tiny ? shortTitle : longTitle, tiny ? 21 : 25, TEXT, true);
            card.addView(titleView);

            stateView = label(ctx, "--", tiny ? 16 : 19, MUTED, false);
            stateView.setPadding(0, dp(ctx, 4), 0, 0);
            card.addView(stateView);

            card.setOnClickListener(v -> cb.onToggleHvac(which, !currentOn));
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            int val = status.getInt("hvac_" + which, -1);
            if ("power".equals(which) && val < 0) {
                int fan = status.getInt("fan", -1);
                if (fan >= 0) val = fan > 0 ? 1 : 0;
            }
            currentOn = (val == 1);
            card.setBackground(rounded(ctx, currentOn ? activeBg : CARD, 18));
            if (val < 0) {
                stateView.setText("Нет данных");
                stateView.setTextColor(MUTED);
            } else if (currentOn) {
                int fan = status.getInt("fan", -1);
                String extra = "power".equals(which) && fan > 0 ? " · вент " + fan : "";
                stateView.setText("Включён" + extra);
                stateView.setTextColor(activeTint);
            } else {
                stateView.setText("Выключен");
                stateView.setTextColor(MUTED);
            }
        }
    }

    // ---------------------------------------------------------------- steering wheel heat

    private static final class WheelHeatWidget implements WidgetHolder {
        final LinearLayout card;
        final TextView stateView;
        boolean currentOn;

        WheelHeatWidget(Context ctx, Placed p, Callbacks cb) {
            boolean tiny = p.spanX == 1 && p.spanY == 1;
            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(rounded(ctx, CARD, 18));
            card.setPadding(dp(ctx, tiny ? 14 : 20), dp(ctx, 12), dp(ctx, tiny ? 14 : 20), dp(ctx, 12));

            card.addView(label(ctx, tiny ? "Руль" : "Обогрев руля", tiny ? 21 : 25, TEXT, true));
            stateView = label(ctx, "--", tiny ? 16 : 19, MUTED, false);
            stateView.setPadding(0, dp(ctx, 4), 0, 0);
            card.addView(stateView);

            card.setOnClickListener(v -> cb.onToggleWheelHeat(currentOn ? 0 : 1));
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            int val = status.getInt("wheel_heat", -1);
            if (val <= 0 && status.getInt("ac_swheat", -1) > 0) val = status.getInt("ac_swheat");
            currentOn = val > 0;
            card.setBackground(rounded(ctx, currentOn ? ACTIVE_AMBER_BG : CARD, 18));
            if (val < 0) {
                stateView.setText("Нет данных");
                stateView.setTextColor(MUTED);
            } else if (currentOn) {
                stateView.setText(val > 1 ? "Включён (" + val + ")" : "Включён");
                stateView.setTextColor(ACCENT);
            } else {
                stateView.setText("Выключен");
                stateView.setTextColor(MUTED);
            }
        }
    }

    // ---------------------------------------------------------------- CarPlay shortcut

    private static final class CarPlayWidget implements WidgetHolder {
        final LinearLayout card;
        final TextView stateView;

        CarPlayWidget(Context ctx, Placed p, Callbacks cb) {
            boolean tiny = p.spanX == 1 && p.spanY == 1;
            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(rounded(ctx, ACTIVE_BLUE_BG, 18));
            card.setPadding(dp(ctx, tiny ? 14 : 20), dp(ctx, 12), dp(ctx, tiny ? 14 : 20), dp(ctx, 12));

            card.addView(label(ctx, tiny ? "CarPlay" : "Apple CarPlay", tiny ? 21 : 25, TEXT, true));
            stateView = label(ctx, "Открыть", tiny ? 16 : 19, COOL, false);
            stateView.setPadding(0, dp(ctx, 4), 0, 0);
            card.addView(stateView);

            card.setOnClickListener(v -> cb.onOpenCarPlay());
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            boolean cp = status.getBoolean("carplay", false);
            card.setBackground(rounded(ctx, cp ? ACTIVE_GREEN_BG : ACTIVE_BLUE_BG, 18));
            stateView.setText(cp ? "Активен · открыть" : "Открыть");
            stateView.setTextColor(cp ? GOOD : COOL);
        }
    }

    // ---------------------------------------------------------------- door lock status (read-only)

    private static final class DoorLockWidget implements WidgetHolder {
        final LinearLayout card;
        final TextView titleView, stateView;

        DoorLockWidget(Context ctx, Placed p) {
            boolean tiny = p.spanX == 1 && p.spanY == 1;
            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(rounded(ctx, CARD, 18));
            card.setPadding(dp(ctx, tiny ? 14 : 20), dp(ctx, 12), dp(ctx, tiny ? 14 : 20), dp(ctx, 12));

            titleView = label(ctx, tiny ? "Замок" : "Замок дверей", tiny ? 21 : 25, TEXT, true);
            card.addView(titleView);

            stateView = label(ctx, "--", tiny ? 16 : 19, MUTED, false);
            stateView.setPadding(0, dp(ctx, 4), 0, 0);
            card.addView(stateView);
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            int lock = status.getInt("door_lock", -1);
            if (lock >= 0) {
                boolean locked = (lock == 1);
                card.setBackground(rounded(ctx, locked ? ACTIVE_AMBER_BG : ACTIVE_GREEN_BG, 18));
                stateView.setText(locked ? "Закрыты" : "Открыты");
                stateView.setTextColor(locked ? ACCENT : GOOD);
            } else {
                card.setBackground(rounded(ctx, CARD, 18));
                stateView.setText("Нет данных");
                stateView.setTextColor(MUTED);
            }
        }
    }

    // ---------------------------------------------------------------- quick actions

    private static final class QuickActionsWidget implements WidgetHolder {
        final LinearLayout card;
        final Button wifiBtn, overlayBtn, seatBtn, homeBtn;

        QuickActionsWidget(Context ctx, int sx, int sy, Callbacks cb) {
            card = widgetCard(ctx, sx <= 2 ? "Действия" : "Быстрые действия", sx + "×" + sy);
            GridLayout tiles = new GridLayout(ctx);
            tiles.setColumnCount(sx >= 3 || sy == 1 ? 2 : 1);
            tiles.setRowCount(sx >= 3 || sy == 1 ? 2 : 4);

            wifiBtn = tile(ctx, "Wi-Fi: --", v -> cb.onOpenWifi());
            overlayBtn = tile(ctx, "Шторка: --", v -> cb.onToggleOverlayTop(
                    card.getTag() == null || !((Boolean) card.getTag())));
            seatBtn = tile(ctx, "Подогрев (настр.)", v -> cb.onOpenSeatDetails());
            homeBtn = tile(ctx, "Экран Geely", v -> cb.onOpenStockHome());

            Button[] all = {wifiBtn, overlayBtn, seatBtn, homeBtn};
            int cols = tiles.getColumnCount();
            for (int i = 0; i < all.length; i++) {
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                        GridLayout.spec(i / cols, 1, 1f),
                        GridLayout.spec(i % cols, 1, 1f));
                lp.width = 0;
                lp.height = 0;
                lp.setMargins(dp(ctx, 4), dp(ctx, 4), dp(ctx, 4), dp(ctx, 4));
                tiles.addView(all[i], lp);
            }
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            tp.topMargin = dp(ctx, 6);
            card.addView(tiles, tp);
        }

        private Button tile(Context ctx, String text, View.OnClickListener click) {
            Button b = actionButton(ctx, text, SUBCARD, TEXT, click);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            b.setPadding(dp(ctx, 10), 0, dp(ctx, 10), 0);
            return b;
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            boolean wifiOn = status.getBoolean("wifi_enabled");
            boolean wifiConn = status.getBoolean("wifi_connected");
            String ssid = status.getString("wifi_ssid", "");
            wifiBtn.setText(!wifiOn ? "Wi-Fi: выкл"
                    : (wifiConn && !ssid.isEmpty() ? "Wi-Fi: " + ssid : "Wi-Fi: не подкл."));

            boolean topOn = status.getInt("cfg_top_on", 1) == 1;
            card.setTag(topOn);
            overlayBtn.setText("Шторка: " + (topOn ? "вкл" : "выкл"));
            overlayBtn.setBackground(rounded(ctx, topOn ? ACTIVE_GREEN_BG : SUBCARD, 12));
        }
    }

    // ---------------------------------------------------------------- speed

    private static final class SpeedWidget implements WidgetHolder {
        final LinearLayout card;
        final TextView valueText, unitText, gearBadge;

        SpeedWidget(Context ctx, int sx, int sy) {
            boolean flat = sy == 1;
            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(rounded(ctx, cardBg(), 18));
            card.setPadding(dp(ctx, 16), dp(ctx, flat ? 8 : 14), dp(ctx, 16), dp(ctx, flat ? 8 : 14));

            if (flat) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL | Gravity.CENTER_HORIZONTAL);
                valueText = label(ctx, "--", 44, TEXT, true);
                unitText = label(ctx, " км/ч", 18, MUTED, false);
                unitText.setPadding(dp(ctx, 4), dp(ctx, 12), 0, 0);
                row.addView(valueText);
                row.addView(unitText);
                card.addView(row);
                gearBadge = null;
            } else {
                LinearLayout top = new LinearLayout(ctx);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);
                top.addView(label(ctx, "Скорость", 20, MUTED, false),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                gearBadge = label(ctx, "—", 20, ACCENT, true);
                top.addView(gearBadge);
                card.addView(top, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                LinearLayout center = new LinearLayout(ctx);
                center.setOrientation(LinearLayout.VERTICAL);
                center.setGravity(Gravity.CENTER);
                valueText = label(ctx, "--", sx >= 3 ? 88 : 68, TEXT, true);
                valueText.setIncludeFontPadding(false);
                unitText = label(ctx, "км/ч", 20, MUTED, false);
                center.addView(valueText);
                center.addView(unitText);
                card.addView(center, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            }
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            float spd = status.getFloat("speed", Float.NaN);
            if (Float.isNaN(spd) || spd < -1f) {
                valueText.setText("--");
                valueText.setTextColor(MUTED);
            } else {
                int kmh = Math.max(0, Math.round(spd));
                valueText.setText(String.valueOf(kmh));
                if (kmh >= 110) valueText.setTextColor(BAD);
                else if (kmh >= 80) valueText.setTextColor(ACCENT);
                else valueText.setTextColor(TEXT);
            }
            if (gearBadge != null) {
                int gear = status.getInt("gear", -1);
                String g = gear == 4 ? "P" : (gear == 8 ? "D" : (gear == 2 ? "R" : (gear == 1 ? "N" : "—")));
                gearBadge.setText(g);
                gearBadge.setTextColor("D".equals(g) ? GOOD : ("R".equals(g) ? BAD : MUTED));
            }
        }
    }

    // ---------------------------------------------------------------- clock

    private static final class ClockWidget implements WidgetHolder {
        private static final Locale RU = new Locale("ru");
        private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", RU);
        private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE, d MMMM", RU);
        final LinearLayout card;
        final TextView timeText, dateText;

        ClockWidget(Context ctx, int sx, int sy) {
            boolean flat = sy == 1;
            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(rounded(ctx, cardBg(), 18));
            card.setPadding(dp(ctx, 14), dp(ctx, flat ? 8 : 14), dp(ctx, 14), dp(ctx, flat ? 8 : 14));

            int timeSp = flat ? (sx >= 3 ? 42 : 30) : (sx >= 4 ? 76 : (sx >= 3 ? 62 : 40));
            timeText = label(ctx, "--:--:--", timeSp, TEXT, true);
            timeText.setGravity(Gravity.CENTER);
            timeText.setIncludeFontPadding(false);
            timeText.setSingleLine(true);
            card.addView(timeText);

            dateText = label(ctx, "", flat ? 16 : 22, MUTED, false);
            dateText.setGravity(Gravity.CENTER);
            dateText.setPadding(0, dp(ctx, flat ? 2 : 8), 0, 0);
            card.addView(dateText);
            updateNow();
        }

        private void updateNow() {
            Date now = new Date();
            timeText.setText(timeFmt.format(now));
            String d = dateFmt.format(now);
            if (d.length() > 1) {
                d = Character.toUpperCase(d.charAt(0)) + d.substring(1);
            }
            dateText.setText(d);
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            updateNow();
        }
    }

    // ---------------------------------------------------------------- helpers

    static int cardBg() {
        return wallpaperActive ? CARD_TRANSLUCENT : CARD;
    }

    static LinearLayout widgetCard(Context ctx, String title, String tag) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(ctx, cardBg(), 18));
        card.setPadding(dp(ctx, 18), dp(ctx, 14), dp(ctx, 18), dp(ctx, 14));

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label(ctx, title, 23, TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (tag != null) {
            header.addView(label(ctx, tag, 16, MUTED, false));
        }
        card.addView(header);
        return card;
    }

    static int dp(Context ctx, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                ctx.getResources().getDisplayMetrics()));
    }

    static TextView label(Context ctx, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static Button actionButton(Context ctx, String text, int bg, int fg, View.OnClickListener click) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        b.setTextColor(fg);
        b.setBackground(rounded(ctx, bg, 12));
        b.setPadding(dp(ctx, 18), 0, dp(ctx, 18), 0);
        b.setOnClickListener(click);
        return b;
    }

    static GradientDrawable rounded(Context ctx, int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }
}

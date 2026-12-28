package com.geely.assist.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.geely.assist.app.VectorIcons.Icon;
import com.geely.assist.app.VectorIcons.IconView;
import com.geely.assist.core.DashboardGrid.Placed;
import com.geely.assist.core.StatusFormat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Modular widget catalog and renderers for the 10x5 car dashboard.
 * All colors, typography weights, and vector icon stroke widths come from {@link AppTheme}.
 */
final class DashboardWidgets {

    interface WidgetHolder {
        View root();
        void bind(Bundle status, Bundle seat);
    }

    interface Callbacks {
        void onApplySeat(String seat, int level);
        void onOpenSettings();
        void onToggleHvac(String which, boolean on);
        void onToggleWheelHeat(int level);
        void onSetDriveMode(int mode);
        void onSetRegenMode(int level);
        void onSetFanDirection(int mask);
        void onOpenCarPlay();
        void onStartVoice();
        void onOpenTrunk(String which);
        void onToggleWiperService(boolean on);
        void onMediaCmd(String cmd);
        void onOpenMediaSource();
        void onResetTrip();
        void onOpenWifi();
        void onToggleOverlayTop(boolean on);
        void onOpenStockHome();
        void onOpenApps();
    }

    static final class WidgetDef {
        final String id;
        final String title;
        final String desc;
        final String category;
        final Icon icon;
        final int defaultSpanX;
        final int defaultSpanY;
        final int minSpanX;
        final int minSpanY;
        final int[][] sizes;

        WidgetDef(String id, String title, String desc, String category, Icon icon, int defaultSpanX, int defaultSpanY,
                  int minSpanX, int minSpanY, int[][] sizes) {
            this.id = id;
            this.title = title;
            this.desc = desc;
            this.category = category;
            this.icon = icon;
            this.defaultSpanX = defaultSpanX;
            this.defaultSpanY = defaultSpanY;
            this.minSpanX = minSpanX;
            this.minSpanY = minSpanY;
            this.sizes = sizes;
        }
    }

    private static final int[][] CARD_SIZES = {{2, 2}, {3, 2}, {4, 2}, {5, 2}, {4, 3}};
    private static final int[][] TILE_SIZES = {{1, 1}, {2, 1}, {2, 2}};
    private static final int[][] SPEED_SIZES = {{2, 1}, {2, 2}, {3, 2}, {4, 2}};
    private static final int[][] CLOCK_SIZES = {{2, 1}, {3, 1}, {2, 2}, {3, 2}, {4, 2}};
    private static final int[][] MODE_SIZES = {{1, 1}, {2, 1}, {3, 1}, {4, 1}, {2, 2}, {3, 2}, {4, 2}};
    private static final int[][] AIRFLOW_SIZES = {{1, 1}, {2, 1}, {3, 1}, {4, 1}, {5, 1}, {3, 2}, {4, 2}, {5, 2}};
    private static final int[][] MEDIA_SIZES = {{2, 1}, {3, 1}, {4, 1}, {2, 2}, {3, 2}, {4, 2}, {5, 2}};

    static final String CAT_SENSORS = "Показания и датчики";
    static final String CAT_CLIMATE = "Обогревы и климат";
    static final String CAT_VEHICLE = "Управление автомобилем";
    static final String CAT_MEDIA   = "Мультимедиа и голос";
    static final String CAT_SYSTEM  = "Система и навигация";

    static final String[] CATEGORIES = {
            CAT_SENSORS, CAT_CLIMATE, CAT_VEHICLE, CAT_MEDIA, CAT_SYSTEM
    };

    static final WidgetDef[] CATALOG = {
            // Показания и датчики
            new WidgetDef("car_status", "Заряд", "Заряд батареи и реальный прогноз пробега", CAT_SENSORS, Icon.BATTERY, 4, 2, 2, 2, CARD_SIZES),
            new WidgetDef("trip", "Суточный пробег", "Пробег и расход за сутки с кнопкой сброса", CAT_SENSORS, Icon.TRIP, 3, 2, 2, 1, SPEED_SIZES),
            new WidgetDef("speed", "Скорость", "Текущая скорость автомобиля (км/ч)", CAT_SENSORS, Icon.SPEED, 2, 2, 2, 1, SPEED_SIZES),
            new WidgetDef("clock", "Часы", "Текущее время, день недели и дата", CAT_SENSORS, Icon.CLOCK, 3, 2, 2, 1, CLOCK_SIZES),
            // Обогревы и климат
            new WidgetDef("seat_heat", "Подогрев сидений", "Подогрев сидений: уровни 0..3", CAT_CLIMATE, Icon.SEAT_HEAT, 4, 2, 2, 2, CARD_SIZES),
            new WidgetDef("wheel_heat", "Руль", "Обогрев руля", CAT_CLIMATE, Icon.WHEEL_HEAT, 2, 1, 1, 1, TILE_SIZES),
            new WidgetDef("hvac_front_heat", "Обогрев лоб.", "Электроподогрев переднего стекла", CAT_CLIMATE, Icon.FRONT_HEAT, 2, 1, 1, 1, TILE_SIZES),
            new WidgetDef("hvac_defrost", "Лобовое", "Максимальный обдув переднего стекла", CAT_CLIMATE, Icon.FRONT_DEFROST, 2, 1, 1, 1, TILE_SIZES),
            new WidgetDef("hvac_rear_defrost", "Заднее", "Обогрев заднего стекла", CAT_CLIMATE, Icon.REAR_DEFROST, 2, 1, 1, 1, TILE_SIZES),
            new WidgetDef("hvac_power", "Обдув", "Включение и выключение климата", CAT_CLIMATE, Icon.FAN, 2, 1, 1, 1, TILE_SIZES),
            new WidgetDef("hvac_airflow", "Поток воздуха", "Направление обдува: лицо, ноги, стекло", CAT_CLIMATE, Icon.AIR_FACE_FEET, 4, 1, 1, 1, AIRFLOW_SIZES),
            new WidgetDef("hvac_ac", "A/C", "Включение и выключение кондиционера", CAT_CLIMATE, Icon.AC, 2, 1, 1, 1, TILE_SIZES),
            // Управление автомобилем
            new WidgetDef("drive_mode", "Режим езды", "ECO, Комфорт или Спорт", CAT_VEHICLE, Icon.DRIVE_SPORT, 3, 1, 1, 1, MODE_SIZES),
            new WidgetDef("regen_mode", "Рекуперация", "Слабая, средняя или сильная рекуперация", CAT_VEHICLE, Icon.REGEN, 3, 1, 1, 1, MODE_SIZES),
            new WidgetDef("trunk_front", "Перед. багажник", "Открыть передний багажник (в паркинге)", CAT_VEHICLE, Icon.TRUNK_FRONT, 2, 1, 1, 1, TILE_SIZES),
            new WidgetDef("trunk_rear", "Задн. багажник", "Открыть задний багажник (в паркинге)", CAT_VEHICLE, Icon.TRUNK_REAR, 2, 1, 1, 1, TILE_SIZES),
            new WidgetDef("wiper_service", "Дворники", "Сервисный режим стеклоочистителей (в паркинге)", CAT_VEHICLE, Icon.WIPER, 2, 1, 1, 1, TILE_SIZES),
            new WidgetDef("door_lock", "Замок", "Статус замков дверей (только чтение)", CAT_VEHICLE, Icon.LOCK_CLOSED, 2, 1, 1, 1, TILE_SIZES),
            // Мультимедиа и голос
            new WidgetDef("media", "Музыка", "Обложка, трек и управление воспроизведением", CAT_MEDIA, Icon.MUSIC, 3, 2, 2, 1, MEDIA_SIZES),
            new WidgetDef("carplay", "CarPlay", "Быстрый переход в Apple CarPlay", CAT_MEDIA, Icon.CARPLAY, 2, 1, 1, 1, TILE_SIZES),
            new WidgetDef("voice", "Голос", "Голосовое управление (офлайн Vosk)", CAT_MEDIA, Icon.MIC, 1, 1, 1, 1, TILE_SIZES),
            // Система и навигация
            new WidgetDef("apps", "Приложения", "Все приложения ГУ и файловый менеджер", CAT_SYSTEM, Icon.APPS, 1, 1, 1, 1, TILE_SIZES),
            new WidgetDef("settings", "Настройки", "Открыть настройки (нельзя удалить)", CAT_SYSTEM, Icon.SETTINGS, 1, 1, 1, 1, TILE_SIZES),
            new WidgetDef("stock_home", "Экран Geely", "Перейти на штатный экран Geely", CAT_SYSTEM, Icon.HOME, 1, 1, 1, 1, TILE_SIZES)
    };

    static boolean isProtectedWidget(String id) {
        return "settings".equals(id);
    }

    private DashboardWidgets() { }

    static WidgetDef findDef(String id) {
        for (WidgetDef d : CATALOG) {
            if (d.id.equals(id)) return d;
        }
        return null;
    }

    static WidgetHolder create(Context ctx, Placed p, Callbacks cb) {
        if ("settings".equals(p.id)) return new IconActionWidget(ctx, p, Icon.SETTINGS, "Настройки", cb::onOpenSettings);
        if ("apps".equals(p.id)) return new IconActionWidget(ctx, p, Icon.APPS, "Приложения", cb::onOpenApps);
        if ("stock_home".equals(p.id)) return new IconActionWidget(ctx, p, Icon.HOME, "Geely", cb::onOpenStockHome);
        if ("car_status".equals(p.id)) return new CarStatusWidget(ctx, p.spanX, p.spanY);
        if ("trip".equals(p.id)) return new TripWidget(ctx, p.spanX, p.spanY, cb);
        if ("speed".equals(p.id)) return new SpeedWidget(ctx, p.spanX, p.spanY);
        if ("clock".equals(p.id)) return new ClockWidget(ctx, p.spanX, p.spanY);
        if ("seat_heat".equals(p.id)) return new SeatHeatWidget(ctx, p.spanX, p.spanY, cb);
        if ("hvac_power".equals(p.id)) return new HvacToggleWidget(ctx, p, "power", Icon.FAN, "Обдув", AppTheme.goodBg, AppTheme.cardBorder, AppTheme.good, cb);
        if ("hvac_airflow".equals(p.id)) return new AirflowWidget(ctx, p, cb);
        if ("hvac_ac".equals(p.id)) return new HvacToggleWidget(ctx, p, "ac", Icon.AC, "A/C", AppTheme.coolBg, AppTheme.cardBorder, AppTheme.cool, cb);
        if ("hvac_defrost".equals(p.id)) return new HvacToggleWidget(ctx, p, "defrost", Icon.FRONT_DEFROST, "Лобовое", AppTheme.heatActiveBg, AppTheme.heatActiveBorder, AppTheme.warm, cb);
        if ("hvac_rear_defrost".equals(p.id)) return new HvacToggleWidget(ctx, p, "rear_defrost", Icon.REAR_DEFROST, "Заднее", AppTheme.heatActiveBg, AppTheme.heatActiveBorder, AppTheme.warm, cb);
        if ("hvac_front_heat".equals(p.id)) return new HvacToggleWidget(ctx, p, "front_heat", Icon.FRONT_HEAT, "Обогрев лоб.", AppTheme.heatActiveBg, AppTheme.heatActiveBorder, AppTheme.warm, cb);
        if ("wheel_heat".equals(p.id)) return new WheelHeatWidget(ctx, p, cb);
        if ("drive_mode".equals(p.id)) return new DriveModeWidget(ctx, p, cb);
        if ("regen_mode".equals(p.id)) return new RegenModeWidget(ctx, p, cb);
        if ("carplay".equals(p.id)) return new CarPlayWidget(ctx, p, cb);
        if ("media".equals(p.id)) return new MediaWidget(ctx, p, cb);
        if ("voice".equals(p.id)) return new IconActionWidget(ctx, p, Icon.MIC, "Голос", cb::onStartVoice);
        if ("trunk_front".equals(p.id)) return new TrunkWidget(ctx, p, "front", Icon.TRUNK_FRONT, "Передний", cb);
        if ("trunk_rear".equals(p.id)) return new TrunkWidget(ctx, p, "rear", Icon.TRUNK_REAR, "Багажник", cb);
        if ("wiper_service".equals(p.id)) return new WiperServiceWidget(ctx, p, cb);
        if ("door_lock".equals(p.id)) return new DoorLockWidget(ctx, p);
        return null;
    }

    // ---------------------------------------------------------------- lightweight icon action tile (Settings / Geely Home)

    private static final class IconActionWidget implements WidgetHolder {
        final LinearLayout card;
        final IconView iconView;
        final TextView titleView;

        IconActionWidget(Context ctx, Placed p, Icon icon, String caption, Runnable onClick) {
            boolean big = p.spanY >= 2;
            boolean showLbl = AppTheme.showTileLabels;

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8));

            int iconSizeDp = big ? (showLbl ? 82 : 104) : (showLbl ? 48 : 64);
            iconView = new IconView(ctx, icon, AppTheme.text);
            card.addView(iconView, new LinearLayout.LayoutParams(dp(ctx, iconSizeDp), dp(ctx, iconSizeDp)));

            if (showLbl) {
                titleView = label(ctx, caption, big ? 20 : 16, AppTheme.text, true);
                titleView.setGravity(Gravity.CENTER);
                titleView.setPadding(0, dp(ctx, 4), 0, 0);
                card.addView(titleView);
            } else {
                titleView = null;
            }
            card.setOnClickListener(v -> onClick.run());
        }

        @Override public View root() { return card; }
        @Override public void bind(Bundle status, Bundle seat) { }
    }

    // ---------------------------------------------------------------- charge & learned range

    private static final class CarStatusWidget implements WidgetHolder {
        final LinearLayout card;
        final TextView titleBadge, socText, rangeText, consText, learnText;
        final View barFill;

        CarStatusWidget(Context ctx, int sx, int sy) {
            boolean compact = sx <= 2;
            boolean transparent = AppTheme.chargeTransparent;
            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(transparent ? null : cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 18), dp(ctx, 14), dp(ctx, 18), dp(ctx, 14));

            // Header row: battery icon + "Заряд" + charging badge
            LinearLayout hdr = new LinearLayout(ctx);
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);
            IconView bIcon = new IconView(ctx, Icon.BATTERY, AppTheme.good);
            LinearLayout.LayoutParams bip = new LinearLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24));
            bip.rightMargin = dp(ctx, 8);
            hdr.addView(bIcon, bip);
            TextView hdrLbl = label(ctx, "Заряд", 19, transparent ? AppTheme.text : AppTheme.muted, true);
            hdr.addView(hdrLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            titleBadge = label(ctx, "", 16, AppTheme.good, true);
            hdr.addView(titleBadge);
            card.addView(hdr);

            // Big metrics row: SoC % + real learned remaining range (km)
            LinearLayout bigRow = new LinearLayout(ctx);
            bigRow.setOrientation(compact ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            bigRow.setGravity(compact ? Gravity.LEFT : Gravity.BOTTOM);
            bigRow.setPadding(0, dp(ctx, 6), 0, dp(ctx, 8));

            socText = label(ctx, "--%", compact ? 42 : 58, AppTheme.text, true);
            socText.setIncludeFontPadding(false);
            rangeText = label(ctx, "~-- км", compact ? 26 : 38, AppTheme.accent, true);
            rangeText.setIncludeFontPadding(false);

            if (compact) {
                bigRow.addView(socText);
                rangeText.setPadding(0, dp(ctx, 4), 0, 0);
                bigRow.addView(rangeText);
            } else {
                bigRow.addView(socText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                bigRow.addView(rangeText);
            }
            card.addView(bigRow);

            // Battery progress bar
            FrameLayout barBg = new FrameLayout(ctx);
            barBg.setBackground(rounded(ctx, transparent ? 0x44000000 : AppTheme.subcard, 8));
            barFill = new View(ctx);
            barFill.setBackground(rounded(ctx, AppTheme.good, 8));
            barBg.addView(barFill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 13));
            bp.bottomMargin = dp(ctx, 10);
            card.addView(barBg, bp);

            // Bottom telemetry: real consumption + learning progress
            LinearLayout footer = new LinearLayout(ctx);
            footer.setOrientation(compact ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            int fSp = compact ? 14 : 17;
            consText = label(ctx, "Расход: -- кВт·ч/100 км", fSp, transparent ? AppTheme.text : AppTheme.muted, false);
            learnText = label(ctx, "", fSp, transparent ? AppTheme.text : AppTheme.muted, false);
            if (transparent) {
                applyFloatingShadow(ctx, hdrLbl, titleBadge, socText, rangeText, consText, learnText);
            }
            if (compact) {
                footer.addView(consText);
                footer.addView(learnText);
            } else {
                footer.addView(consText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                footer.addView(learnText);
            }
            card.addView(footer);
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            float socRaw = status.getFloat("soc", Float.NaN);
            Float soc = Float.isNaN(socRaw) ? null : socRaw;
            boolean charging = status.getBoolean("charging", false);
            float chgKw = status.getFloat("charge_kw", Float.NaN);
            socText.setText(StatusFormat.percentText(soc));
            boolean low = StatusFormat.isLow(soc);
            socText.setTextColor(low ? AppTheme.bad : AppTheme.text);
            String kwhStr = soc != null ? String.format(Locale.US, "%.1f %s", (soc / 100f) * 39.4f, Strings.tr("кВт·ч")) : "";
            if (charging && !Float.isNaN(chgKw) && chgKw >= 0.1f) {
                titleBadge.setText((kwhStr.isEmpty() ? "" : (kwhStr + "  ·  "))
                        + String.format(Locale.US, "⚡ %.1f кВт", chgKw));
                titleBadge.setTextColor(AppTheme.good);
            } else if (charging) {
                titleBadge.setText((kwhStr.isEmpty() ? "" : (kwhStr + "  ·  ")) + Strings.tr("⚡ Зарядка"));
                titleBadge.setTextColor(AppTheme.good);
            } else {
                titleBadge.setText(kwhStr);
                titleBadge.setTextColor(AppTheme.muted);
            }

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
            int barCol = low ? AppTheme.bad : ((soc != null && soc < 35f) ? AppTheme.warm : AppTheme.good);
            barFill.setBackground(rounded(ctx, barCol, 8));

            float rangeKm = status.getFloat("range_km", Float.NaN);
            float cons = status.getFloat("range_cons", Float.NaN);
            float winKm = status.getFloat("range_win_km", 0f);
            float weight = status.getFloat("range_weight", 0f);

            if (!Float.isNaN(rangeKm) && rangeKm >= 0f) {
                rangeText.setText(Strings.tr("~" + Math.round(rangeKm) + " км"));
                rangeText.setTextColor(low ? AppTheme.bad : AppTheme.accent);
            } else {
                rangeText.setText(Strings.tr("~-- км"));
                rangeText.setTextColor(AppTheme.muted);
            }
            if (!Float.isNaN(cons) && cons > 0f) {
                consText.setText(String.format(Locale.US, "%.1f %s", cons, Strings.tr("кВт·ч/100 км")));
            } else {
                consText.setText(Strings.tr("Расход: --"));
            }
            if (weight >= 0.95f) {
                learnText.setText(Strings.tr(String.format(Locale.US, "По поездкам (%.0f км)", winKm)));
            } else if (winKm >= 2f) {
                learnText.setText(Strings.trainingLabel((int) Math.round(winKm)));
            } else {
                learnText.setText(Strings.tr("По погоде и климату"));
            }
        }
    }

    // ---------------------------------------------------------------- seat heat

    private static final class SeatHeatWidget implements WidgetHolder {
        final LinearLayout card;
        final SeatRow driver, passenger;

        SeatHeatWidget(Context ctx, int sx, int sy, Callbacks cb) {
            boolean sideBySide = sx >= 4;
            card = widgetCard(ctx, "Подогрев сидений", null);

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
                root.setBackground(rounded(ctx, AppTheme.subcard, 14));
                root.setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8));

                LinearLayout top = new LinearLayout(ctx);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);
                top.addView(label(ctx, title, compact ? 18 : 22, AppTheme.text, true),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                state = label(ctx, "", compact ? 14 : 17, AppTheme.muted, false);
                top.addView(state);
                root.addView(top);

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                String[] labels = {"0", "1", "2", "3"};
                for (int i = 0; i < 4; i++) {
                    final int lvl = i;
                    Button b = actionButton(ctx, labels[i], AppTheme.button, AppTheme.text, v -> cb.onApplySeat(key, lvl));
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
                state.setText(Strings.levelLabel(heat));
                state.setTextColor(heat > 0 ? AppTheme.warm : AppTheme.muted);
                for (int i = 0; i < 4; i++) {
                    boolean active = (heat == i);
                    int bg = active ? (i == 0 ? AppTheme.button : AppTheme.heatActiveBg) : AppTheme.card;
                    int fg = active && i > 0 ? AppTheme.warm : (active ? AppTheme.text : AppTheme.muted);
                    btns[i].setBackground(active && i > 0
                            ? AppTheme.cardDrawable(ctx, bg, AppTheme.heatActiveBorder, 10)
                            : rounded(ctx, bg, 10));
                    btns[i].setTextColor(fg);
                }
            }
        }
    }

    // ---------------------------------------------------------------- HVAC icon toggle tile

    private static final class HvacToggleWidget implements WidgetHolder {
        final String which;
        final int activeBg, activeBorder, activeTint;
        final LinearLayout card;
        final IconView iconView;
        final TextView titleView;
        final TextView badgeView;
        boolean currentOn;

        HvacToggleWidget(Context ctx, Placed p, String which, Icon icon, String caption,
                         int activeBg, int activeBorder, int activeTint, Callbacks cb) {
            this.which = which;
            this.activeBg = activeBg;
            this.activeBorder = activeBorder;
            this.activeTint = activeTint;

            boolean big = p.spanY >= 2;
            boolean showLbl = AppTheme.showTileLabels;

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));

            int iconSizeDp = big ? (showLbl ? 86 : 112) : (showLbl ? 52 : 70);
            iconView = new IconView(ctx, icon, AppTheme.text);
            card.addView(iconView, new LinearLayout.LayoutParams(dp(ctx, iconSizeDp), dp(ctx, iconSizeDp)));

            if (showLbl) {
                titleView = label(ctx, caption, big ? 22 : 17, AppTheme.text, true);
                titleView.setGravity(Gravity.CENTER);
                titleView.setPadding(0, dp(ctx, 6), 0, 0);
                card.addView(titleView);
            } else {
                titleView = null;
            }

            if ("power".equals(which) && !showLbl) {
                badgeView = label(ctx, "", 16, activeTint, true);
                badgeView.setGravity(Gravity.CENTER);
                card.addView(badgeView);
            } else {
                badgeView = null;
            }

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
            card.setBackground(currentOn
                    ? AppTheme.cardDrawable(ctx, activeBg, activeBorder, 18)
                    : cardBg(ctx, AppTheme.cardSurface()));
            iconView.setTint(currentOn ? activeTint : AppTheme.text);
            if (titleView != null) {
                titleView.setTextColor(currentOn ? activeTint : AppTheme.text);
            }
            if (badgeView != null) {
                int fan = status.getInt("fan", -1);
                badgeView.setText(currentOn && fan > 0 ? String.valueOf(fan) : "");
                badgeView.setVisibility(currentOn && fan > 0 ? View.VISIBLE : View.GONE);
            }
        }
    }

    // ---------------------------------------------------------------- steering wheel heat

    private static final class WheelHeatWidget implements WidgetHolder {
        final LinearLayout card;
        final IconView iconView;
        final TextView titleView;
        boolean currentOn;

        WheelHeatWidget(Context ctx, Placed p, Callbacks cb) {
            boolean big = p.spanY >= 2;
            boolean showLbl = AppTheme.showTileLabels;

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));

            int iconSizeDp = big ? (showLbl ? 86 : 112) : (showLbl ? 52 : 70);
            iconView = new IconView(ctx, Icon.WHEEL_HEAT, AppTheme.text);
            card.addView(iconView, new LinearLayout.LayoutParams(dp(ctx, iconSizeDp), dp(ctx, iconSizeDp)));

            if (showLbl) {
                titleView = label(ctx, "Руль", big ? 22 : 17, AppTheme.text, true);
                titleView.setGravity(Gravity.CENTER);
                titleView.setPadding(0, dp(ctx, 6), 0, 0);
                card.addView(titleView);
            } else {
                titleView = null;
            }

            card.setOnClickListener(v -> cb.onToggleWheelHeat(currentOn ? 0 : 1));
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            int val = status.getInt("wheel_heat", -1);
            if (val <= 0 && status.getInt("ac_swheat", -1) > 0) val = status.getInt("ac_swheat");
            currentOn = val > 0;
            card.setBackground(currentOn
                    ? AppTheme.cardDrawable(ctx, AppTheme.heatActiveBg, AppTheme.heatActiveBorder, 18)
                    : cardBg(ctx, AppTheme.cardSurface()));
            iconView.setTint(currentOn ? AppTheme.warm : AppTheme.text);
            if (titleView != null) {
                titleView.setTextColor(currentOn ? AppTheme.warm : AppTheme.text);
            }
        }
    }

    // ---------------------------------------------------------------- drive mode (ECO / Comfort / Sport)

    private static final class DriveModeWidget implements WidgetHolder {
        private static final Icon[] ICONS = { Icon.DRIVE_ECO, Icon.DRIVE_COMFORT, Icon.DRIVE_SPORT };
        private static final String[] NAMES = { "ECO", "Комфорт", "Спорт" };
        private static final String[] SHORT_NAMES = { "ECO", "Комф.", "Спорт" };
        private static final int[] COLORS = { 0xFF16A34A, AppTheme.GEELY_BLUE, 0xFFE5482B };
        private static final int[] TINTS = { 0xFF4ADE80, 0xFF38BDF8, 0xFFFF6B4A };

        final LinearLayout card;
        final boolean compact;
        final IconView compactIcon;
        final TextView compactLabel;
        final LinearLayout[] segs = new LinearLayout[3];
        final IconView[] segIcons = new IconView[3];
        final TextView[] segLabels = new TextView[3];
        int currentMode = -1;

        DriveModeWidget(Context ctx, Placed p, Callbacks cb) {
            compact = (p.spanX <= 2 && p.spanY == 1);
            boolean tall = p.spanY >= 2;
            boolean showLbl = AppTheme.showTileLabels;

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8));

            if (compact) {
                compactIcon = new IconView(ctx, Icon.DRIVE_COMFORT, AppTheme.muted);
                int iconDp = (showLbl || p.spanX >= 2) ? 50 : 66;
                card.addView(compactIcon, new LinearLayout.LayoutParams(dp(ctx, iconDp), dp(ctx, iconDp)));
                if (showLbl || p.spanX >= 2) {
                    compactLabel = label(ctx, "Режим", 16, AppTheme.text, true);
                    compactLabel.setGravity(Gravity.CENTER);
                    compactLabel.setPadding(0, dp(ctx, 4), 0, 0);
                    card.addView(compactLabel);
                } else {
                    compactLabel = null;
                }
                card.setOnClickListener(v -> {
                    int next = (currentMode < 0) ? 0 : ((currentMode + 1) % 3);
                    cb.onSetDriveMode(next);
                });
            } else {
                compactIcon = null;
                compactLabel = null;
                if (tall) {
                    TextView hdr = label(ctx, "Режим езды", 19, AppTheme.muted, true);
                    hdr.setPadding(dp(ctx, 4), 0, 0, dp(ctx, 8));
                    card.addView(hdr, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                boolean vertical = (p.spanX <= 2);
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);

                boolean useShort = (!vertical && p.spanX == 3);
                boolean showSegText = (showLbl || tall || p.spanX >= 3);
                int iconDp = tall ? (vertical ? 30 : 48) : (p.spanX >= 4 ? 38 : 34);

                for (int i = 0; i < 3; i++) {
                    final int mode = i;
                    LinearLayout seg = new LinearLayout(ctx);
                    seg.setOrientation(vertical ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
                    seg.setGravity(Gravity.CENTER);
                    seg.setBackground(rounded(ctx, AppTheme.subcard, 12));
                    seg.setPadding(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6));

                    IconView iv = new IconView(ctx, ICONS[i], AppTheme.muted);
                    seg.addView(iv, new LinearLayout.LayoutParams(dp(ctx, iconDp), dp(ctx, iconDp)));
                    segIcons[i] = iv;

                    if (showSegText) {
                        TextView tv = label(ctx, useShort ? SHORT_NAMES[i] : NAMES[i],
                                tall ? 18 : 14, AppTheme.muted, true);
                        tv.setGravity(Gravity.CENTER);
                        tv.setSingleLine(true);
                        if (vertical) tv.setPadding(dp(ctx, 10), 0, 0, 0);
                        else tv.setPadding(0, dp(ctx, 4), 0, 0);
                        seg.addView(tv);
                        segLabels[i] = tv;
                    }
                    seg.setOnClickListener(v -> cb.onSetDriveMode(mode));
                    segs[i] = seg;

                    LinearLayout.LayoutParams slp = vertical
                            ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                            : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    if (i > 0) {
                        if (vertical) slp.topMargin = dp(ctx, 6);
                        else slp.leftMargin = dp(ctx, 6);
                    }
                    row.addView(seg, slp);
                }
                card.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            }
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            currentMode = status.getInt("drive_mode", -1);
            if (compact) {
                int idx = (currentMode >= 0 && currentMode <= 2) ? currentMode : 1;
                boolean known = (currentMode >= 0 && currentMode <= 2);
                compactIcon.setIcon(ICONS[idx]);
                compactIcon.setTint(known ? TINTS[idx] : AppTheme.muted);
                if (compactLabel != null) {
                    compactLabel.setText(Strings.tr(known ? NAMES[idx] : "Режим"));
                    compactLabel.setTextColor(known ? TINTS[idx] : AppTheme.muted);
                }
                card.setBackground(known
                        ? AppTheme.cardDrawable(ctx, AppTheme.heatActiveBg, TINTS[idx] & 0x99FFFFFF | 0x88000000, 18)
                        : cardBg(ctx, AppTheme.cardSurface()));
                return;
            }
            for (int i = 0; i < 3; i++) {
                boolean active = (currentMode == i);
                segs[i].setBackground(rounded(ctx, active ? COLORS[i] : AppTheme.subcard, 12));
                segIcons[i].setTint(active ? android.graphics.Color.WHITE : AppTheme.muted);
                if (segLabels[i] != null) {
                    segLabels[i].setTextColor(active ? android.graphics.Color.WHITE : AppTheme.muted);
                }
            }
        }
    }

    // ---------------------------------------------------------------- energy regeneration (Low / Mid / High)

    private static final class RegenModeWidget implements WidgetHolder {
        private static final String[] NAMES = { "Слабая", "Средняя", "Сильная" };
        private static final String[] SHORT_NAMES = { "Слаб.", "Сред.", "Сильн." };

        final LinearLayout card;
        final boolean compact;
        final IconView compactIcon;
        final TextView compactLabel;
        final View[] compactBars = new View[3];
        final LinearLayout[] segs = new LinearLayout[3];
        final TextView[] segLabels = new TextView[3];
        final View[][] segBars = new View[3][3];
        int currentLevel = -1;

        RegenModeWidget(Context ctx, Placed p, Callbacks cb) {
            compact = (p.spanX <= 2 && p.spanY == 1);
            boolean tall = p.spanY >= 2;

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8));

            if (compact) {
                compactIcon = new IconView(ctx, Icon.REGEN, AppTheme.accent);
                card.addView(compactIcon, new LinearLayout.LayoutParams(dp(ctx, 46), dp(ctx, 46)));

                LinearLayout bars = new LinearLayout(ctx);
                bars.setOrientation(LinearLayout.HORIZONTAL);
                bars.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                blp.topMargin = dp(ctx, 6);
                for (int i = 0; i < 3; i++) {
                    View bar = new View(ctx);
                    bar.setBackground(rounded(ctx, AppTheme.muted, 3));
                    compactBars[i] = bar;
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(ctx, 14), dp(ctx, 5));
                    if (i > 0) lp.leftMargin = dp(ctx, 4);
                    bars.addView(bar, lp);
                }
                card.addView(bars, blp);

                if (AppTheme.showTileLabels || p.spanX >= 2) {
                    compactLabel = label(ctx, "Рекуп.", 15, AppTheme.text, true);
                    compactLabel.setGravity(Gravity.CENTER);
                    compactLabel.setPadding(0, dp(ctx, 4), 0, 0);
                    card.addView(compactLabel);
                } else {
                    compactLabel = null;
                }
                card.setOnClickListener(v -> {
                    int next = (currentLevel < 0) ? 0 : ((currentLevel + 1) % 3);
                    cb.onSetRegenMode(next);
                });
            } else {
                compactIcon = null;
                compactLabel = null;
                if (tall) {
                    LinearLayout hdr = new LinearLayout(ctx);
                    hdr.setOrientation(LinearLayout.HORIZONTAL);
                    hdr.setGravity(Gravity.CENTER_VERTICAL);
                    hdr.setPadding(dp(ctx, 4), 0, 0, dp(ctx, 8));
                    IconView hi = new IconView(ctx, Icon.REGEN, AppTheme.accent);
                    LinearLayout.LayoutParams hip = new LinearLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24));
                    hip.rightMargin = dp(ctx, 8);
                    hdr.addView(hi, hip);
                    hdr.addView(label(ctx, "Рекуперация", 19, AppTheme.muted, true));
                    card.addView(hdr, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                boolean vertical = (p.spanX <= 2);
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);

                boolean useShort = (!vertical && p.spanX == 3);
                for (int i = 0; i < 3; i++) {
                    final int lvl = i;
                    LinearLayout seg = new LinearLayout(ctx);
                    seg.setOrientation(vertical ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
                    seg.setGravity(Gravity.CENTER);
                    seg.setBackground(rounded(ctx, AppTheme.subcard, 12));
                    seg.setPadding(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6));

                    // Strength bars (1, 2, or 3 stepped bars)
                    LinearLayout bars = new LinearLayout(ctx);
                    bars.setOrientation(LinearLayout.HORIZONTAL);
                    bars.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                    for (int b = 0; b < 3; b++) {
                        View bv = new View(ctx);
                        bv.setBackground(rounded(ctx, AppTheme.muted, 2));
                        segBars[i][b] = bv;
                        int bh = dp(ctx, 9 + b * 6);
                        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(ctx, 6), bh);
                        if (b > 0) bp.leftMargin = dp(ctx, 4);
                        bars.addView(bv, bp);
                    }
                    seg.addView(bars);

                    TextView tv = label(ctx, useShort ? SHORT_NAMES[i] : NAMES[i],
                            tall ? 17 : 14, AppTheme.muted, true);
                    tv.setGravity(Gravity.CENTER);
                    tv.setSingleLine(true);
                    if (vertical) tv.setPadding(dp(ctx, 10), 0, 0, 0);
                    else tv.setPadding(0, dp(ctx, 6), 0, 0);
                    seg.addView(tv);
                    segLabels[i] = tv;

                    seg.setOnClickListener(v -> cb.onSetRegenMode(lvl));
                    segs[i] = seg;

                    LinearLayout.LayoutParams slp = vertical
                            ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                            : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    if (i > 0) {
                        if (vertical) slp.topMargin = dp(ctx, 6);
                        else slp.leftMargin = dp(ctx, 6);
                    }
                    row.addView(seg, slp);
                }
                card.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            }
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            currentLevel = status.getInt("regen_mode", -1);
            if (compact) {
                boolean known = (currentLevel >= 0 && currentLevel <= 2);
                compactIcon.setTint(known ? AppTheme.accent : AppTheme.muted);
                for (int i = 0; i < 3; i++) {
                    boolean lit = known && (i <= currentLevel);
                    compactBars[i].setBackground(rounded(ctx, lit ? AppTheme.accent : AppTheme.subcard, 3));
                }
                if (compactLabel != null) {
                    compactLabel.setText(Strings.tr(known ? NAMES[currentLevel] : "Рекуп."));
                    compactLabel.setTextColor(known ? AppTheme.accent : AppTheme.muted);
                }
                return;
            }
            for (int i = 0; i < 3; i++) {
                boolean active = (currentLevel == i);
                segs[i].setBackground(rounded(ctx, active ? AppTheme.GEELY_BLUE : AppTheme.subcard, 12));
                segLabels[i].setTextColor(active ? android.graphics.Color.WHITE : AppTheme.muted);
                for (int b = 0; b < 3; b++) {
                    boolean filled = (b <= i);
                    int barCol;
                    if (active) barCol = filled ? android.graphics.Color.WHITE : 0x55FFFFFF;
                    else barCol = filled ? AppTheme.muted : 0x33FFFFFF;
                    segBars[i][b].setBackground(rounded(ctx, barCol, 2));
                }
            }
        }
    }

    // ---------------------------------------------------------------- airflow direction (Face / Feet / Glass)

    private static final class AirflowWidget implements WidgetHolder {
        private static final int[] MASKS = { 1, 3, 2, 6, 4 };
        private static final Icon[] ICONS = {
                Icon.AIR_FACE, Icon.AIR_FACE_FEET, Icon.AIR_FEET, Icon.AIR_GLASS_FEET, Icon.AIR_GLASS
        };
        private static final String[] NAMES = { "Лицо", "Лицо+ноги", "Ноги", "Стекло+ноги", "Стекло" };
        private static final String[] SHORT_NAMES = { "Лицо", "Л+Н", "Ноги", "С+Н", "Стекло" };

        final LinearLayout card;
        final boolean compact;
        final IconView compactIcon;
        final TextView compactLabel;
        final LinearLayout[] segs = new LinearLayout[5];
        final IconView[] segIcons = new IconView[5];
        final TextView[] segLabels = new TextView[5];
        int currentMask = -1;

        AirflowWidget(Context ctx, Placed p, Callbacks cb) {
            compact = (p.spanX <= 2 && p.spanY == 1);
            boolean tall = p.spanY >= 2;
            boolean showLbl = AppTheme.showTileLabels;

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 8), dp(ctx, 8), dp(ctx, 8), dp(ctx, 8));

            if (compact) {
                compactIcon = new IconView(ctx, Icon.AIR_FACE, AppTheme.muted);
                int iconDp = (showLbl || p.spanX >= 2) ? 52 : 68;
                card.addView(compactIcon, new LinearLayout.LayoutParams(dp(ctx, iconDp), dp(ctx, iconDp)));
                if (showLbl || p.spanX >= 2) {
                    compactLabel = label(ctx, "Обдув", 15, AppTheme.text, true);
                    compactLabel.setGravity(Gravity.CENTER);
                    compactLabel.setPadding(0, dp(ctx, 4), 0, 0);
                    card.addView(compactLabel);
                } else {
                    compactLabel = null;
                }
                card.setOnClickListener(v -> {
                    int idx = indexOfMask(currentMask);
                    int nextIdx = (idx < 0) ? 0 : ((idx + 1) % MASKS.length);
                    cb.onSetFanDirection(MASKS[nextIdx]);
                });
            } else {
                compactIcon = null;
                compactLabel = null;
                if (tall) {
                    TextView hdr = label(ctx, "Направление обдува", 19, AppTheme.muted, true);
                    hdr.setPadding(dp(ctx, 4), 0, 0, dp(ctx, 8));
                    card.addView(hdr, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);

                boolean showSegText = (showLbl || tall);
                int iconDp = tall ? (p.spanX >= 5 ? 56 : 44) : (p.spanX >= 5 ? 46 : (p.spanX >= 4 ? 40 : 32));
                boolean useShort = (p.spanX <= 4);

                for (int i = 0; i < MASKS.length; i++) {
                    final int mask = MASKS[i];
                    LinearLayout seg = new LinearLayout(ctx);
                    seg.setOrientation(LinearLayout.VERTICAL);
                    seg.setGravity(Gravity.CENTER);
                    seg.setBackground(rounded(ctx, AppTheme.subcard, 12));
                    seg.setPadding(dp(ctx, 4), dp(ctx, 6), dp(ctx, 4), dp(ctx, 6));

                    IconView iv = new IconView(ctx, ICONS[i], AppTheme.muted);
                    seg.addView(iv, new LinearLayout.LayoutParams(dp(ctx, iconDp), dp(ctx, iconDp)));
                    segIcons[i] = iv;

                    if (showSegText) {
                        TextView tv = label(ctx, useShort ? SHORT_NAMES[i] : NAMES[i],
                                tall ? 14 : 12, AppTheme.muted, true);
                        tv.setGravity(Gravity.CENTER);
                        tv.setSingleLine(true);
                        tv.setPadding(0, dp(ctx, 4), 0, 0);
                        seg.addView(tv);
                        segLabels[i] = tv;
                    }
                    seg.setOnClickListener(v -> cb.onSetFanDirection(mask));
                    segs[i] = seg;

                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    if (i > 0) slp.leftMargin = dp(ctx, 5);
                    row.addView(seg, slp);
                }
                card.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            }
        }

        private static int indexOfMask(int mask) {
            for (int i = 0; i < MASKS.length; i++) {
                if (MASKS[i] == mask) return i;
            }
            return -1;
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            currentMask = status.getInt("fan_dir", -1);
            int activeIdx = indexOfMask(currentMask);
            if (compact) {
                int idx = activeIdx >= 0 ? activeIdx : 0;
                boolean known = activeIdx >= 0;
                compactIcon.setIcon(ICONS[idx]);
                compactIcon.setTint(known ? AppTheme.accent : AppTheme.muted);
                if (compactLabel != null) {
                    compactLabel.setText(Strings.tr(known ? NAMES[idx] : "Поток"));
                    compactLabel.setTextColor(known ? AppTheme.accent : AppTheme.muted);
                }
                return;
            }
            for (int i = 0; i < MASKS.length; i++) {
                boolean active = (i == activeIdx);
                segs[i].setBackground(rounded(ctx, active ? AppTheme.GEELY_BLUE : AppTheme.subcard, 12));
                segIcons[i].setTint(active ? android.graphics.Color.WHITE : AppTheme.muted);
                if (segLabels[i] != null) {
                    segLabels[i].setTextColor(active ? android.graphics.Color.WHITE : AppTheme.muted);
                }
            }
        }
    }

    // ---------------------------------------------------------------- CarPlay shortcut

    private static final class CarPlayWidget implements WidgetHolder {
        final LinearLayout card;
        final IconView iconView;
        final TextView titleView;

        CarPlayWidget(Context ctx, Placed p, Callbacks cb) {
            boolean big = p.spanY >= 2;
            boolean showLbl = AppTheme.showTileLabels;

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(cardBg(ctx, AppTheme.accentSoftBg));
            card.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));

            int iconSizeDp = big ? (showLbl ? 86 : 112) : (showLbl ? 52 : 70);
            iconView = new IconView(ctx, Icon.CARPLAY, AppTheme.accent);
            card.addView(iconView, new LinearLayout.LayoutParams(dp(ctx, iconSizeDp), dp(ctx, iconSizeDp)));

            if (showLbl) {
                titleView = label(ctx, "CarPlay", big ? 22 : 17, AppTheme.accent, true);
                titleView.setGravity(Gravity.CENTER);
                titleView.setPadding(0, dp(ctx, 6), 0, 0);
                card.addView(titleView);
            } else {
                titleView = null;
            }

            card.setOnClickListener(v -> cb.onOpenCarPlay());
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            boolean cp = status.getBoolean("carplay", false);
            card.setBackground(cardBg(ctx, cp ? AppTheme.goodBg : AppTheme.accentSoftBg));
            iconView.setTint(cp ? AppTheme.good : AppTheme.accent);
            if (titleView != null) {
                titleView.setTextColor(cp ? AppTheme.good : AppTheme.accent);
            }
        }
    }

    // ---------------------------------------------------------------- music / media player

    private static final class MediaWidget implements WidgetHolder {
        final LinearLayout card;
        final ImageView coverImg;
        final IconView fallbackIcon;
        final TextView titleTv, artistTv;
        final IconView playIcon;
        String lastArtSig = "";
        Bitmap artBmp;

        MediaWidget(Context ctx, Placed p, Callbacks cb) {
            boolean flat = (p.spanY == 1);

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, flat ? 10 : 14), dp(ctx, flat ? 8 : 12), dp(ctx, flat ? 10 : 14), dp(ctx, flat ? 8 : 12));

            // Top row: cover art + track info
            LinearLayout top = new LinearLayout(ctx);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            int artSize = dp(ctx, flat ? 48 : (p.spanX >= 4 ? 86 : 72));
            FrameLayout artBox = new FrameLayout(ctx);
            artBox.setBackground(rounded(ctx, AppTheme.subcard, 12));
            fallbackIcon = new IconView(ctx, Icon.MUSIC, AppTheme.muted);
            FrameLayout.LayoutParams fip = new FrameLayout.LayoutParams(artSize / 2, artSize / 2, Gravity.CENTER);
            artBox.addView(fallbackIcon, fip);
            coverImg = new ImageView(ctx);
            coverImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
            coverImg.setVisibility(View.GONE);
            artBox.addView(coverImg, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(artSize, artSize);
            abp.rightMargin = dp(ctx, 12);
            top.addView(artBox, abp);

            LinearLayout info = new LinearLayout(ctx);
            info.setOrientation(LinearLayout.VERTICAL);
            titleTv = label(ctx, "Нет воспроизведения", flat ? 16 : 22, AppTheme.text, true);
            titleTv.setSingleLine(true);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
            artistTv = label(ctx, "—", flat ? 13 : 17, AppTheme.muted, false);
            artistTv.setSingleLine(true);
            artistTv.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(titleTv);
            info.addView(artistTv);
            top.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            // iPhone-style circular audio source button (BT / USB / Radio)
            int srcSz = dp(ctx, flat ? 34 : 42);
            FrameLayout srcBtn = new FrameLayout(ctx);
            srcBtn.setBackground(rounded(ctx, AppTheme.subcard, 999));
            IconView srcIv = new IconView(ctx, Icon.AUDIO_SOURCE, AppTheme.accent);
            int srcIconSz = dp(ctx, flat ? 18 : 22);
            srcBtn.addView(srcIv, new FrameLayout.LayoutParams(srcIconSz, srcIconSz, Gravity.CENTER));
            srcBtn.setOnClickListener(v -> cb.onOpenMediaSource());
            LinearLayout.LayoutParams sbp = new LinearLayout.LayoutParams(srcSz, srcSz);
            sbp.leftMargin = dp(ctx, 8);
            top.addView(srcBtn, sbp);

            if (flat) {
                card.addView(top);
            } else {
                card.addView(top, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            }

            // Bottom row: clean monochrome vector controls (prev, play/pause, next)
            LinearLayout controls = new LinearLayout(ctx);
            controls.setOrientation(LinearLayout.HORIZONTAL);
            controls.setGravity(Gravity.CENTER);
            int btnH = dp(ctx, flat ? 38 : 52);
            int iconDp = flat ? 20 : 26;

            addMediaIconBtn(ctx, controls, Icon.MEDIA_PREV, iconDp, AppTheme.subcard, AppTheme.text, false,
                    v -> cb.onMediaCmd("prev"));
            playIcon = addMediaIconBtn(ctx, controls, Icon.MEDIA_PLAY, iconDp + 2, AppTheme.GEELY_BLUE,
                    android.graphics.Color.WHITE, true, v -> cb.onMediaCmd("play_pause"));
            addMediaIconBtn(ctx, controls, Icon.MEDIA_NEXT, iconDp, AppTheme.subcard, AppTheme.text, true,
                    v -> cb.onMediaCmd("next"));

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, btnH);
            clp.topMargin = dp(ctx, flat ? 6 : 10);
            card.addView(controls, clp);
        }

        private static IconView addMediaIconBtn(Context ctx, LinearLayout row, Icon icon, int iconDp,
                                                int bg, int fg, boolean leftGap, View.OnClickListener click) {
            FrameLayout box = new FrameLayout(ctx);
            box.setBackground(rounded(ctx, bg, 12));
            box.setOnClickListener(click);
            IconView iv = new IconView(ctx, icon, fg);
            box.addView(iv, new FrameLayout.LayoutParams(dp(ctx, iconDp), dp(ctx, iconDp), Gravity.CENTER));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (leftGap) lp.leftMargin = dp(ctx, 8);
            row.addView(box, lp);
            return iv;
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            boolean has = status.getBoolean("media_has_session", false);
            boolean playing = status.getBoolean("media_playing", false);
            String title = status.getString("media_title", "");
            String artist = status.getString("media_artist", "");

            titleTv.setText(!title.isEmpty() ? title : Strings.tr(has ? "Музыка" : "Нет воспроизведения"));
            artistTv.setText(!artist.isEmpty() ? artist : Strings.tr(playing ? "Воспроизведение" : "Пауза"));
            playIcon.setIcon(playing ? Icon.MEDIA_PAUSE : Icon.MEDIA_PLAY);

            byte[] art = status.getByteArray("media_art");
            String sig = title + "|" + artist + "|" + (art != null ? art.length : 0);
            if (!sig.equals(lastArtSig)) {
                lastArtSig = sig;
                if (artBmp != null && !artBmp.isRecycled()) {
                    coverImg.setImageDrawable(null);
                    artBmp.recycle();
                    artBmp = null;
                }
                if (art != null && art.length > 0) {
                    artBmp = BitmapFactory.decodeByteArray(art, 0, art.length);
                }
                if (artBmp != null) {
                    coverImg.setImageBitmap(artBmp);
                    coverImg.setVisibility(View.VISIBLE);
                    fallbackIcon.setVisibility(View.GONE);
                } else {
                    coverImg.setVisibility(View.GONE);
                    fallbackIcon.setVisibility(View.VISIBLE);
                }
            }
        }
    }

    // ---------------------------------------------------------------- trunk (front / rear)

    private static final class TrunkWidget implements WidgetHolder {
        final LinearLayout card;
        final IconView iconView;
        final TextView titleView;
        final String statusKey;

        TrunkWidget(Context ctx, Placed p, String which, Icon icon, String caption, Callbacks cb) {
            this.statusKey = "front".equals(which) ? "hood_open" : "trunk_open";
            boolean big = p.spanY >= 2;
            boolean showLbl = AppTheme.showTileLabels;

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));

            int iconSizeDp = big ? (showLbl ? 86 : 112) : (showLbl ? 52 : 70);
            iconView = new IconView(ctx, icon, AppTheme.text);
            card.addView(iconView, new LinearLayout.LayoutParams(dp(ctx, iconSizeDp), dp(ctx, iconSizeDp)));

            if (showLbl) {
                titleView = label(ctx, caption, big ? 21 : 16, AppTheme.text, true);
                titleView.setGravity(Gravity.CENTER);
                titleView.setPadding(0, dp(ctx, 6), 0, 0);
                card.addView(titleView);
            } else {
                titleView = null;
            }
            card.setOnClickListener(v -> cb.onOpenTrunk(which));
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            boolean open = status.getInt(statusKey, 0) == 1;
            card.setBackground(open
                    ? AppTheme.cardDrawable(ctx, AppTheme.heatActiveBg, AppTheme.heatActiveBorder, 18)
                    : cardBg(ctx, AppTheme.cardSurface()));
            iconView.setTint(open ? AppTheme.warm : AppTheme.text);
            if (titleView != null) {
                titleView.setTextColor(open ? AppTheme.warm : AppTheme.text);
            }
        }
    }

    // ---------------------------------------------------------------- wiper service mode (in Park)

    private static final class WiperServiceWidget implements WidgetHolder {
        final LinearLayout card;
        final IconView iconView;
        final TextView titleView;
        boolean active;

        WiperServiceWidget(Context ctx, Placed p, Callbacks cb) {
            boolean big = p.spanY >= 2;
            boolean showLbl = AppTheme.showTileLabels;

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));

            int iconSizeDp = big ? (showLbl ? 86 : 112) : (showLbl ? 52 : 70);
            iconView = new IconView(ctx, Icon.WIPER, AppTheme.text);
            card.addView(iconView, new LinearLayout.LayoutParams(dp(ctx, iconSizeDp), dp(ctx, iconSizeDp)));

            if (showLbl) {
                titleView = label(ctx, "Дворники", big ? 21 : 16, AppTheme.text, true);
                titleView.setGravity(Gravity.CENTER);
                titleView.setPadding(0, dp(ctx, 6), 0, 0);
                card.addView(titleView);
            } else {
                titleView = null;
            }
            card.setOnClickListener(v -> cb.onToggleWiperService(!active));
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            active = status.getInt("wiper_service", 0) == 1;
            card.setBackground(active
                    ? AppTheme.cardDrawable(ctx, AppTheme.accentSoftBg, AppTheme.accent, 18)
                    : cardBg(ctx, AppTheme.cardSurface()));
            iconView.setTint(active ? AppTheme.accent : AppTheme.text);
            if (titleView != null) {
                titleView.setTextColor(active ? AppTheme.accent : AppTheme.text);
            }
        }
    }

    // ---------------------------------------------------------------- door lock status (read-only)

    private static final class DoorLockWidget implements WidgetHolder {
        final LinearLayout card;
        final IconView iconView;
        final TextView titleView;

        DoorLockWidget(Context ctx, Placed p) {
            boolean big = p.spanY >= 2;
            boolean showLbl = AppTheme.showTileLabels;

            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));

            int iconSizeDp = big ? (showLbl ? 86 : 112) : (showLbl ? 52 : 70);
            iconView = new IconView(ctx, Icon.LOCK_CLOSED, AppTheme.text);
            card.addView(iconView, new LinearLayout.LayoutParams(dp(ctx, iconSizeDp), dp(ctx, iconSizeDp)));

            if (showLbl) {
                titleView = label(ctx, "Двери", big ? 22 : 17, AppTheme.text, true);
                titleView.setGravity(Gravity.CENTER);
                titleView.setPadding(0, dp(ctx, 6), 0, 0);
                card.addView(titleView);
            } else {
                titleView = null;
            }
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            Context ctx = card.getContext();
            int lock = status.getInt("door_lock", -1);
            if (lock >= 0) {
                boolean locked = (lock == 1);
                iconView.setIcon(locked ? Icon.LOCK_CLOSED : Icon.LOCK_OPEN);
                iconView.setTint(locked ? AppTheme.accent : AppTheme.good);
                card.setBackground(cardBg(ctx, locked ? AppTheme.accentSoftBg : AppTheme.goodBg));
                if (titleView != null) {
                    titleView.setText(Strings.tr(locked ? "Закрыты" : "Открыты"));
                    titleView.setTextColor(locked ? AppTheme.accent : AppTheme.good);
                }
            } else {
                iconView.setIcon(Icon.LOCK_CLOSED);
                iconView.setTint(AppTheme.text);
                card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
                if (titleView != null) {
                    titleView.setText(Strings.tr("Двери"));
                    titleView.setTextColor(AppTheme.text);
                }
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
            seatBtn = tile(ctx, "Настройки", v -> cb.onOpenSettings());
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
            Button b = actionButton(ctx, text, AppTheme.subcard, AppTheme.text, click);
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
            wifiBtn.setText(!wifiOn ? Strings.tr("Wi-Fi: выкл")
                    : (wifiConn && !ssid.isEmpty() ? "Wi-Fi: " + ssid : Strings.tr("Wi-Fi: не подкл.")));

            boolean topOn = status.getInt("cfg_top_on", 1) == 1;
            card.setTag(topOn);
            overlayBtn.setText(Strings.tr("Шторка: ") + Strings.tr(topOn ? "вкл" : "выкл"));
            overlayBtn.setBackground(rounded(ctx, topOn ? AppTheme.goodBg : AppTheme.subcard, 12));
        }
    }

    // ---------------------------------------------------------------- speed

    private static final class TripWidget implements WidgetHolder {
        final LinearLayout card;
        final TextView kmText, subText, odoText;

        TripWidget(Context ctx, int sx, int sy, Callbacks cb) {
            boolean flat = sy == 1;
            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 16), dp(ctx, flat ? 8 : 14), dp(ctx, 16), dp(ctx, flat ? 8 : 14));

            if (flat) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                IconView iv = new IconView(ctx, Icon.TRIP, AppTheme.accent);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24));
                ilp.rightMargin = dp(ctx, 8);
                row.addView(iv, ilp);
                kmText = label(ctx, "-- км", 32, AppTheme.text, true);
                row.addView(kmText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                Button rst = actionButton(ctx, "↺", AppTheme.subcard, AppTheme.muted, v -> cb.onResetTrip());
                rst.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                rst.setPadding(dp(ctx, 10), 0, dp(ctx, 10), 0);
                row.addView(rst, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 36)));
                card.addView(row);
                subText = null;
                odoText = null;
            } else {
                LinearLayout hdr = new LinearLayout(ctx);
                hdr.setOrientation(LinearLayout.HORIZONTAL);
                hdr.setGravity(Gravity.CENTER_VERTICAL);
                IconView iv = new IconView(ctx, Icon.TRIP, AppTheme.accent);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22));
                ilp.rightMargin = dp(ctx, 8);
                hdr.addView(iv, ilp);
                hdr.addView(label(ctx, "За сутки", 19, AppTheme.muted, true),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                Button rst = actionButton(ctx, "Сброс", AppTheme.subcard, AppTheme.muted, v -> cb.onResetTrip());
                rst.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                rst.setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0);
                hdr.addView(rst, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 32)));
                card.addView(hdr);

                kmText = label(ctx, "-- км", sx >= 3 ? 54 : 40, AppTheme.text, true);
                kmText.setIncludeFontPadding(false);
                kmText.setPadding(0, dp(ctx, 8), 0, dp(ctx, 6));
                card.addView(kmText);

                subText = label(ctx, "Потрачено: -- кВт·ч", 16, AppTheme.accent, false);
                card.addView(subText);

                odoText = label(ctx, "Одометр: -- км", 15, AppTheme.muted, false);
                odoText.setPadding(0, dp(ctx, 2), 0, 0);
                card.addView(odoText);
            }
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            float dailyKm = status.getFloat("daily_km", Float.NaN);
            float dailyKwh = status.getFloat("daily_kwh", Float.NaN);
            double odo = status.getDouble("odometer", Double.NaN);

            if (!Float.isNaN(dailyKm) && dailyKm >= 0f) {
                kmText.setText(Strings.tr(String.format(Locale.US, "%.1f км", dailyKm)));
            } else {
                kmText.setText(Strings.tr("-- км"));
            }
            if (subText != null) {
                if (!Float.isNaN(dailyKwh) && dailyKwh >= 0f) {
                    if (!Float.isNaN(dailyKm) && dailyKm >= 1.0f && dailyKwh > 0.05f) {
                        float avg = (dailyKwh / dailyKm) * 100f;
                        subText.setText(Strings.tr(String.format(Locale.US, "%.1f кВт·ч  ·  %.1f /100км", dailyKwh, avg)));
                    } else {
                        subText.setText(Strings.tr(String.format(Locale.US, "Потрачено: %.1f кВт·ч", dailyKwh)));
                    }
                } else {
                    subText.setText(Strings.tr("Потрачено: -- кВт·ч"));
                }
            }
            if (odoText != null) {
                if (!Double.isNaN(odo) && odo > 0) {
                    odoText.setText(Strings.tr(String.format(Locale.US, "Одометр: %.0f км", odo)));
                } else {
                    odoText.setText(Strings.tr("Одометр: -- км"));
                }
            }
        }
    }

    // ---------------------------------------------------------------- speed

    private static final class SpeedWidget implements WidgetHolder {
        final LinearLayout card;
        final TextView valueText, unitText, gearBadge;

        SpeedWidget(Context ctx, int sx, int sy) {
            boolean flat = sy == 1;
            boolean transparent = AppTheme.speedTransparent;
            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(transparent ? null : cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 16), dp(ctx, flat ? 8 : 14), dp(ctx, 16), dp(ctx, flat ? 8 : 14));

            if (flat) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL | Gravity.CENTER_HORIZONTAL);
                valueText = label(ctx, "--", 44, AppTheme.text, true);
                unitText = label(ctx, " км/ч", 18, transparent ? AppTheme.text : AppTheme.muted, false);
                unitText.setPadding(dp(ctx, 4), dp(ctx, 12), 0, 0);
                row.addView(valueText);
                row.addView(unitText);
                card.addView(row);
                gearBadge = null;
                if (transparent) applyFloatingShadow(ctx, valueText, unitText);
            } else {
                LinearLayout top = new LinearLayout(ctx);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);
                TextView spdLbl = label(ctx, "Скорость", 20, transparent ? AppTheme.text : AppTheme.muted, false);
                top.addView(spdLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                gearBadge = label(ctx, "—", 20, AppTheme.accent, true);
                top.addView(gearBadge);
                card.addView(top, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                LinearLayout center = new LinearLayout(ctx);
                center.setOrientation(LinearLayout.VERTICAL);
                center.setGravity(Gravity.CENTER);
                valueText = label(ctx, "--", sx >= 3 ? 88 : 68, AppTheme.text, true);
                valueText.setIncludeFontPadding(false);
                unitText = label(ctx, "км/ч", 20, transparent ? AppTheme.text : AppTheme.muted, false);
                center.addView(valueText);
                center.addView(unitText);
                card.addView(center, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
                if (transparent) applyFloatingShadow(ctx, spdLbl, gearBadge, valueText, unitText);
            }
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            if (status == null) return;
            float spd = status.getFloat("speed", Float.NaN);
            if (Float.isNaN(spd) || spd < -1f) {
                valueText.setText("--");
                valueText.setTextColor(AppTheme.muted);
            } else {
                int kmh = Math.max(0, Math.round(spd));
                valueText.setText(String.valueOf(kmh));
                valueText.setTextColor(AppTheme.text);
            }
            if (gearBadge != null) {
                int gear = status.getInt("gear", -1);
                String g = gear == 4 ? "P" : (gear == 8 ? "D" : (gear == 2 ? "R" : (gear == 1 ? "N" : "—")));
                gearBadge.setText(g);
                gearBadge.setTextColor("D".equals(g) ? AppTheme.good : ("R".equals(g) ? AppTheme.bad : AppTheme.muted));
            }
        }
    }

    // ---------------------------------------------------------------- clock

    private static final class ClockWidget implements WidgetHolder {
        private static final Locale RU = new Locale("ru");
        private final SimpleDateFormat timeSecFmt = new SimpleDateFormat("HH:mm:ss", RU);
        private final SimpleDateFormat timeMinFmt = new SimpleDateFormat("HH:mm", RU);
        private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE, d MMMM", RU);
        final LinearLayout card;
        final TextView timeText, dateText;
        final boolean showSec;

        ClockWidget(Context ctx, int sx, int sy) {
            boolean flat = sy == 1;
            boolean transparent = AppTheme.clockTransparent;
            showSec = AppTheme.showClockSeconds;
            card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setBackground(transparent ? null : cardBg(ctx, AppTheme.cardSurface()));
            card.setPadding(dp(ctx, 14), dp(ctx, flat ? 8 : 14), dp(ctx, 14), dp(ctx, flat ? 8 : 14));

            int baseSp;
            if (showSec) {
                baseSp = flat ? (sx >= 3 ? 44 : 32) : (sx >= 4 ? 86 : (sx >= 3 ? 66 : 42));
            } else {
                baseSp = flat ? (sx >= 3 ? 54 : 40) : (sx >= 4 ? 108 : (sx >= 3 ? 84 : 56));
            }
            int maxSp = Math.max(22, Math.min(200, Math.round(baseSp * (AppTheme.clockScalePct / 100f))));
            timeText = label(ctx, showSec ? "00:00:00" : "00:00", maxSp, AppTheme.text, true);
            timeText.setGravity(Gravity.CENTER);
            timeText.setIncludeFontPadding(false);
            timeText.setMaxLines(1);
            // Auto-size uniformly down to 16sp so large clock scales fill big widgets
            // while small widgets NEVER clip or wrap awkwardly.
            timeText.setAutoSizeTextTypeUniformWithConfiguration(16, maxSp, 2, TypedValue.COMPLEX_UNIT_SP);
            // Tabular lining numerals keep every digit identical width so seconds never jitter
            timeText.setFontFeatureSettings("tnum");
            card.addView(timeText, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            dateText = label(ctx, "", flat ? 16 : 22, transparent ? AppTheme.text : AppTheme.muted, false);
            dateText.setGravity(Gravity.CENTER);
            dateText.setSingleLine(true);
            dateText.setPadding(0, dp(ctx, flat ? 2 : 6), 0, 0);
            card.addView(dateText);
            if (transparent) applyFloatingShadow(ctx, timeText, dateText);
            updateNow();
        }

        private void updateNow() {
            Date now = new Date();
            timeText.setText((showSec ? timeSecFmt : timeMinFmt).format(now));
            java.util.Calendar cal = java.util.Calendar.getInstance();
            cal.setTime(now);
            String wd = Strings.weekdayShort(cal.get(java.util.Calendar.DAY_OF_WEEK));
            int day = cal.get(java.util.Calendar.DAY_OF_MONTH);
            String mo = Strings.monthGenitive(cal.get(java.util.Calendar.MONTH));
            dateText.setText(wd + ", " + day + " " + mo);
        }

        @Override public View root() { return card; }

        @Override public void bind(Bundle status, Bundle seat) {
            updateNow();
        }
    }

    // ---------------------------------------------------------------- helpers

    static void applyFloatingShadow(Context ctx, TextView... views) {
        float r = dp(ctx, 6);
        float dy = dp(ctx, 2);
        for (TextView tv : views) {
            if (tv != null) tv.setShadowLayer(r, 0f, dy, 0xCC000000);
        }
    }

    static android.graphics.drawable.Drawable cardBg(Context ctx, int bgColor) {
        return AppTheme.frostedCard(ctx, bgColor, AppTheme.effectiveCardBorder(), 18);
    }

    static LinearLayout widgetCard(Context ctx, String title, String tag) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg(ctx, AppTheme.cardSurface()));
        card.setPadding(dp(ctx, 18), dp(ctx, 14), dp(ctx, 18), dp(ctx, 14));

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label(ctx, title, 23, AppTheme.text, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (tag != null) {
            header.addView(label(ctx, tag, 16, AppTheme.muted, false));
        }
        card.addView(header);
        return card;
    }

    static int dp(Context ctx, int v) {
        return AppTheme.dp(ctx, v);
    }

    static TextView label(Context ctx, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(Strings.tr(s));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(AppTheme.font(bold));
        return t;
    }

    static Button actionButton(Context ctx, String text, int bg, int fg, View.OnClickListener click) {
        Button b = new Button(ctx);
        b.setText(Strings.tr(text));
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        b.setTextColor(fg);
        b.setTypeface(AppTheme.font(true));
        b.setBackground(rounded(ctx, bg, 12));
        b.setPadding(dp(ctx, 18), 0, dp(ctx, 18), 0);
        b.setOnClickListener(click);
        AppTheme.attachPressScale(b, 1.055f);
        return b;
    }

    static GradientDrawable rounded(Context ctx, int color, int radiusDp) {
        return AppTheme.rounded(ctx, color, radiusDp);
    }
}

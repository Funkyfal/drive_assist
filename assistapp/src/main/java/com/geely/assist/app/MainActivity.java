package com.geely.assist.app;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.geely.assist.app.DashboardWidgets.Callbacks;
import com.geely.assist.app.DashboardWidgets.WidgetDef;
import com.geely.assist.app.DashboardWidgets.WidgetHolder;
import com.geely.assist.core.DashboardGrid;
import com.geely.assist.core.DashboardGrid.Placed;
import com.geely.assist.core.DashboardGrid.Spec;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Modular 10x5 car dashboard:
 * - Uniform 10x5 cell grid with touch drag-and-drop (via "Редактировать" or long-press)
 * - Always-visible "На главный экран Geely" exit button
 * - Toggleable HOME interception (.HomeAlias) + live overlay switches
 */
public class MainActivity extends Activity implements Callbacks {
    private static final Uri HELPER = Uri.parse("content://com.geely.modehelper.settings");
    private static final String STOCK_LAUNCHER = "com.flyme.auto.launcher";
    private static final String HOME_ALIAS = "com.geely.assist.app.HomeAlias";
    private static final String PREFS = "dashboard";
    private static final String KEY_WIDGETS = "widgets_v2";
    private static final String KEY_WALLPAPER = "wallpaper_spec";
    private static final String KEY_WALLPAPER_DIM = "wallpaper_dim";
    private static final int REQ_PICK_WALLPAPER = 4001;
    private static final int REQ_STORAGE_PERM = 4002;
    private static final String CUSTOM_WALLPAPER_FILE = "custom_wallpaper.jpg";

    private static final int BG = 0xFF101418;
    private static final int CARD = DashboardWidgets.CARD;
    private static final int SUBCARD = DashboardWidgets.SUBCARD;
    private static final int BUTTON = DashboardWidgets.BUTTON;
    private static final int ACCENT = DashboardWidgets.ACCENT;
    private static final int TEXT = DashboardWidgets.TEXT;
    private static final int MUTED = DashboardWidgets.MUTED;
    private static final int GOOD = DashboardWidgets.GOOD;
    private static final int BAD = DashboardWidgets.BAD;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            refresh();
            ui.postDelayed(this, 400);
        }
    };

    private SharedPreferences prefs;
    private ImageView wallpaperView;
    private View wallpaperScrim;
    private Bitmap wallpaperBitmap;
    private Bitmap qrBitmap;
    private WallpaperServer wallpaperServer;
    private String lastQrUrl = "";
    private String wallpaperStatusMsg = "";
    private TextView linkBadge;
    private Button editBtn;
    private GridCanvas gridArea;
    private TextView emptyHint;
    private final List<WidgetHolder> activeWidgets = new ArrayList<>();
    private final List<Placed> activePlaced = new ArrayList<>();
    private final List<View> slotViews = new ArrayList<>();
    private final List<View> slotEditBars = new ArrayList<>();
    private final List<View> slotBorders = new ArrayList<>();
    private List<Spec> currentSpecs = new ArrayList<>();
    private Bundle lastStatus, lastSeat;

    private boolean editMode;
    private FrameLayout modalBackdrop;
    private boolean modalOpen;
    private final List<Runnable> modalSyncers = new ArrayList<>();
    private boolean updatingControls;
    private String lastCpWirelessMsg = "";

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        currentSpecs = DashboardGrid.decode(prefs.getString(KEY_WIDGETS, null));

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);

        wallpaperView = new ImageView(this);
        wallpaperView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(wallpaperView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        wallpaperScrim = new View(this);
        frame.addView(wallpaperScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(16), dp(24), dp(16));

        root.addView(buildHeader());

        gridArea = new GridCanvas(this);
        gridArea.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if ((r - l) != (or - ol) || (b - t) != (ob - ot)) layoutWidgets();
        });

        emptyHint = label("Нет активных виджетов — откройте «Виджеты и настройки»", 26, MUTED, false);
        emptyHint.setGravity(Gravity.CENTER);
        gridArea.addView(emptyHint, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        gp.topMargin = dp(14);
        root.addView(gridArea, gp);

        frame.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        modalBackdrop = buildCustomizerModal();
        modalBackdrop.setVisibility(View.GONE);
        frame.addView(modalBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(frame);
        applyWallpaper(false);
        rebuildGrid();
    }

    @Override protected void onResume() {
        super.onResume();
        ui.post(poll);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(poll);
        if (wallpaperServer != null) wallpaperServer.stop();
        super.onPause();
    }

    @Override protected void onDestroy() {
        io.shutdown();
        if (wallpaperServer != null) wallpaperServer.stop();
        if (wallpaperBitmap != null && !wallpaperBitmap.isRecycled()) {
            wallpaperBitmap.recycle();
            wallpaperBitmap = null;
        }
        if (qrBitmap != null && !qrBitmap.isRecycled()) {
            qrBitmap.recycle();
            qrBitmap = null;
        }
        super.onDestroy();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_WALLPAPER && resultCode == RESULT_OK && data != null) {
            final Uri uri = data.getData();
            if (uri != null) {
                wallpaperStatusMsg = "Загрузка изображения...";
                if (modalOpen) syncModal();
                io.execute(() -> {
                    boolean ok = importWallpaperFromUri(uri);
                    ui.post(() -> {
                        if (ok) {
                            prefs.edit().putString(KEY_WALLPAPER, "custom").apply();
                            wallpaperStatusMsg = "Обои установлены";
                            applyWallpaper(true);
                        } else {
                            wallpaperStatusMsg = "Не удалось прочитать файл";
                        }
                        if (modalOpen) syncModal();
                    });
                });
            }
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE_PERM && modalOpen) {
            syncModal();
        }
    }

    @Override public void onBackPressed() {
        if (modalOpen) {
            closeModal();
            return;
        }
        if (editMode) {
            setEditMode(false);
            return;
        }
        if (isHomeAliasEnabled()) return;
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- header & navigation

    private View buildHeader() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.HORIZONTAL);
        left.setGravity(Gravity.CENTER_VERTICAL);
        left.addView(label("Помощник", 32, TEXT, true));

        linkBadge = label("Подключение...", 20, MUTED, false);
        linkBadge.setPadding(dp(18), 0, 0, 0);
        left.addView(linkBadge);
        bar.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        editBtn = actionButton("Редактировать", BUTTON, TEXT, v -> setEditMode(!editMode));
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(56));
        ep.rightMargin = dp(12);
        bar.addView(editBtn, ep);

        Button customizeBtn = actionButton("Виджеты и настройки", BUTTON, TEXT, v -> openModal());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(56));
        cp.rightMargin = dp(12);
        bar.addView(customizeBtn, cp);

        Button homeBtn = actionButton("На главный экран Geely", ACCENT, Color.BLACK,
                v -> onOpenStockHome());
        bar.addView(homeBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(56)));
        return bar;
    }

    private void setEditMode(boolean on) {
        editMode = on;
        editBtn.setText(on ? "Готово" : "Редактировать");
        editBtn.setBackground(rounded(on ? GOOD : BUTTON, 12));
        editBtn.setTextColor(on ? Color.BLACK : TEXT);
        for (View b : slotEditBars) b.setVisibility(on ? View.VISIBLE : View.GONE);
        for (View border : slotBorders) border.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            linkBadge.setText("Перетаскивайте виджеты пальцем · размер и × в углу");
            linkBadge.setTextColor(ACCENT);
        } else {
            render(lastStatus, lastSeat);
        }
        gridArea.invalidate();
    }

    @Override public void onOpenStockHome() {
        PackageManager pm = getPackageManager();
        Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> list = pm.queryIntentActivities(homeIntent, 0);
        ResolveInfo picked = null;
        if (list != null) {
            for (ResolveInfo ri : list) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (STOCK_LAUNCHER.equals(pkg)) {
                    picked = ri;
                    break;
                }
                if (!getPackageName().equals(pkg) && picked == null) {
                    picked = ri;
                }
            }
        }
        if (picked != null) {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_HOME);
            i.setClassName(picked.activityInfo.packageName, picked.activityInfo.name);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try {
                startActivity(i);
                return;
            } catch (RuntimeException ignored) { }
        }
        Intent fallback = pm.getLaunchIntentForPackage(STOCK_LAUNCHER);
        if (fallback != null) {
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(fallback); } catch (RuntimeException ignored) { }
        }
    }

    @Override public void onOpenWifi() {
        Intent sys = new Intent(Settings.ACTION_WIFI_SETTINGS);
        sys.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            startActivity(sys);
        } catch (RuntimeException e) {
            startActivity(new Intent(this, WifiActivity.class));
        }
    }

    @Override public void onOpenSeatDetails() {
        startActivity(new Intent(this, SeatActivity.class));
    }

    @Override public void onOpenCarPlay() {
        Intent i = new Intent();
        i.setClassName("com.njda.adapter", "com.njda.adapter.view.CarplayMainActivity");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            startActivity(i);
            return;
        } catch (RuntimeException ignored) { }
        Intent fallback = getPackageManager().getLaunchIntentForPackage("com.njda.adapter");
        if (fallback != null) {
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(fallback); } catch (RuntimeException ignored) { }
        }
    }

    private boolean isHomeAliasEnabled() {
        int state = getPackageManager().getComponentEnabledSetting(
                new ComponentName(this, HOME_ALIAS));
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    private void setHomeAliasEnabled(boolean enabled) {
        getPackageManager().setComponentEnabledSetting(
                new ComponentName(this, HOME_ALIAS),
                enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
    }

    private void openSystemHomeChooser() {
        try {
            Intent i = new Intent(Settings.ACTION_HOME_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (RuntimeException e) {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_HOME);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i); } catch (RuntimeException ignored) { }
        }
    }

    // ---------------------------------------------------------------- helper IPC

    private void refresh() {
        io.execute(() -> {
            Bundle st = null, seat = null;
            try {
                st = getContentResolver().call(HELPER, "status", null, null);
                seat = getContentResolver().call(HELPER, "seat_get", null, null);
            } catch (RuntimeException ignored) { }
            final Bundle fSt = st, fSeat = seat;
            ui.post(() -> render(fSt, fSeat));
        });
    }

    @Override public void onToggleOverlayTop(boolean on) {
        setOverlayFlag("top_on", on);
    }

    private void setOverlayFlag(String key, boolean on) {
        io.execute(() -> {
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "overlay_set", key + "=" + (on ? 1 : 0), null);
            } catch (RuntimeException ignored) { }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) render(fSt, lastSeat);
            });
        });
    }

    @Override public void onApplySeat(String seat, int level) {
        io.execute(() -> {
            Bundle r = null;
            try {
                r = getContentResolver().call(HELPER, "seat_apply", seat + ":" + level, null);
            } catch (RuntimeException ignored) { }
            final Bundle fSeat = r;
            ui.post(() -> {
                if (fSeat != null) render(lastStatus, fSeat);
            });
        });
    }

    @Override public void onToggleHvac(String which, boolean on) {
        io.execute(() -> {
            Bundle ex = new Bundle();
            ex.putBoolean("on", on);
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "hvac_toggle", which, ex);
            } catch (RuntimeException ignored) { }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) render(fSt, lastSeat);
            });
        });
    }

    @Override public void onToggleWheelHeat(int level) {
        io.execute(() -> {
            Bundle ex = new Bundle();
            ex.putInt("level", level);
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "wheel_heat", String.valueOf(level), ex);
            } catch (RuntimeException ignored) { }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) render(fSt, lastSeat);
            });
        });
    }

    private void setWirelessCarplay(boolean enable) {
        lastCpWirelessMsg = enable ? "Включаем..." : "Выключаем...";
        if (modalOpen) syncModal();
        io.execute(() -> {
            Bundle ex = new Bundle();
            ex.putBoolean("enabled", enable);
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "carplay_wireless", enable ? "on" : "off", ex);
            } catch (RuntimeException e) {
                lastCpWirelessMsg = "Ошибка: " + e.getMessage();
            }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) {
                    lastCpWirelessMsg = fSt.getString("cp_wireless_result", "");
                    render(fSt, lastSeat);
                } else if (modalOpen) {
                    syncModal();
                }
            });
        });
    }

    private void setWirelessTarget(String mac) {
        lastCpWirelessMsg = "Сохраняем устройство...";
        if (modalOpen) syncModal();
        io.execute(() -> {
            String arg = (mac == null || mac.isEmpty()) ? "target:auto" : ("target:" + mac);
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "carplay_wireless", arg, null);
            } catch (RuntimeException e) {
                lastCpWirelessMsg = "Ошибка: " + e.getMessage();
            }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) {
                    lastCpWirelessMsg = fSt.getString("cp_wireless_result", "");
                    render(fSt, lastSeat);
                } else if (modalOpen) {
                    syncModal();
                }
            });
        });
    }

    private void connectWirelessNow(String mac) {
        lastCpWirelessMsg = "Подключаем CarPlay...";
        if (modalOpen) syncModal();
        io.execute(() -> {
            String arg = (mac == null || mac.isEmpty()) ? "connect" : ("connect:" + mac);
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "carplay_wireless", arg, null);
            } catch (RuntimeException e) {
                lastCpWirelessMsg = "Ошибка: " + e.getMessage();
            }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) {
                    lastCpWirelessMsg = fSt.getString("cp_wireless_result", "");
                    render(fSt, lastSeat);
                } else if (modalOpen) {
                    syncModal();
                }
            });
        });
    }

    private void render(Bundle status, Bundle seat) {
        if (status != null) lastStatus = status;
        if (seat != null) lastSeat = seat;

        if (!editMode) {
            if (status == null && seat == null) {
                linkBadge.setText("Нет связи с ModeHelper");
                linkBadge.setTextColor(BAD);
            } else {
                boolean linked = (status != null && status.getBoolean("linked"))
                        || (seat != null && seat.getBoolean("linked"));
                linkBadge.setText(linked ? "Связь с машиной есть" : "Машина не отвечает");
                linkBadge.setTextColor(linked ? GOOD : BAD);
            }
        }

        for (WidgetHolder h : activeWidgets) h.bind(lastStatus, lastSeat);
        if (modalOpen) syncModal();
    }

    // ---------------------------------------------------------------- 10x5 grid management

    private void saveSpecs(List<Spec> specs) {
        currentSpecs = specs;
        prefs.edit().putString(KEY_WIDGETS, DashboardGrid.encode(specs)).apply();
        rebuildGrid();
        if (modalOpen) syncModal();
    }

    private void cycleWidgetSize(Placed p) {
        WidgetDef def = DashboardWidgets.findDef(p.id);
        if (def == null || def.sizes.length == 0) return;
        int cur = 0;
        for (int i = 0; i < def.sizes.length; i++) {
            if (def.sizes[i][0] == p.spanX && def.sizes[i][1] == p.spanY) {
                cur = i;
                break;
            }
        }
        int next = (cur + 1) % def.sizes.length;
        saveSpecs(DashboardGrid.upsert(currentSpecs, p.id, def.sizes[next][0], def.sizes[next][1]));
    }

    private void rebuildGrid() {
        gridArea.cancelDrag();
        gridArea.removeAllViews();
        gridArea.addView(emptyHint, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        activeWidgets.clear();
        activePlaced.clear();
        slotViews.clear();
        slotEditBars.clear();
        slotBorders.clear();

        List<Placed> placed = DashboardGrid.place(currentSpecs);
        emptyHint.setVisibility(placed.isEmpty() ? View.VISIBLE : View.GONE);

        for (Placed p : placed) {
            WidgetHolder holder = DashboardWidgets.create(this, p, this);
            if (holder == null) continue;
            FrameLayout slot = wrapSlot(p, holder.root());
            activeWidgets.add(holder);
            activePlaced.add(p);
            slotViews.add(slot);
            gridArea.addView(slot);
        }
        layoutWidgets();
        render(lastStatus, lastSeat);
    }

    private FrameLayout wrapSlot(Placed p, View content) {
        FrameLayout slot = new FrameLayout(this);
        slot.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Dashed/solid accent outline shown only in editMode
        View border = new View(this);
        GradientDrawable bd = new GradientDrawable();
        bd.setColor(Color.TRANSPARENT);
        bd.setCornerRadius(dp(18));
        bd.setStroke(dp(2), 0xAAFF8A3D);
        border.setBackground(bd);
        border.setVisibility(editMode ? View.VISIBLE : View.GONE);
        slot.addView(border, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        slotBorders.add(border);

        // Top-right corner bar with size cycle button + remove button in editMode
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));

        Button sizeBtn = actionButton(p.spanX + "×" + p.spanY, 0xDD101418, TEXT,
                v -> cycleWidgetSize(p));
        sizeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        sizeBtn.setPadding(dp(10), 0, dp(10), 0);
        bar.addView(sizeBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));

        Button delBtn = actionButton("×", 0xDDE5604D, TEXT,
                v -> saveSpecs(DashboardGrid.remove(currentSpecs, p.id)));
        delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        delBtn.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(34), dp(34));
        dlp.leftMargin = dp(6);
        bar.addView(delBtn, dlp);

        bar.setVisibility(editMode ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.RIGHT);
        slot.addView(bar, blp);
        slotEditBars.add(bar);
        return slot;
    }

    private void layoutWidgets() {
        int W = gridArea.getWidth();
        int H = gridArea.getHeight();
        if (W <= 0 || H <= 0) {
            gridArea.post(this::layoutWidgets);
            return;
        }
        int gap = dp(10);
        int cellW = (W - (DashboardGrid.COLS - 1) * gap) / DashboardGrid.COLS;
        int cellH = (H - (DashboardGrid.ROWS - 1) * gap) / DashboardGrid.ROWS;
        for (int i = 0; i < slotViews.size(); i++) {
            Placed p = activePlaced.get(i);
            View v = slotViews.get(i);
            int w = p.spanX * cellW + (p.spanX - 1) * gap;
            int h = p.spanY * cellH + (p.spanY - 1) * gap;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.TOP | Gravity.LEFT);
            lp.leftMargin = p.col * (cellW + gap);
            lp.topMargin = p.row * (cellH + gap);
            v.setLayoutParams(lp);
        }
    }

    /**
     * Custom FrameLayout handling:
     * - 10x5 cell guide drawing in editMode
     * - long-press on any widget to enter editMode and drag immediately
     * - direct drag-and-drop in editMode with green/red target cell highlight
     */
    private final class GridCanvas extends FrameLayout {
        private final Paint cellFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cellStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint targetFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint targetStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final int touchSlop;
        private final Runnable longPressTask;

        private int downIdx = -1;
        private int draggingIdx = -1;
        private float downX, downY;
        private float grabOffsetX, grabOffsetY;
        private int targetCol, targetRow;
        private boolean targetValid;
        private boolean emptyTapCandidate;

        GridCanvas(Context c) {
            super(c);
            setWillNotDraw(false);
            touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();

            cellFill.setStyle(Paint.Style.FILL);
            cellFill.setColor(0x14FFFFFF);
            cellStroke.setStyle(Paint.Style.STROKE);
            cellStroke.setStrokeWidth(1.5f);
            cellStroke.setColor(0x30FFFFFF);

            targetFill.setStyle(Paint.Style.FILL);
            targetStroke.setStyle(Paint.Style.STROKE);
            targetStroke.setStrokeWidth(dp(3));

            longPressTask = () -> {
                if (downIdx < 0 || downIdx >= slotViews.size() || editMode) return;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                setEditMode(true);
                beginDrag(downIdx, downX, downY);
            };
        }

        void cancelDrag() {
            removeCallbacks(longPressTask);
            if (draggingIdx >= 0 && draggingIdx < slotViews.size()) {
                View v = slotViews.get(draggingIdx);
                v.setTranslationX(0f);
                v.setTranslationY(0f);
                v.setAlpha(1f);
            }
            downIdx = -1;
            draggingIdx = -1;
            emptyTapCandidate = false;
            invalidate();
        }

        private void beginDrag(int idx, float x, float y) {
            draggingIdx = idx;
            View v = slotViews.get(idx);
            grabOffsetX = x - v.getLeft();
            grabOffsetY = y - v.getTop();
            v.bringToFront();
            v.setAlpha(0.88f);
            updateDragPosition(x, y);
        }

        private void updateDragPosition(float x, float y) {
            if (draggingIdx < 0 || draggingIdx >= slotViews.size()) return;
            View v = slotViews.get(draggingIdx);
            Placed p = activePlaced.get(draggingIdx);
            int W = getWidth(), H = getHeight();
            int gap = dp(10);
            int cellW = Math.max(1, (W - (DashboardGrid.COLS - 1) * gap) / DashboardGrid.COLS);
            int cellH = Math.max(1, (H - (DashboardGrid.ROWS - 1) * gap) / DashboardGrid.ROWS);

            float newLeft = Math.max(0f, Math.min(W - v.getWidth(), x - grabOffsetX));
            float newTop = Math.max(0f, Math.min(H - v.getHeight(), y - grabOffsetY));
            v.setTranslationX(newLeft - v.getLeft());
            v.setTranslationY(newTop - v.getTop());

            int stepX = cellW + gap;
            int stepY = cellH + gap;
            targetCol = Math.max(0, Math.min(DashboardGrid.COLS - p.spanX, Math.round(newLeft / stepX)));
            targetRow = Math.max(0, Math.min(DashboardGrid.ROWS - p.spanY, Math.round(newTop / stepY)));
            targetValid = DashboardGrid.canPlaceAt(currentSpecs, p.id, targetCol, targetRow);
            invalidate();
        }

        private int hitWidget(float x, float y) {
            for (int i = slotViews.size() - 1; i >= 0; i--) {
                View v = slotViews.get(i);
                if (x >= v.getLeft() && x <= v.getRight() && y >= v.getTop() && y <= v.getBottom()) {
                    return i;
                }
            }
            return -1;
        }

        private boolean isInEditBar(int idx, float x, float y) {
            if (!editMode || idx < 0 || idx >= slotEditBars.size()) return false;
            View slot = slotViews.get(idx);
            View bar = slotEditBars.get(idx);
            float bx = slot.getLeft() + bar.getLeft();
            float by = slot.getTop() + bar.getTop();
            return x >= bx && x <= bx + bar.getWidth() && y >= by && y <= by + bar.getHeight();
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            float x = ev.getX(), y = ev.getY();

            if (action == MotionEvent.ACTION_DOWN) {
                downX = x;
                downY = y;
                downIdx = hitWidget(x, y);
                emptyTapCandidate = editMode && downIdx < 0;
                if (editMode) {
                    if (downIdx >= 0 && !isInEditBar(downIdx, x, y)) {
                        beginDrag(downIdx, x, y);
                        return true;
                    }
                    return emptyTapCandidate;
                } else {
                    if (downIdx >= 0) postDelayed(longPressTask, ViewConfiguration.getLongPressTimeout());
                    return false;
                }
            }

            if (action == MotionEvent.ACTION_MOVE) {
                if (draggingIdx >= 0) return true;
                if (Math.hypot(x - downX, y - downY) > touchSlop) {
                    removeCallbacks(longPressTask);
                }
                return false;
            }

            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                removeCallbacks(longPressTask);
                if (draggingIdx >= 0) {
                    finishDrag(action == MotionEvent.ACTION_UP);
                    return true;
                }
                downIdx = -1;
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            float x = ev.getX(), y = ev.getY();
            if (action == MotionEvent.ACTION_MOVE && draggingIdx >= 0) {
                updateDragPosition(x, y);
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                removeCallbacks(longPressTask);
                if (draggingIdx >= 0) {
                    finishDrag(action == MotionEvent.ACTION_UP);
                    return true;
                }
                if (emptyTapCandidate && action == MotionEvent.ACTION_UP
                        && Math.hypot(x - downX, y - downY) <= touchSlop) {
                    setEditMode(false);
                }
                emptyTapCandidate = false;
                downIdx = -1;
                return true;
            }
            return draggingIdx >= 0 || emptyTapCandidate;
        }

        private void finishDrag(boolean commit) {
            int idx = draggingIdx;
            draggingIdx = -1;
            downIdx = -1;
            if (idx < 0 || idx >= slotViews.size()) return;
            View v = slotViews.get(idx);
            Placed p = activePlaced.get(idx);
            v.setTranslationX(0f);
            v.setTranslationY(0f);
            v.setAlpha(1f);
            if (commit && targetValid && (targetCol != p.col || targetRow != p.row)) {
                saveSpecs(DashboardGrid.placeAt(currentSpecs, p.id, targetCol, targetRow));
            } else {
                invalidate();
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!editMode) return;
            int W = getWidth(), H = getHeight();
            if (W <= 0 || H <= 0) return;
            int gap = dp(10);
            int cellW = (W - (DashboardGrid.COLS - 1) * gap) / DashboardGrid.COLS;
            int cellH = (H - (DashboardGrid.ROWS - 1) * gap) / DashboardGrid.ROWS;
            float r = dp(14);
            for (int row = 0; row < DashboardGrid.ROWS; row++) {
                for (int col = 0; col < DashboardGrid.COLS; col++) {
                    float left = col * (cellW + gap);
                    float top = row * (cellH + gap);
                    rect.set(left, top, left + cellW, top + cellH);
                    canvas.drawRoundRect(rect, r, r, cellFill);
                    canvas.drawRoundRect(rect, r, r, cellStroke);
                }
            }
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (draggingIdx >= 0 && draggingIdx < activePlaced.size()) {
                Placed p = activePlaced.get(draggingIdx);
                int W = getWidth(), H = getHeight();
                int gap = dp(10);
                int cellW = (W - (DashboardGrid.COLS - 1) * gap) / DashboardGrid.COLS;
                int cellH = (H - (DashboardGrid.ROWS - 1) * gap) / DashboardGrid.ROWS;
                float left = targetCol * (cellW + gap);
                float top = targetRow * (cellH + gap);
                float w = p.spanX * cellW + (p.spanX - 1) * gap;
                float h = p.spanY * cellH + (p.spanY - 1) * gap;
                rect.set(left, top, left + w, top + h);
                targetFill.setColor(targetValid ? 0x405CC27A : 0x40E5604D);
                targetStroke.setColor(targetValid ? GOOD : BAD);
                float r = dp(18);
                canvas.drawRoundRect(rect, r, r, targetFill);
                canvas.drawRoundRect(rect, r, r, targetStroke);
            }
        }
    }

    // ---------------------------------------------------------------- customizer modal (two-pane)

    private int activeSettingsTab = 0;

    private FrameLayout buildCustomizerModal() {
        FrameLayout backdrop = new FrameLayout(this);
        backdrop.setBackgroundColor(0xA6000000);
        backdrop.setOnClickListener(v -> closeModal());

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(CARD, 24));
        card.setPadding(dp(26), dp(20), dp(26), dp(20));
        card.setClickable(true);

        LinearLayout mh = new LinearLayout(this);
        mh.setOrientation(LinearLayout.HORIZONTAL);
        mh.setGravity(Gravity.CENTER_VERTICAL);
        mh.addView(label("Настройки Drive Assist", 30, TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button close = actionButton("Готово", ACCENT, Color.BLACK, v -> closeModal());
        mh.addView(close, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)));
        card.addView(mh);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bp.topMargin = dp(16);
        card.addView(body, bp);

        // Left category sidebar
        ScrollView navScroll = new ScrollView(this);
        LinearLayout navCol = new LinearLayout(this);
        navCol.setOrientation(LinearLayout.VERTICAL);
        navCol.setBackground(rounded(SUBCARD, 16));
        navCol.setPadding(dp(12), dp(12), dp(12), dp(12));
        navScroll.addView(navCol);

        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(dp(350), ViewGroup.LayoutParams.MATCH_PARENT);
        navLp.rightMargin = dp(20);
        body.addView(navScroll, navLp);

        // Right detail pane (3 switchable pages)
        FrameLayout detailHost = new FrameLayout(this);
        body.addView(detailHost, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        final View[] pages = new View[] {
                buildWidgetsSettingsPage(),
                buildWallpaperSettingsPage(),
                buildCarplaySettingsPage(),
                buildSystemSettingsPage()
        };
        final String[] titles = new String[] {
                "Настройка виджетов",
                "Обои и оформление",
                "Apple CarPlay & Android Auto",
                "Система и шторка"
        };
        final String[] subtitles = new String[] {
                "Сетка 10×5 и размеры",
                "Фон экрана и затемнение",
                "Беспроводной CarPlay и устройства",
                "Кнопка «Главная» и оверлей"
        };
        final LinearLayout[] navItems = new LinearLayout[titles.length];
        final TextView[] navTitles = new TextView[titles.length];
        final TextView[] navSubs = new TextView[titles.length];

        for (int i = 0; i < pages.length; i++) {
            detailHost.addView(pages[i], new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) ilp.topMargin = dp(8);
            item.setLayoutParams(ilp);

            TextView tvTitle = label(titles[i], 21, TEXT, true);
            TextView tvSub = label(subtitles[i], 15, MUTED, false);
            tvSub.setPadding(0, dp(3), 0, 0);
            item.addView(tvTitle);
            item.addView(tvSub);

            navItems[i] = item;
            navTitles[i] = tvTitle;
            navSubs[i] = tvSub;
            item.setOnClickListener(v -> {
                activeSettingsTab = idx;
                syncModal();
            });
            navCol.addView(item);
        }

        modalSyncers.add(() -> {
            for (int i = 0; i < pages.length; i++) {
                boolean sel = (i == activeSettingsTab);
                pages[i].setVisibility(sel ? View.VISIBLE : View.GONE);
                navItems[i].setBackground(rounded(sel ? ACCENT : BUTTON, 12));
                navTitles[i].setTextColor(sel ? Color.BLACK : TEXT);
                navSubs[i].setTextColor(sel ? 0xCC101418 : MUTED);
            }
        });

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(dp(1520), dp(840));
        cardLp.gravity = Gravity.CENTER;
        backdrop.addView(card, cardLp);
        return backdrop;
    }

    private View buildWidgetsSettingsPage() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, dp(6), dp(12));
        col.addView(label("Настройка виджетов (сетка 10×5)", 24, TEXT, true));
        TextView hint = label("Включайте нужные виджеты и выбирайте размер. Перетаскивание — прямо на главном экране (долгий тап или кнопка «Редактировать»).", 16, MUTED, false);
        hint.setPadding(0, dp(4), 0, dp(8));
        col.addView(hint);
        for (WidgetDef def : DashboardWidgets.CATALOG) {
            col.addView(buildWidgetPickerRow(def));
        }
        Button resetGrid = actionButton("Сбросить сетку по умолчанию", BUTTON, MUTED,
                v -> saveSpecs(DashboardGrid.defaultSpecs()));
        LinearLayout.LayoutParams rgp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        rgp.topMargin = dp(12);
        col.addView(resetGrid, rgp);
        scroll.addView(col);
        return scroll;
    }

    private View buildWallpaperSettingsPage() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, dp(6), dp(12));
        col.addView(label("Обои и оформление", 24, TEXT, true));

        // Card 1: built-in presets
        LinearLayout presetCard = new LinearLayout(this);
        presetCard.setOrientation(LinearLayout.VERTICAL);
        presetCard.setBackground(rounded(SUBCARD, 14));
        presetCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams pcp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pcp.topMargin = dp(12);
        presetCard.setLayoutParams(pcp);
        presetCard.addView(label("Встроенные фоны", 20, TEXT, true));

        final String[] presetIds = { "default", "ocean", "aurora", "sunset" };
        final String[] presetNames = { "Графит", "Ночной океан", "Сияние", "Закат" };
        final Button[] presetBtns = new Button[presetIds.length];
        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        prp.topMargin = dp(10);
        for (int i = 0; i < presetIds.length; i++) {
            final String pid = presetIds[i];
            Button b = actionButton(presetNames[i], BUTTON, TEXT, v -> {
                prefs.edit().putString(KEY_WALLPAPER, pid).apply();
                wallpaperStatusMsg = "";
                applyWallpaper(true);
                syncModal();
            });
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            b.setPadding(dp(8), 0, dp(8), 0);
            presetBtns[i] = b;
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) bp.leftMargin = dp(8);
            presetRow.addView(b, bp);
        }
        presetCard.addView(presetRow, prp);
        col.addView(presetCard);

        // Card 2: scrim / dim level
        LinearLayout dimCard = new LinearLayout(this);
        dimCard.setOrientation(LinearLayout.VERTICAL);
        dimCard.setBackground(rounded(SUBCARD, 14));
        dimCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams dcp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dcp.topMargin = dp(12);
        dimCard.setLayoutParams(dcp);
        dimCard.addView(label("Затемнение поверх обоев", 20, TEXT, true));

        final int[] dimVals = { 0, 25, 45, 65 };
        final Button[] dimBtns = new Button[dimVals.length];
        LinearLayout dimRow = new LinearLayout(this);
        dimRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams drp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        drp.topMargin = dp(10);
        for (int i = 0; i < dimVals.length; i++) {
            final int dv = dimVals[i];
            Button b = actionButton(dv + "%", BUTTON, TEXT, v -> {
                prefs.edit().putInt(KEY_WALLPAPER_DIM, dv).apply();
                applyWallpaper(false);
                syncModal();
            });
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            dimBtns[i] = b;
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) bp.leftMargin = dp(8);
            dimRow.addView(b, bp);
        }
        dimCard.addView(dimRow, drp);
        col.addView(dimCard);

        // Card 3: QR code phone upload over Wi-Fi
        LinearLayout qrCard = new LinearLayout(this);
        qrCard.setOrientation(LinearLayout.VERTICAL);
        qrCard.setBackground(rounded(SUBCARD, 14));
        qrCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams qcp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qcp.topMargin = dp(12);
        qrCard.setLayoutParams(qcp);
        qrCard.addView(label("Загрузить фото с телефона (QR-код)", 20, TEXT, true));

        LinearLayout qrRow = new LinearLayout(this);
        qrRow.setOrientation(LinearLayout.HORIZONTAL);
        qrRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams qrp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qrp.topMargin = dp(10);

        final ImageView qrImg = new ImageView(this);
        qrImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImg.setBackground(rounded(Color.WHITE, 12));
        qrImg.setPadding(dp(6), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams qip = new LinearLayout.LayoutParams(dp(176), dp(176));
        qip.rightMargin = dp(18);
        qrRow.addView(qrImg, qip);

        LinearLayout qrInfo = new LinearLayout(this);
        qrInfo.setOrientation(LinearLayout.VERTICAL);
        final TextView qrUrlTv = label("Запуск сервера...", 20, ACCENT, true);
        final TextView qrHintTv = label(
                "1. Подключите машину и телефон к одному Wi-Fi (например, к точке доступа iPhone).\n"
                        + "2. Отсканируйте QR-код камерой телефона.\n"
                        + "3. Выберите фото — оно сразу установится на фон и сохранится в списке ниже.",
                15, MUTED, false);
        qrHintTv.setPadding(0, dp(6), 0, 0);
        qrInfo.addView(qrUrlTv);
        qrInfo.addView(qrHintTv);
        qrRow.addView(qrInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        qrCard.addView(qrRow, qrp);
        col.addView(qrCard);

        // Card 4: saved & /sdcard images with Apply + Delete buttons
        LinearLayout customCard = new LinearLayout(this);
        customCard.setOrientation(LinearLayout.VERTICAL);
        customCard.setBackground(rounded(SUBCARD, 14));
        customCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams ccp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ccp.topMargin = dp(12);
        customCard.setLayoutParams(ccp);

        LinearLayout hdrRow = new LinearLayout(this);
        hdrRow.setOrientation(LinearLayout.HORIZONTAL);
        hdrRow.setGravity(Gravity.CENTER_VERTICAL);
        hdrRow.addView(label("Сохранённые изображения", 20, TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final LinearLayout fileList = new LinearLayout(this);
        fileList.setOrientation(LinearLayout.VERTICAL);

        Button scanBtn = actionButton("Обновить список", BUTTON, TEXT,
                v -> populateLocalWallpapers(fileList));
        scanBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        hdrRow.addView(scanBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        customCard.addView(hdrRow);

        final TextView statusTv = label("", 16, MUTED, false);
        statusTv.setPadding(0, dp(4), 0, dp(8));
        customCard.addView(statusTv);

        customCard.addView(fileList);
        col.addView(customCard);

        modalSyncers.add(() -> {
            String cur = prefs.getString(KEY_WALLPAPER, "default");
            for (int i = 0; i < presetIds.length; i++) {
                boolean active = presetIds[i].equals(cur);
                presetBtns[i].setBackground(rounded(active ? ACCENT : BUTTON, 10));
                presetBtns[i].setTextColor(active ? Color.BLACK : TEXT);
            }
            int dim = prefs.getInt(KEY_WALLPAPER_DIM, 25);
            for (int i = 0; i < dimVals.length; i++) {
                boolean active = dimVals[i] == dim;
                dimBtns[i].setBackground(rounded(active ? ACCENT : BUTTON, 10));
                dimBtns[i].setTextColor(active ? Color.BLACK : TEXT);
            }
            if (!wallpaperStatusMsg.isEmpty()) {
                statusTv.setText(wallpaperStatusMsg);
                statusTv.setTextColor(wallpaperStatusMsg.contains("установлены") || wallpaperStatusMsg.contains("Удалён") ? GOOD : ACCENT);
            } else if ("custom".equals(cur)) {
                statusTv.setText("Активны пользовательские обои");
                statusTv.setTextColor(GOOD);
            } else {
                statusTv.setText("Фото из QR-загрузки и папок /sdcard/Pictures, Download, DCIM, Wallpapers:");
                statusTv.setTextColor(MUTED);
            }
            if (modalOpen && activeSettingsTab == 1) {
                ensureWallpaperServerStarted();
                String url = WallpaperServer.findLocalUrl();
                if (url != null) {
                    qrUrlTv.setText(url);
                    qrUrlTv.setTextColor(ACCENT);
                    if (!url.equals(lastQrUrl) || qrBitmap == null) {
                        lastQrUrl = url;
                        if (qrBitmap != null && !qrBitmap.isRecycled()) qrBitmap.recycle();
                        qrBitmap = QrCode.render(url, dp(164));
                        qrImg.setImageBitmap(qrBitmap);
                    }
                    qrImg.setVisibility(View.VISIBLE);
                } else {
                    qrUrlTv.setText("Нет Wi-Fi подключения");
                    qrUrlTv.setTextColor(MUTED);
                    qrImg.setVisibility(View.GONE);
                }
                populateLocalWallpapers(fileList);
            } else if (wallpaperServer != null && wallpaperServer.isRunning()) {
                wallpaperServer.stop();
            }
        });

        scroll.addView(col);
        return scroll;
    }

    private void ensureWallpaperServerStarted() {
        if (wallpaperServer == null) {
            wallpaperServer = new WallpaperServer(this, savedFile -> ui.post(() -> applyLocalFileWallpaper(savedFile)));
        }
        wallpaperServer.start();
    }

    private void openWallpaperPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            startActivityForResult(intent, REQ_PICK_WALLPAPER);
        } catch (Throwable t) {
            try {
                Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                fallback.setType("image/*");
                startActivityForResult(Intent.createChooser(fallback, "Выберите обои"), REQ_PICK_WALLPAPER);
            } catch (Throwable t2) {
                wallpaperStatusMsg = "Галерея недоступна — положите фото в /sdcard/Pictures";
                if (modalOpen) syncModal();
            }
        }
    }

    private void populateLocalWallpapers(LinearLayout list) {
        list.removeAllViews();
        boolean hasStorage = checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        if (!hasStorage) {
            Button grantBtn = actionButton("Разрешить доступ к памяти ГУ (/sdcard)", BUTTON, ACCENT,
                    v -> requestPermissions(new String[]{
                            Manifest.permission.READ_EXTERNAL_STORAGE,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE
                    }, REQ_STORAGE_PERM));
            grantBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
            glp.bottomMargin = dp(8);
            list.addView(grantBtn, glp);
        }
        List<File> found = findLocalImages(hasStorage);
        if (found.isEmpty()) {
            TextView empty = label("Пока нет изображений. Отсканируйте QR-код выше или скопируйте фото в /sdcard/Pictures.", 15, MUTED, false);
            empty.setPadding(0, dp(6), 0, dp(4));
            list.addView(empty);
            return;
        }
        String curPath = prefs.getString("wallpaper_src_name", "");
        boolean isCustom = "custom".equals(prefs.getString(KEY_WALLPAPER, "default"));
        File appWpDir = new File(getFilesDir(), "wallpapers");
        for (final File f : found) {
            boolean sel = isCustom && f.getAbsolutePath().equals(curPath);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(rounded(sel ? 0x33FF8A3D : BUTTON, 10));
            row.setPadding(dp(14), dp(10), dp(14), dp(10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(6);
            row.setLayoutParams(rlp);

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.addView(label((sel ? "● " : "") + f.getName(), 18, sel ? ACCENT : TEXT, sel));
            File parent = f.getParentFile();
            String folderLabel = (parent != null && parent.equals(appWpDir))
                    ? "Загружено с телефона"
                    : (parent != null ? parent.getName() : "");
            String sub = folderLabel + "  •  " + Math.max(1, f.length() / 1024) + " КБ";
            info.addView(label(sub, 14, MUTED, false));
            row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button useBtn = actionButton("Применить", sel ? ACCENT : SUBCARD, sel ? Color.BLACK : TEXT,
                    v -> applyLocalFileWallpaper(f));
            useBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            useBtn.setPadding(dp(14), 0, dp(14), 0);
            row.addView(useBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));

            Button delBtn = actionButton("Удалить", 0x33E5604D, BAD,
                    v -> deleteLocalWallpaper(f, list));
            delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            delBtn.setPadding(dp(12), 0, dp(12), 0);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            dlp.leftMargin = dp(8);
            row.addView(delBtn, dlp);

            row.setOnClickListener(v -> applyLocalFileWallpaper(f));
            list.addView(row);
        }
    }

    private void deleteLocalWallpaper(final File file, final LinearLayout list) {
        boolean deleted = file.delete();
        if (deleted) {
            String curPath = prefs.getString("wallpaper_src_name", "");
            if (file.getAbsolutePath().equals(curPath)
                    && "custom".equals(prefs.getString(KEY_WALLPAPER, "default"))) {
                new File(getFilesDir(), CUSTOM_WALLPAPER_FILE).delete();
                prefs.edit().putString(KEY_WALLPAPER, "default").remove("wallpaper_src_name").apply();
                applyWallpaper(true);
            }
            wallpaperStatusMsg = "Удалён файл: " + file.getName();
        } else {
            wallpaperStatusMsg = "Не удалось удалить " + file.getName() + " (нет прав на запись)";
        }
        if (modalOpen) syncModal();
        else populateLocalWallpapers(list);
    }

    private void applyLocalFileWallpaper(final File file) {
        wallpaperStatusMsg = "Применение " + file.getName() + "...";
        if (modalOpen) syncModal();
        io.execute(() -> {
            boolean ok = importWallpaperFromFile(file);
            ui.post(() -> {
                if (ok) {
                    prefs.edit()
                            .putString(KEY_WALLPAPER, "custom")
                            .putString("wallpaper_src_name", file.getAbsolutePath())
                            .apply();
                    wallpaperStatusMsg = "Обои установлены: " + file.getName();
                    applyWallpaper(true);
                } else {
                    wallpaperStatusMsg = "Не удалось открыть " + file.getName();
                }
                if (modalOpen) syncModal();
            });
        });
    }

    private List<File> findLocalImages(boolean includeSdcard) {
        List<File> out = new ArrayList<>();
        // 1. App-local wallpapers uploaded via QR Wi-Fi server
        File appDir = new File(getFilesDir(), "wallpapers");
        collectImagesFromDir(appDir, out, 25);
        // 2. Public /sdcard directories (if permission granted)
        if (includeSdcard) {
            File sd = Environment.getExternalStorageDirectory();
            if (sd != null) {
                String[] dirs = { "Wallpapers", "DriveAssist", "Pictures", "Download", "DCIM", "DCIM/Camera" };
                for (String d : dirs) {
                    collectImagesFromDir(new File(sd, d), out, 25);
                    if (out.size() >= 25) break;
                }
            }
        }
        return out;
    }

    private static void collectImagesFromDir(File dir, List<File> out, int limit) {
        if (dir == null || !dir.isDirectory() || out.size() >= limit) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (File f : files) {
            if (!f.isFile()) continue;
            String name = f.getName().toLowerCase(Locale.ENGLISH);
            if (name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") || name.endsWith(".webp")) {
                out.add(f);
                if (out.size() >= limit) return;
            }
        }
    }

    private boolean importWallpaperFromUri(Uri uri) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return false;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, 1920, 1080);
            Bitmap bmp;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return false;
                bmp = BitmapFactory.decodeStream(is, null, opts);
            }
            return saveWallpaperBitmap(bmp);
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean importWallpaperFromFile(File file) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, 1920, 1080);
            Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            return saveWallpaperBitmap(bmp);
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean saveWallpaperBitmap(Bitmap bmp) {
        if (bmp == null) return false;
        File dst = new File(getFilesDir(), CUSTOM_WALLPAPER_FILE);
        try (FileOutputStream fos = new FileOutputStream(dst)) {
            boolean ok = bmp.compress(Bitmap.CompressFormat.JPEG, 90, fos);
            fos.flush();
            return ok;
        } catch (Throwable t) {
            return false;
        } finally {
            bmp.recycle();
        }
    }

    private static int computeSampleSize(int w, int h, int maxW, int maxH) {
        int s = 1;
        while ((w / s) > maxW * 2 || (h / s) > maxH * 2) s *= 2;
        return s;
    }

    private void applyWallpaper(boolean rebuildCards) {
        String spec = prefs.getString(KEY_WALLPAPER, "default");
        int dimPct = prefs.getInt(KEY_WALLPAPER_DIM, 25);

        if (wallpaperBitmap != null && !wallpaperBitmap.isRecycled()) {
            wallpaperView.setImageDrawable(null);
            wallpaperBitmap.recycle();
            wallpaperBitmap = null;
        }

        boolean hasFancyBg = false;
        if ("custom".equals(spec)) {
            File f = new File(getFilesDir(), CUSTOM_WALLPAPER_FILE);
            if (f.isFile()) {
                try (FileInputStream fis = new FileInputStream(f)) {
                    wallpaperBitmap = BitmapFactory.decodeStream(fis);
                } catch (Throwable ignored) { }
            }
            if (wallpaperBitmap != null) {
                wallpaperView.setBackground(null);
                wallpaperView.setImageBitmap(wallpaperBitmap);
                hasFancyBg = true;
            } else {
                wallpaperView.setImageDrawable(null);
                wallpaperView.setBackgroundColor(BG);
            }
        } else if ("ocean".equals(spec)) {
            wallpaperView.setImageDrawable(null);
            wallpaperView.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF0A192F, 0xFF112D4E, 0xFF0F4C5C}));
            hasFancyBg = true;
        } else if ("aurora".equals(spec)) {
            wallpaperView.setImageDrawable(null);
            wallpaperView.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF0B1F1E, 0xFF123C3B, 0xFF1B2B4B}));
            hasFancyBg = true;
        } else if ("sunset".equals(spec)) {
            wallpaperView.setImageDrawable(null);
            wallpaperView.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF1F1222, 0xFF3E1F31, 0xFF5A2E1F}));
            hasFancyBg = true;
        } else {
            wallpaperView.setImageDrawable(null);
            wallpaperView.setBackgroundColor(BG);
        }

        int alpha = hasFancyBg ? Math.round(255f * (Math.max(0, Math.min(80, dimPct)) / 100f)) : 0;
        wallpaperScrim.setBackgroundColor(Color.argb(alpha, 0, 0, 0));

        boolean prev = DashboardWidgets.wallpaperActive;
        DashboardWidgets.wallpaperActive = hasFancyBg;
        if (rebuildCards && prev != hasFancyBg) {
            rebuildGrid();
        }
    }

    private View buildCarplaySettingsPage() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, dp(6), dp(12));
        col.addView(label("Apple CarPlay & Android Auto", 24, TEXT, true));
        col.addView(buildWirelessCarplayCard());
        col.addView(buildCarplayDevicePickerCard());
        scroll.addView(col);
        return scroll;
    }

    private View buildSystemSettingsPage() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, dp(6), dp(12));
        col.addView(label("Система и шторка", 24, TEXT, true));
        col.addView(buildHomeToggleCard());
        col.addView(buildOverlayTogglesCard());
        scroll.addView(col);
        return scroll;
    }

    private View buildWidgetPickerRow(WidgetDef def) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(SUBCARD, 14));
        box.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        box.setLayoutParams(lp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(label(def.title, 21, TEXT, true));
        txt.addView(label(def.desc, 15, MUTED, false));
        top.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Switch sw = new Switch(this);
        top.addView(sw);
        box.addView(top);

        final LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(0, dp(8), 0, 0);

        final int[][] dims = def.sizes;
        final Button[] sBtns = new Button[dims.length];
        for (int i = 0; i < dims.length; i++) {
            final int sx = dims[i][0], sy = dims[i][1];
            Button b = actionButton(sx + "×" + sy, BUTTON, TEXT,
                    v -> saveSpecs(DashboardGrid.upsert(currentSpecs, def.id, sx, sy)));
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            b.setPadding(dp(10), 0, dp(10), 0);
            sBtns[i] = b;
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(40), 1f);
            sp.setMargins(dp(2), 0, dp(2), 0);
            controls.addView(b, sp);
        }
        box.addView(controls);

        sw.setOnCheckedChangeListener((v, checked) -> {
            if (updatingControls) return;
            if (checked) saveSpecs(DashboardGrid.upsert(currentSpecs, def.id, def.defaultSpanX, def.defaultSpanY));
            else saveSpecs(DashboardGrid.remove(currentSpecs, def.id));
        });

        modalSyncers.add(() -> {
            Placed placed = null;
            for (Placed p : activePlaced) {
                if (p.id.equals(def.id)) { placed = p; break; }
            }
            boolean on = placed != null;
            sw.setChecked(on);
            controls.setVisibility(on ? View.VISIBLE : View.GONE);
            if (placed != null) {
                for (int i = 0; i < dims.length; i++) {
                    boolean active = placed.spanX == dims[i][0] && placed.spanY == dims[i][1];
                    sBtns[i].setBackground(rounded(active ? ACCENT : BUTTON, 8));
                    sBtns[i].setTextColor(active ? Color.BLACK : TEXT);
                }
            }
        });
        return box;
    }

    private View buildHomeToggleCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(SUBCARD, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        box.setLayoutParams(lp);

        final Switch homeSw = new Switch(this);
        homeSw.setText("Перехватывать кнопку «Главная» (HOME)");
        homeSw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        homeSw.setTextColor(TEXT);
        box.addView(homeSw);

        final TextView note = label("", 16, MUTED, false);
        note.setPadding(0, dp(6), 0, dp(10));
        box.addView(note);

        final Button chooseBtn = actionButton("Выбрать лаунчер в Android", BUTTON, TEXT,
                v -> openSystemHomeChooser());
        chooseBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        box.addView(chooseBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        homeSw.setOnCheckedChangeListener((v, checked) -> {
            if (updatingControls) return;
            setHomeAliasEnabled(checked);
            syncModal();
        });

        modalSyncers.add(() -> {
            boolean on = isHomeAliasEnabled();
            homeSw.setChecked(on);
            note.setText(on
                    ? "Включено: нажмите «Выбрать лаунчер», чтобы привязать кнопку «Главная»."
                    : "Выключено: кнопка «Главная» всегда ведёт на штатный экран Geely.");
            chooseBtn.setEnabled(on);
            chooseBtn.setAlpha(on ? 1f : 0.45f);
        });
        return box;
    }

    private View buildWirelessCarplayCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(SUBCARD, 14));
        box.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);

        final Switch cpSw = new Switch(this);
        cpSw.setText("Беспроводной CarPlay (без провода)");
        cpSw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        cpSw.setTextColor(TEXT);
        box.addView(cpSw);

        final TextView note = label("", 16, MUTED, false);
        note.setPadding(0, dp(8), 0, dp(12));
        box.addView(note);

        final Button connectBtn = actionButton("Подключить CarPlay сейчас", ACCENT, Color.BLACK,
                v -> connectWirelessNow(null));
        connectBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        box.addView(connectBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        cpSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) setWirelessCarplay(checked);
        });

        modalSyncers.add(() -> {
            boolean on = lastStatus != null && lastStatus.getBoolean("cp_wireless", false);
            cpSw.setChecked(on);
            if (!lastCpWirelessMsg.isEmpty()) {
                note.setText("Статус: " + lastCpWirelessMsg);
                note.setTextColor(lastCpWirelessMsg.startsWith("ok") || lastCpWirelessMsg.startsWith("target=") ? GOOD : ACCENT);
            } else {
                note.setText(on
                        ? "Включено: автоподключение при пробуждении машины и подключении iPhone по Bluetooth."
                        : "Включает беспроводной CarPlay (5 ГГц точка доступа + Bonjour-мост). Проводной CarPlay тоже поддерживается.");
                note.setTextColor(MUTED);
            }
        });
        return box;
    }

    private String lastRenderedBtDevices = null;
    private String lastRenderedTargetMac = null;

    private View buildCarplayDevicePickerCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(SUBCARD, 14));
        box.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        box.setLayoutParams(lp);

        box.addView(label("Устройство для запуска CarPlay", 21, TEXT, true));
        TextView hint = label("Выберите телефон, на который запускать беспроводной CarPlay (или «Авто» — любой подключённый по Bluetooth).", 15, MUTED, false);
        hint.setPadding(0, dp(4), 0, dp(10));
        box.addView(hint);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        box.addView(list);

        modalSyncers.add(() -> {
            String encoded = lastStatus != null ? lastStatus.getString("cp_bt_devices", "") : "";
            String target = lastStatus != null ? lastStatus.getString("cp_target_mac", "") : "";
            if (encoded == null) encoded = "";
            if (target == null) target = "";
            if (encoded.equals(lastRenderedBtDevices) && target.equals(lastRenderedTargetMac)) {
                return;
            }
            lastRenderedBtDevices = encoded;
            lastRenderedTargetMac = target;
            list.removeAllViews();

            // Always show "Авто" option first
            list.addView(buildDeviceRow("Авто (подключённый по BT)", "", false, target.isEmpty()));

            if (!encoded.isEmpty()) {
                for (String entry : encoded.split(";")) {
                    String[] parts = entry.split("\\|");
                    if (parts.length < 2) continue;
                    String mac = parts[0].trim();
                    String name = parts[1].trim();
                    boolean connected = parts.length >= 3 && "1".equals(parts[2].trim());
                    boolean selected = !target.isEmpty() && target.equalsIgnoreCase(mac);
                    list.addView(buildDeviceRow(name, mac, connected, selected));
                }
            }
        });
        return box;
    }

    private View buildDeviceRow(String name, String mac, boolean connected, boolean selected) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(rounded(selected ? 0x33FF8A3D : BUTTON, 12));
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.addView(label((selected ? "● " : "") + name, 20, selected ? ACCENT : TEXT, selected));
        if (!mac.isEmpty()) {
            String sub = mac + (connected ? "  •  Подключён" : "  •  Не подключён");
            info.addView(label(sub, 15, connected ? GOOD : MUTED, false));
        }
        row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!mac.isEmpty()) {
            Button launchBtn = actionButton("Запустить", selected ? ACCENT : SUBCARD, selected ? Color.BLACK : TEXT,
                    v -> {
                        setWirelessTarget(mac);
                        connectWirelessNow(mac);
                    });
            launchBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            launchBtn.setPadding(dp(14), 0, dp(14), 0);
            row.addView(launchBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)));
        }

        row.setOnClickListener(v -> setWirelessTarget(mac));
        return row;
    }

    private View buildOverlayTogglesCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(SUBCARD, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);

        box.addView(label("Оверлей в шторке и внизу", 21, TEXT, true));
        addOverlaySwitch(box, "top_on", "Заряд и температура сверху");
        addOverlaySwitch(box, "w_on", "Кнопка Wi-Fi в шторке");
        addOverlaySwitch(box, "hvac_on", "Температура климата снизу");
        return box;
    }

    private void addOverlaySwitch(LinearLayout parent, String key, String title) {
        final Switch sw = new Switch(this);
        sw.setText(title);
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        sw.setTextColor(TEXT);
        sw.setPadding(0, dp(10), 0, dp(4));
        sw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) setOverlayFlag(key, checked);
        });
        parent.addView(sw);

        modalSyncers.add(() -> {
            boolean on = lastStatus == null || lastStatus.getInt("cfg_" + key, 1) == 1;
            sw.setChecked(on);
        });
    }

    private void openModal() {
        if (editMode) setEditMode(false);
        modalOpen = true;
        syncModal();
        modalBackdrop.setVisibility(View.VISIBLE);
    }

    private void closeModal() {
        modalOpen = false;
        modalBackdrop.setVisibility(View.GONE);
        if (wallpaperServer != null && wallpaperServer.isRunning()) {
            wallpaperServer.stop();
        }
    }

    private void syncModal() {
        updatingControls = true;
        for (Runnable r : modalSyncers) r.run();
        updatingControls = false;
    }

    // ---------------------------------------------------------------- UI helpers

    private int dp(int v) { return DashboardWidgets.dp(this, v); }
    private TextView label(String s, int sp, int color, boolean bold) { return DashboardWidgets.label(this, s, sp, color, bold); }
    private Button actionButton(String text, int bg, int fg, View.OnClickListener click) { return DashboardWidgets.actionButton(this, text, bg, fg, click); }
    private GradientDrawable rounded(int color, int radiusDp) { return DashboardWidgets.rounded(this, color, radiusDp); }
}

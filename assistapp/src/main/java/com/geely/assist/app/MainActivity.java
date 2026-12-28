package com.geely.assist.app;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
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
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.geely.assist.app.DashboardWidgets.Callbacks;
import com.geely.assist.app.DashboardWidgets.WidgetDef;
import com.geely.assist.app.DashboardWidgets.WidgetHolder;
import com.geely.assist.app.VectorIcons.Icon;
import com.geely.assist.app.VectorIcons.IconView;
import com.geely.assist.core.DashboardGrid;
import com.geely.assist.core.DashboardGrid.Placed;
import com.geely.assist.core.DashboardGrid.Spec;
import com.geely.assist.core.DashboardPages;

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
    private static final String KEY_PAGES = "pages_v1";
    private static final String KEY_WALLPAPER = "wallpaper_spec";
    private static final String KEY_WALLPAPER_DIM = "wallpaper_dim";
    private static final int REQ_PICK_WALLPAPER = 4001;
    private static final int REQ_STORAGE_PERM = 4002;
    private static final int REQ_BIND_APPWIDGET = 4003;
    private static final int REQ_CFG_APPWIDGET = 4004;
    private static final int APPWIDGET_HOST_ID = 0x4745454C;

    private android.appwidget.AppWidgetManager appWidgetManager;
    private android.appwidget.AppWidgetHost appWidgetHost;
    private int pendingAppWidgetId = -1;
    private int pendingWidgetSpanX = 3, pendingWidgetSpanY = 2;
    private static final long LONG_PRESS_MS = 1000L;
    private static final String CUSTOM_WALLPAPER_FILE = "custom_wallpaper.jpg";

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            refresh();
            ui.postDelayed(this, 400);
        }
    };

    private SharedPreferences prefs;
    private FrameLayout rootFrame;
    private ImageView wallpaperView;
    private View wallpaperScrim;
    private Bitmap wallpaperBitmap;
    private Bitmap qrBitmap;
    private WallpaperServer wallpaperServer;
    private SoundUploadServer soundUploadServer;
    private Bitmap soundQrBitmap;
    private String lastSoundQrUrl = "";
    private String soundStatusMsg = "";
    private String lastQrUrl = "";
    private String wallpaperStatusMsg = "";
    private LinearLayout editTopBar;
    private LinearLayout weightOverlay;
    private LinearLayout addPagePrompt;
    private GridCanvas gridArea;
    private LinearLayout pageBar;
    private TextView emptyHint;
    private final List<WidgetHolder> activeWidgets = new ArrayList<>();
    private final List<Placed> activePlaced = new ArrayList<>();
    private final List<View> slotViews = new ArrayList<>();
    private final List<View> slotEditBars = new ArrayList<>();
    private final List<View> slotBorders = new ArrayList<>();
    private final List<View> slotResizeHandles = new ArrayList<>();
    private final List<ObjectAnimator> jiggleAnims = new ArrayList<>();
    private DashboardPages.State pagesState;
    private int currentPage = 0;
    private boolean onVirtualAddPage = false;
    private boolean weightPanelOpen = false;
    private List<Spec> currentSpecs = new ArrayList<>();
    private Bundle lastStatus, lastSeat;

    private boolean editMode;
    private FrameLayout modalBackdrop;
    private boolean modalOpen;
    private final List<Runnable> modalSyncers = new ArrayList<>();
    private boolean updatingControls;
    private Boolean builtForDark = null;
    private boolean rebuildingUi = false;
    private int lastConfigNight = android.content.res.Configuration.UI_MODE_NIGHT_UNDEFINED;
    private String lastCpWirelessMsg = "";

    private static final String KEY_CLOUD_STATUS = "cloud_status";
    private static final String KEY_CLOUD_MSG = "cloud_message";
    private static final String KEY_CLOUD_VIN = "cloud_vin";
    private static final String KEY_USER_TRIM = "user_trim";
    private static final String KEY_OTA_NOTIF_VER = "ota_notif_ver";
    private static final String KEY_OTA_NOTIF_CNT = "ota_notif_cnt";
    private FrameLayout accessGateOverlay;
    private TextView gateTitleTv, gateMsgTv, gateVinTv, gateStatusTv;
    private Button gateTrimProBtn, gateTrimMaxBtn;
    private LinearLayout otaBanner;
    private TextView otaBannerTitleTv, otaBannerSubTv;
    private final Runnable hideOtaBannerRunnable = () -> {
        if (otaBanner != null) otaBanner.setVisibility(View.GONE);
    };
    private android.net.ConnectivityManager.NetworkCallback netCallback;
    private volatile boolean checkinBusy = false;
    private long lastCheckinMs = 0L;
    private String otaStatusText = "";
    private CloudClient.UpdateResult lastOtaResult = null;
    private volatile boolean otaInstalling = false;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Strings.load(prefs);
        AppTheme.load(prefs);
        syncSystemDarkFromConfig(getResources().getConfiguration(), false);
        try {
            appWidgetManager = android.appwidget.AppWidgetManager.getInstance(this);
            appWidgetHost = new android.appwidget.AppWidgetHost(this, APPWIDGET_HOST_ID) {
                @Override
                protected android.appwidget.AppWidgetHostView onCreateView(
                        Context context, int appWidgetId, android.appwidget.AppWidgetProviderInfo appWidget) {
                    return new ThemedAppWidgetHostView(context);
                }
            };
        } catch (Throwable ignored) { }
        pagesState = ensureSettingsWidgetPresent(pruneGhostWidgets(
                DashboardPages.decode(prefs.getString(KEY_PAGES, null), prefs.getString(KEY_WIDGETS, null))));
        currentPage = pagesState.homeIndex;
        currentSpecs = new ArrayList<>(pagesState.page(currentPage));
        buildContentTree();
        registerNetworkCheckinCallback();
        runCloudCheckin(true);
    }

    /** Removes obsolete/unrecognized widget specs (e.g. removed quick_actions or dead sysw IDs) that silently block grid cells. */
    private DashboardPages.State pruneGhostWidgets(DashboardPages.State state) {
        DashboardPages.State cur = state;
        boolean changed = false;
        for (int i = 0; i < cur.count(); i++) {
            List<Spec> orig = cur.page(i);
            List<Spec> clean = new ArrayList<>(orig.size());
            for (Spec s : orig) {
                if (isKnownWidgetSpec(s.id)) {
                    clean.add(s);
                } else {
                    changed = true;
                }
            }
            if (clean.size() != orig.size()) {
                cur = DashboardPages.updatePage(cur, i, clean);
            }
        }
        if (changed) {
            prefs.edit().putString(KEY_PAGES, DashboardPages.encode(cur)).apply();
        }
        return cur;
    }

    private boolean isKnownWidgetSpec(String id) {
        if (id == null || id.isEmpty()) return false;
        if (DashboardWidgets.findDef(id) != null) return true;
        if (id.startsWith("sysw_") && appWidgetManager != null) {
            try {
                int wid = Integer.parseInt(id.substring(5));
                return appWidgetManager.getAppWidgetInfo(wid) != null;
            } catch (Throwable ignored) { }
        }
        return false;
    }

    @Override protected void onStart() {
        super.onStart();
        if (appWidgetHost != null) {
            try { appWidgetHost.startListening(); } catch (Throwable ignored) { }
        }
    }

    @Override protected void onStop() {
        if (appWidgetHost != null) {
            try { appWidgetHost.stopListening(); } catch (Throwable ignored) { }
        }
        super.onStop();
    }

    /** Ensures at least one screen has the non-removable "settings" widget so the user is never locked out. */
    private DashboardPages.State ensureSettingsWidgetPresent(DashboardPages.State state) {
        for (int i = 0; i < state.count(); i++) {
            for (Spec s : state.page(i)) {
                if ("settings".equals(s.id)) return state;
            }
        }
        List<Spec> homeSpecs = new ArrayList<>(state.page(state.homeIndex));
        homeSpecs.add(new Spec("settings", 9, 4, 1, 1));
        DashboardPages.State updated = DashboardPages.updatePage(state, state.homeIndex, homeSpecs);
        prefs.edit().putString(KEY_PAGES, DashboardPages.encode(updated)).apply();
        return updated;
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (modalOpen) closeModal();
        if (editMode) setEditMode(false);
        if (pagesState != null && (onVirtualAddPage || currentPage != pagesState.homeIndex)) {
            onVirtualAddPage = false;
            switchToPage(pagesState.homeIndex, 0);
        }
    }

    private void buildContentTree() {
        rebuildingUi = true;
        try {
            AppTheme.resolve();
            builtForDark = AppTheme.dark;
            stopJiggleAnimations();
            modalSyncers.clear();
            lastRenderedBtDevices = null;
            lastRenderedTargetMac = null;
            lastQrUrl = "";

        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(AppTheme.bg);

        wallpaperView = new ImageView(this);
        wallpaperView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        rootFrame.addView(wallpaperView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        wallpaperScrim = new View(this);
        rootFrame.addView(wallpaperScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Apply wallpaper BEFORE building Settings modal and widget grid so AppTheme.wallpaperActive
        // and blurredWallpaper are immediately up-to-date for every card and slider.
        applyWallpaper(false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(14), dp(22), dp(10));
        root.setClipChildren(false);
        root.setClipToPadding(false);

        // Floating edit-mode top toolbar (hidden in normal mode — zero header clutter!)
        editTopBar = buildEditTopBar();
        editTopBar.setVisibility(editMode ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams etp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etp.bottomMargin = dp(8);
        root.addView(editTopBar, etp);

        gridArea = new GridCanvas(this);
        gridArea.setClipChildren(false);
        gridArea.setClipToPadding(false);
        gridArea.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if ((r - l) != (or - ol) || (b - t) != (ob - ot)) layoutWidgets();
        });

        emptyHint = label("Пустой экран — нажмите иконку «Настройки», чтобы добавить виджеты", 24, AppTheme.text, true);
        emptyHint.setShadowLayer(dp(4), 0, dp(2), 0xAA000000);
        emptyHint.setGravity(Gravity.CENTER);
        gridArea.addView(emptyHint, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        addPagePrompt = buildVirtualAddPagePrompt();
        addPagePrompt.setVisibility(View.GONE);
        gridArea.addView(addPagePrompt, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(gridArea, gp);

        pageBar = new LinearLayout(this);
        pageBar.setOrientation(LinearLayout.HORIZONTAL);
        pageBar.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        pbp.topMargin = dp(8);
        root.addView(pageBar, pbp);

        rootFrame.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Live translucent font/icon stroke width slider panel (shown from edit mode)
        weightOverlay = buildWeightSliderOverlay();
        weightOverlay.setVisibility(editMode && weightPanelOpen ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(dp(560), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        wlp.topMargin = dp(76);
        rootFrame.addView(weightOverlay, wlp);

        modalBackdrop = buildCustomizerModal();
        modalBackdrop.setVisibility(modalOpen ? View.VISIBLE : View.GONE);
        rootFrame.addView(modalBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        accessGateOverlay = buildAccessGateOverlay();
        rootFrame.addView(accessGateOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        otaBanner = buildOtaUpdateBanner();
        otaBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams obp = new FrameLayout.LayoutParams(
                dp(760), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        obp.topMargin = dp(20);
        rootFrame.addView(otaBanner, obp);

            setContentView(rootFrame);
            rebuildGrid();
            syncAccessGate();
            if (editMode) setEditMode(true);
            if (modalOpen) syncModal();
            Strings.translateTree(rootFrame);
        } finally {
            rebuildingUi = false;
        }
    }

    private void syncSystemDarkFromConfig(android.content.res.Configuration cfg, boolean rebuildIfChanged) {
        if (cfg == null) return;
        int night = cfg.uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        if (night == android.content.res.Configuration.UI_MODE_NIGHT_YES
                || night == android.content.res.Configuration.UI_MODE_NIGHT_NO) {
            lastConfigNight = night;
            boolean isDark = (night == android.content.res.Configuration.UI_MODE_NIGHT_YES);
            AppTheme.updateCarDark(isDark);
            if (rebuildIfChanged) {
                ensureThemeMatchesBuiltUi();
            }
        }
    }

    private void ensureThemeMatchesBuiltUi() {
        if (rebuildingUi) return;
        if (builtForDark == null || builtForDark != AppTheme.dark) {
            rebuildUiForTheme();
        }
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        syncSystemDarkFromConfig(newConfig, false);
        ui.post(this::ensureThemeMatchesBuiltUi);
    }

    private void rebuildUiForTheme() {
        if (rebuildingUi) return;
        buildContentTree();
    }

    @Override protected void onResume() {
        super.onResume();
        syncSystemDarkFromConfig(getResources().getConfiguration(), true);
        ui.post(poll);
        runCloudCheckin(false);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(poll);
        if (wallpaperServer != null) wallpaperServer.stop();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (netCallback != null) {
            try {
                android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                        getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(netCallback);
            } catch (Throwable ignored) { }
            netCallback = null;
        }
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
        if (boundMediaConn != null) {
            try { unbindService(boundMediaConn); } catch (Throwable ignored) { }
            boundMediaConn = null;
            boundMediaPkg = "";
        }
        super.onDestroy();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_BIND_APPWIDGET) {
            int id = data != null ? data.getIntExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, pendingAppWidgetId) : pendingAppWidgetId;
            if (resultCode == RESULT_OK && id >= 0) {
                finishAddSystemWidget(id, pendingWidgetSpanX, pendingWidgetSpanY);
            } else if (id >= 0 && appWidgetHost != null) {
                try { appWidgetHost.deleteAppWidgetId(id); } catch (Throwable ignored) { }
            }
            pendingAppWidgetId = -1;
            return;
        }
        if (requestCode == REQ_CFG_APPWIDGET) {
            int id = data != null ? data.getIntExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, pendingAppWidgetId) : pendingAppWidgetId;
            if (resultCode == RESULT_OK && id >= 0) {
                commitSystemWidgetToGrid(id, pendingWidgetSpanX, pendingWidgetSpanY);
            } else if (id >= 0 && appWidgetHost != null) {
                try { appWidgetHost.deleteAppWidgetId(id); } catch (Throwable ignored) { }
            }
            pendingAppWidgetId = -1;
            return;
        }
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

    // ---------------------------------------------------------------- edit toolbar, weight slider & virtual page

    private LinearLayout buildEditTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(AppTheme.cardDrawable(this,
                AppTheme.dark ? 0xBB161A20 : 0xE6FFFFFF, AppTheme.cardBorder, 14));
        bar.setPadding(dp(16), dp(8), dp(12), dp(8));

        int barFg = AppTheme.dark ? Color.WHITE : AppTheme.settingsText;
        int barBtnBg = AppTheme.dark ? 0x44FFFFFF : AppTheme.settingsRow;
        TextView info = label("Редактирование · свайп вправо добавляет экран", 18, barFg, false);
        bar.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button weightBtn = actionButton("Aa Толщина", weightPanelOpen ? AppTheme.accent : barBtnBg,
                weightPanelOpen ? Color.WHITE : barFg, v -> {
                    weightPanelOpen = !weightPanelOpen;
                    if (weightOverlay != null) {
                        weightOverlay.setVisibility(weightPanelOpen ? View.VISIBLE : View.GONE);
                    }
                    v.setBackground(rounded(weightPanelOpen ? AppTheme.accent : barBtnBg, 10));
                    ((Button) v).setTextColor(weightPanelOpen ? Color.WHITE : barFg);
                });
        weightBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        weightBtn.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams wbp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        wbp.rightMargin = dp(10);
        bar.addView(weightBtn, wbp);

        Button settingsBtn = actionButton("Настройки", barBtnBg, barFg, v -> openModal());
        settingsBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        settingsBtn.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams sbp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        sbp.rightMargin = dp(10);
        bar.addView(settingsBtn, sbp);

        Button doneBtn = actionButton("Готово ✓", AppTheme.GEELY_BLUE, Color.WHITE, v -> setEditMode(false));
        doneBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        doneBtn.setPadding(dp(18), 0, dp(18), 0);
        bar.addView(doneBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)));
        return bar;
    }

    private LinearLayout buildWeightSliderOverlay() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.cardDrawable(this,
                AppTheme.dark ? 0xCC161A20 : 0xECFFFFFF, AppTheme.cardBorder, 18));
        box.setPadding(dp(22), dp(14), dp(22), dp(16));
        box.setClickable(true);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(label("Ширина шрифта и линий иконок", 18,
                AppTheme.dark ? Color.WHITE : AppTheme.settingsText, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView pctTv = label(AppTheme.weightPct + "%", 18, AppTheme.accent, true);
        hdr.addView(pctTv);
        box.addView(hdr);

        SeekBar sb = AppTheme.createSlider(this);
        sb.setMax(100);
        sb.setProgress(AppTheme.weightPct);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                pctTv.setText(progress + "%");
                if (fromUser) {
                    AppTheme.setWeightPct(prefs, progress);
                    rebuildGrid();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(10);
        box.addView(sb, slp);
        return box;
    }

    private LinearLayout buildVirtualAddPagePrompt() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);

        TextView title = label("Добавить новый экран?", 28, AppTheme.text, true);
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView sub = label("Нажмите галочку, чтобы создать пустой экран, или свайпните обратно", 18, AppTheme.muted, false);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(8), 0, dp(22));
        box.addView(sub);

        Button confirmBtn = actionButton("✓  Создать экран", AppTheme.GEELY_BLUE, Color.WHITE, v -> {
            onVirtualAddPage = false;
            addNewPage();
        });
        confirmBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        confirmBtn.setPadding(dp(34), 0, dp(34), 0);
        box.addView(confirmBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(64)));
        return box;
    }

    private void setEditMode(boolean on) {
        editMode = on;
        if (!on) {
            weightPanelOpen = false;
            if (onVirtualAddPage) {
                onVirtualAddPage = false;
                rebuildGrid();
            }
        }
        if (editTopBar != null) editTopBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (weightOverlay != null) weightOverlay.setVisibility(on && weightPanelOpen ? View.VISIBLE : View.GONE);
        for (View b : slotEditBars) b.setVisibility(on ? View.VISIBLE : View.GONE);
        for (View border : slotBorders) border.setVisibility(on ? View.VISIBLE : View.GONE);
        for (View h : slotResizeHandles) h.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            startJiggleAnimations();
        } else {
            stopJiggleAnimations();
            render(lastStatus, lastSeat);
        }
        rebuildPageBar();
        gridArea.invalidate();
    }

    private void startJiggleAnimations() {
        stopJiggleAnimations();
        for (int i = 0; i < slotViews.size(); i++) {
            View v = slotViews.get(i);
            float amp = (i % 2 == 0) ? 1.15f : -1.15f;
            ObjectAnimator anim = ObjectAnimator.ofFloat(v, "rotation", -amp, amp);
            anim.setDuration(135L + (i % 3) * 18L);
            anim.setRepeatMode(ValueAnimator.REVERSE);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.start();
            jiggleAnims.add(anim);
        }
    }

    private void stopJiggleAnimations() {
        for (ObjectAnimator a : jiggleAnims) {
            a.cancel();
        }
        jiggleAnims.clear();
        for (View v : slotViews) {
            v.setRotation(0f);
        }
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

    @Override public void onOpenSettings() {
        openModal();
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

    @Override public void onStartVoice() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 1001);
            return;
        }
        Intent svc = new Intent(this, VoiceControlService.class);
        svc.setAction(VoiceControlService.ACTION_LISTEN);
        try {
            startForegroundService(svc);
        } catch (Throwable t) {
            try { startService(svc); } catch (Throwable ignored) { }
        }
    }

    @Override public void onToggleWiperService(boolean on) {
        if (editMode) return;
        io.execute(() -> {
            Bundle st = null;
            try {
                Bundle ex = new Bundle();
                ex.putBoolean("on", on);
                st = getContentResolver().call(HELPER, "wiper_service", on ? "1" : "0", ex);
            } catch (Throwable ignored) { }
            Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) {
                    String res = fSt.getString("wiper_result", "");
                    if ("not_parked".equals(res)) {
                        android.widget.Toast.makeText(this,
                                Strings.tr("Сервисный режим дворников доступен только в паркинге (P)"),
                                android.widget.Toast.LENGTH_SHORT).show();
                    } else if ("ok".equals(res)) {
                        android.widget.Toast.makeText(this,
                                Strings.tr(on ? "Дворники переведены в сервисный режим" : "Дворники возвращены в обычное положение"),
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                    render(fSt, null);
                }
            });
        });
    }

    @Override public void onOpenTrunk(String which) {
        if (editMode) return;
        io.execute(() -> {
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "trunk_open", which, null);
            } catch (RuntimeException ignored) { }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) {
                    String res = fSt.getString("trunk_result", "");
                    if ("not_in_park".equals(res)) {
                        android.widget.Toast.makeText(this, Strings.tr("Открытие багажника доступно только в P"),
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                    render(fSt, lastSeat);
                }
            });
        });
    }

    @Override public void onMediaCmd(String cmd) {
        io.execute(() -> {
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "media_cmd", cmd, null);
            } catch (RuntimeException ignored) { }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) render(fSt, lastSeat);
            });
        });
    }

    @Override public void onResetTrip() {
        io.execute(() -> {
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "trip_reset", null, null);
            } catch (RuntimeException ignored) { }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) render(fSt, lastSeat);
            });
        });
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
        setOverlayInt(key, on ? 1 : 0);
    }

    private void setOverlayInt(String key, int val) {
        io.execute(() -> {
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "overlay_set", key + "=" + val, null);
            } catch (RuntimeException ignored) { }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) render(fSt, lastSeat);
            });
        });
    }

    private void uploadCustomSound(String target, String fileName, byte[] data) {
        soundStatusMsg = "Сохраняем «" + fileName + "»...";
        if (modalOpen) syncModal();
        io.execute(() -> {
            Bundle ex = new Bundle();
            ex.putString("target", target);
            ex.putByteArray("data", data);
            ex.putString("name", fileName);
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "custom_sound_set", target, ex);
            } catch (RuntimeException e) {
                soundStatusMsg = "Ошибка: " + e.getMessage();
            }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null && fSt.getBoolean("write_ok", false)) {
                    String lbl = "avas".equals(target) ? "AVAS" : ("lock".equals(target) ? "Закрытие" : "Скорость");
                    soundStatusMsg = lbl + ": загружен «" + fileName + "»";
                    render(fSt, lastSeat);
                } else {
                    if (soundStatusMsg.startsWith("Сохраняем")) soundStatusMsg = "Не удалось сохранить файл";
                    if (modalOpen) syncModal();
                }
            });
        });
    }

    private void clearCustomSound(String target) {
        io.execute(() -> {
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "custom_sound_clear", target, null);
            } catch (RuntimeException ignored) { }
            final Bundle fSt = st;
            ui.post(() -> {
                soundStatusMsg = "Звук удалён";
                if (fSt != null) render(fSt, lastSeat);
            });
        });
    }

    private void testSpeedAlert() {
        io.execute(() -> {
            try {
                getContentResolver().call(HELPER, "speed_alert_test", null, null);
            } catch (RuntimeException ignored) { }
        });
    }

    private void testExternalSound(String target) {
        io.execute(() -> {
            try {
                getContentResolver().call(HELPER, "external_sound_test", target, null);
            } catch (RuntimeException ignored) { }
        });
    }

    @Override public void onApplySeat(String seat, int level) {
        if (editMode) return;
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

    @Override public void onOpenApps() {
        if (editMode) return;
        AppsAndFilesUi.showAppDrawer(this, io, new AppsAndFilesUi.Host() {
            @Override public void onRequestStoragePermission() {
                requestPermissions(new String[]{
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                }, REQ_STORAGE_PERM);
            }
            @Override public void onApplyWallpaperFile(File file) {
                applyLocalFileWallpaper(file);
            }
        });
    }

    @Override public void onOpenMediaSource() {
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 16));
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.setMinimumWidth(dp(420));

        box.addView(label("Источник звука", 23, AppTheme.settingsText, true));
        TextView sub = label("Выберите источник воспроизведения на ГУ", 15, AppTheme.settingsMuted, false);
        sub.setPadding(0, dp(4), 0, dp(14));
        box.addView(sub);

        String[][] sources = {
                { "Bluetooth музыка", "bt" },
                { "USB / Флешка", "usb" },
                { "Радио (FM)", "radio" }
        };
        for (final String[] src : sources) {
            Button b = actionButton(src[0], AppTheme.settingsRow, AppTheme.settingsText, v -> {
                dlg.dismiss();
                openAudioSource(src[1]);
            });
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
            b.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
            b.setPadding(dp(18), 0, dp(18), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
            lp.bottomMargin = dp(8);
            box.addView(b, lp);
        }

        Button close = actionButton("Закрыть", AppTheme.GEELY_BLUE, Color.WHITE, v -> dlg.dismiss());
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        clp.topMargin = dp(6);
        box.addView(close, clp);

        dlg.setContentView(box);
        dlg.show();
    }

    private void openAudioSource(String kind) {
        PackageManager pm = getPackageManager();
        String[] keywords;
        if ("radio".equals(kind)) {
            keywords = new String[] { "radio", "tuner", "fm" };
        } else if ("usb".equals(kind)) {
            keywords = new String[] { "usbmusic", "localmusic", "mediacenter", "music", "media" };
        } else {
            keywords = new String[] { "btmusic", "bluetooth", "mediacenter", "music", "media" };
        }
        try {
            Intent main = new Intent(Intent.ACTION_MAIN, null);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
            if (apps != null) {
                for (String kw : keywords) {
                    for (ResolveInfo ri : apps) {
                        if (ri.activityInfo == null) continue;
                        String pkg = ri.activityInfo.packageName.toLowerCase(Locale.US);
                        String act = ri.activityInfo.name.toLowerCase(Locale.US);
                        if (pkg.equals(getPackageName().toLowerCase(Locale.US))) continue;
                        if (pkg.contains(kw) || act.contains(kw)) {
                            Intent launch = new Intent(Intent.ACTION_MAIN);
                            launch.addCategory(Intent.CATEGORY_LAUNCHER);
                            launch.setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
                            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(launch);
                            return;
                        }
                    }
                }
            }
        } catch (Throwable ignored) { }
        android.widget.Toast.makeText(this,
                "Штатный источник не найден — откройте через «Приложения»",
                android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override public void onToggleHvac(String which, boolean on) {
        if (editMode) return;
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

    @Override public void onSetDriveMode(int mode) {
        io.execute(() -> {
            Bundle ex = new Bundle();
            ex.putInt("mode", mode);
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "drive_mode", String.valueOf(mode), ex);
            } catch (RuntimeException ignored) { }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) render(fSt, lastSeat);
            });
        });
    }

    @Override public void onSetRegenMode(int level) {
        io.execute(() -> {
            Bundle ex = new Bundle();
            ex.putInt("level", level);
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "regen_mode", String.valueOf(level), ex);
            } catch (RuntimeException ignored) { }
            final Bundle fSt = st;
            ui.post(() -> {
                if (fSt != null) render(fSt, lastSeat);
            });
        });
    }

    @Override public void onSetFanDirection(int mask) {
        io.execute(() -> {
            Bundle ex = new Bundle();
            ex.putInt("mask", mask);
            Bundle st = null;
            try {
                st = getContentResolver().call(HELPER, "fan_dir", String.valueOf(mask), ex);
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

    private String boundMediaPkg = "";
    private android.content.ServiceConnection boundMediaConn = null;

    private void syncMediaKeepAliveBind(Bundle status) {
        String wantPkg = "";
        if (status != null && status.getBoolean("media_playing", false)) {
            String p = status.getString("media_pkg", "");
            if (p != null && !p.isEmpty()
                    && !p.equals(getPackageName())
                    && !p.startsWith("com.android.")
                    && !p.startsWith("com.flyme.")
                    && !p.startsWith("com.geely.")
                    && !p.startsWith("com.ecarx.")
                    && !p.startsWith("com.njda.")) {
                wantPkg = p;
            }
        }
        if (wantPkg.equals(boundMediaPkg)) return;
        if (boundMediaConn != null) {
            try { unbindService(boundMediaConn); } catch (Throwable ignored) { }
            boundMediaConn = null;
            boundMediaPkg = "";
        }
        if (wantPkg.isEmpty()) return;
        try {
            Intent q = new Intent("android.media.browse.MediaBrowserService");
            q.setPackage(wantPkg);
            List<android.content.pm.ResolveInfo> svcs = getPackageManager().queryIntentServices(q, 0);
            if (svcs == null || svcs.isEmpty() || svcs.get(0).serviceInfo == null) return;
            Intent bind = new Intent("android.media.browse.MediaBrowserService");
            bind.setClassName(wantPkg, svcs.get(0).serviceInfo.name);
            android.content.ServiceConnection sc = new android.content.ServiceConnection() {
                @Override public void onServiceConnected(android.content.ComponentName n, android.os.IBinder b) { }
                @Override public void onServiceDisconnected(android.content.ComponentName n) { }
            };
            // Plain BIND_AUTO_CREATE from a TOP Activity gives adj=VISIBLE_APP_ADJ -> importance=200 (IMPORTANCE_VISIBLE),
            // which matches RecentUtils.getRunningApps() (checks == 100 || == 200, skipping 125 from BIND_IMPORTANT!).
            if (bindService(bind, sc, Context.BIND_AUTO_CREATE)) {
                boundMediaConn = sc;
                boundMediaPkg = wantPkg;
            }
        } catch (Throwable ignored) { }
    }

    private void render(Bundle status, Bundle seat) {
        if (seat != null) lastSeat = seat;
        if (status != null) {
            lastStatus = status;
            if (!rebuildingUi) {
                int uiNight = getResources().getConfiguration().uiMode
                        & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
                if (uiNight == android.content.res.Configuration.UI_MODE_NIGHT_UNDEFINED) {
                    uiNight = lastConfigNight;
                }
                boolean carDarkNow = (uiNight == android.content.res.Configuration.UI_MODE_NIGHT_YES)
                        || (uiNight != android.content.res.Configuration.UI_MODE_NIGHT_NO
                            && status.getBoolean("dark", true));
                AppTheme.updateCarDark(carDarkNow);
                if (builtForDark == null || builtForDark != AppTheme.dark) {
                    rebuildUiForTheme();
                    return;
                }
            }
        }

        for (WidgetHolder h : activeWidgets) h.bind(lastStatus, lastSeat);
        syncMediaKeepAliveBind(lastStatus);
        if (modalOpen) syncModal();
    }

    // ---------------------------------------------------------------- 10x5 grid & multi-page management

    private void savePagesState(DashboardPages.State next) {
        pagesState = next;
        currentPage = Math.max(0, Math.min(pagesState.count() - 1, currentPage));
        currentSpecs = new ArrayList<>(pagesState.page(currentPage));
        prefs.edit().putString(KEY_PAGES, DashboardPages.encode(pagesState)).apply();
        rebuildGrid();
        if (modalOpen) syncModal();
    }

    private void saveSpecs(List<Spec> specs) {
        savePagesState(DashboardPages.updatePage(pagesState, currentPage, specs));
    }

    private void switchToPage(int targetIdx, int slideDir) {
        if (pagesState == null) return;
        int clamped = Math.max(0, Math.min(pagesState.count() - 1, targetIdx));
        if (!onVirtualAddPage && clamped == currentPage) return;
        onVirtualAddPage = false;
        currentPage = clamped;
        currentSpecs = new ArrayList<>(pagesState.page(currentPage));
        rebuildGrid();
        animatePageSlide(slideDir);
        if (modalOpen) syncModal();
    }

    private void enterVirtualAddPage() {
        if (!editMode || pagesState.count() >= DashboardPages.MAX_PAGES) return;
        onVirtualAddPage = true;
        rebuildGrid();
        animatePageSlide(1);
    }

    private void animatePageSlide(int slideDir) {
        if (slideDir != 0 && gridArea != null) {
            gridArea.setTranslationX(slideDir * dp(64));
            gridArea.setAlpha(0.75f);
            gridArea.animate().translationX(0f).alpha(1f).setDuration(180L).start();
        }
    }

    private void moveCurrentPage(int delta) {
        int target = currentPage + delta;
        if (target < 0 || target >= pagesState.count()) return;
        DashboardPages.State next = DashboardPages.movePage(pagesState, currentPage, target);
        currentPage = target;
        savePagesState(next);
    }

    private void addNewPage() {
        if (pagesState.count() >= DashboardPages.MAX_PAGES) return;
        DashboardPages.State next = DashboardPages.addPage(pagesState);
        currentPage = next.count() - 1;
        savePagesState(next);
    }

    private void removeCurrentPage() {
        if (!DashboardPages.canRemovePage(pagesState, currentPage)) {
            String msg = pagesState.count() <= 1
                    ? "Нельзя удалить единственный экран."
                    : "Нельзя удалить этот экран, потому что на нём остался последний виджет «Настройки». Сначала добавьте «Настройки» на другой экран.";
            showSettingsInfo("Удаление экрана", msg);
            android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        int idx = currentPage;
        DashboardPages.State next = DashboardPages.removePage(pagesState, idx);
        currentPage = Math.max(0, Math.min(next.count() - 1, idx));
        savePagesState(next);
    }

    private void makeCurrentPageHome() {
        savePagesState(DashboardPages.setHome(pagesState, currentPage));
    }

    private void rebuildPageBar() {
        if (pageBar == null || pagesState == null) return;
        pageBar.removeAllViews();
        int count = pagesState.count();

        if (editMode && !onVirtualAddPage) {
            // Reorder current screen left/right + set home
            if (count > 1) {
                Button leftBtn = actionButton("←", 0x44FFFFFF, Color.WHITE, v -> moveCurrentPage(-1));
                leftBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                leftBtn.setPadding(dp(12), 0, dp(12), 0);
                leftBtn.setEnabled(currentPage > 0);
                leftBtn.setAlpha(currentPage > 0 ? 1f : 0.35f);
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
                llp.rightMargin = dp(6);
                pageBar.addView(leftBtn, llp);

                Button rightBtn = actionButton("→", 0x44FFFFFF, Color.WHITE, v -> moveCurrentPage(1));
                rightBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                rightBtn.setPadding(dp(12), 0, dp(12), 0);
                rightBtn.setEnabled(currentPage + 1 < count);
                rightBtn.setAlpha(currentPage + 1 < count ? 1f : 0.35f);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
                rlp.rightMargin = dp(12);
                pageBar.addView(rightBtn, rlp);
            }

            boolean isHome = (currentPage == pagesState.homeIndex);
            Button homeSetBtn = actionButton(isHome ? "⌂ Главный" : "Сделать главным",
                    isHome ? AppTheme.GEELY_BLUE : 0x38FFFFFF,
                    Color.WHITE,
                    v -> makeCurrentPageHome());
            homeSetBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            homeSetBtn.setPadding(dp(14), 0, dp(14), 0);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
            hlp.rightMargin = dp(12);
            pageBar.addView(homeSetBtn, hlp);
        }

        // Page indicator dots (home screen shows ⌂; optional to tap, swipe always works)
        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        for (int i = 0; i < count; i++) {
            final int idx = i;
            boolean active = (!onVirtualAddPage && i == currentPage);
            boolean isHome = (i == pagesState.homeIndex);
            if (isHome) {
                TextView homeDot = label("⌂", active ? 22 : 18,
                        active ? AppTheme.accent : AppTheme.muted, true);
                homeDot.setGravity(Gravity.CENTER);
                homeDot.setPadding(dp(8), 0, dp(8), 0);
                homeDot.setOnClickListener(v -> switchToPage(idx, idx > currentPage ? 1 : -1));
                dots.addView(homeDot, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
            } else {
                View dot = new View(this);
                dot.setBackground(rounded(active ? AppTheme.accent : AppTheme.muted, 8));
                dot.setAlpha(active ? 1f : 0.45f);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        dp(active ? 26 : 10), dp(10));
                dlp.setMargins(dp(6), 0, dp(6), 0);
                dot.setOnClickListener(v -> switchToPage(idx, idx > currentPage ? 1 : -1));
                dots.addView(dot, dlp);
            }
        }
        if (editMode && count < DashboardPages.MAX_PAGES) {
            TextView plusDot = label("+", onVirtualAddPage ? 24 : 20,
                    onVirtualAddPage ? AppTheme.accent : AppTheme.muted, true);
            plusDot.setGravity(Gravity.CENTER);
            plusDot.setPadding(dp(10), 0, dp(10), 0);
            plusDot.setOnClickListener(v -> enterVirtualAddPage());
            dots.addView(plusDot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        }
        pageBar.addView(dots);

        if (editMode && !onVirtualAddPage && count > 1) {
            Button delBtn = actionButton("Удалить экран", AppTheme.badBg, AppTheme.bad,
                    v -> removeCurrentPage());
            delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            delBtn.setPadding(dp(14), 0, dp(14), 0);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
            dlp.leftMargin = dp(12);
            pageBar.addView(delBtn, dlp);
        }

        // Hide dots bar only if 1 page and not in edit mode to keep dashboard clean
        pageBar.setVisibility((count > 1 || editMode) ? View.VISIBLE : View.GONE);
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
        stopJiggleAnimations();
        gridArea.cancelDrag();
        gridArea.removeAllViews();
        gridArea.addView(emptyHint, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        gridArea.addView(addPagePrompt, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        activeWidgets.clear();
        activePlaced.clear();
        slotViews.clear();
        slotEditBars.clear();
        slotBorders.clear();
        slotResizeHandles.clear();

        if (onVirtualAddPage) {
            emptyHint.setVisibility(View.GONE);
            addPagePrompt.setVisibility(View.VISIBLE);
            rebuildPageBar();
            return;
        }
        addPagePrompt.setVisibility(View.GONE);

        List<Placed> placed = DashboardGrid.place(currentSpecs);
        emptyHint.setVisibility(placed.isEmpty() ? View.VISIBLE : View.GONE);

        for (Placed p : placed) {
            WidgetHolder holder = p.id.startsWith("sysw_")
                    ? createSystemWidgetHolder(p)
                    : DashboardWidgets.create(this, p, this);
            if (holder == null) continue;
            if (!p.id.startsWith("sysw_") && holder.root().isClickable()) {
                AppTheme.attachPressScale(holder.root(), 1.045f);
            }
            FrameLayout slot = wrapSlot(p, holder.root());
            activeWidgets.add(holder);
            activePlaced.add(p);
            slotViews.add(slot);
            gridArea.addView(slot);
        }
        layoutWidgets();
        rebuildPageBar();
        render(lastStatus, lastSeat);
        if (editMode) startJiggleAnimations();
    }

    private FrameLayout wrapSlot(Placed p, View content) {
        FrameLayout slot = new FrameLayout(this);
        slot.setClipChildren(false);
        slot.setClipToPadding(false);
        slot.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Accent outline shown only in editMode
        View border = new View(this);
        GradientDrawable bd = new GradientDrawable();
        bd.setColor(Color.TRANSPARENT);
        bd.setCornerRadius(dp(18));
        bd.setStroke(dp(2), AppTheme.accent);
        border.setBackground(bd);
        border.setVisibility(editMode ? View.VISIBLE : View.GONE);
        slot.addView(border, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        slotBorders.add(border);

        // Top-right corner bar with size cycle button + remove button in editMode
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));

        Button sizeBtn = actionButton(p.spanX + "×" + p.spanY, 0xE61A2230, Color.WHITE,
                v -> cycleWidgetSize(p));
        sizeBtn.setBackground(AppTheme.cardDrawable(this, 0xE61A2230, 0x88FFFFFF, 10));
        sizeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        sizeBtn.setPadding(dp(12), 0, dp(12), 0);
        bar.addView(sizeBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));

        if (HeatProgramDialog.isConfigurableWidget(p.id)) {
            Button cfgBtn = actionButton("⚙", AppTheme.GEELY_BLUE, Color.WHITE,
                    v -> HeatProgramDialog.show(MainActivity.this, prefs, p.id));
            cfgBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            cfgBtn.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(36), dp(36));
            cLp.leftMargin = dp(6);
            bar.addView(cfgBtn, cLp);
        }

        Button delBtn = actionButton("×", AppTheme.bad, Color.WHITE, v -> {
            if (!DashboardPages.canRemoveWidget(pagesState, currentPage, p.id)) {
                android.widget.Toast.makeText(this,
                        "Нельзя удалить последний виджет «Настройки» — иначе не получится открыть настройки. Сначала добавьте «Настройки» на другой экран.",
                        android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            if (p.id.startsWith("sysw_") && appWidgetHost != null) {
                try {
                    int wid = Integer.parseInt(p.id.substring(5));
                    appWidgetHost.deleteAppWidgetId(wid);
                } catch (Throwable ignored) { }
            }
            saveSpecs(DashboardGrid.remove(currentSpecs, p.id));
        });
        delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        delBtn.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(36), dp(36));
        dlp.leftMargin = dp(6);
        bar.addView(delBtn, dlp);

        bar.setVisibility(editMode ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.RIGHT);
        slot.addView(bar, blp);
        slotEditBars.add(bar);

        // Bottom-right corner curved resize grabber (iPadOS style: bold blue arc with white outline)
        ResizeHandleView handle = new ResizeHandleView(this);
        handle.setVisibility(editMode ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(dp(48), dp(48),
                Gravity.BOTTOM | Gravity.RIGHT);
        slot.addView(handle, hlp);
        slotResizeHandles.add(handle);
        return slot;
    }

    private final class ResizeHandleView extends View {
        private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();

        ResizeHandleView(Context ctx) {
            super(ctx);
            outlinePaint.setStyle(Paint.Style.STROKE);
            outlinePaint.setStrokeCap(Paint.Cap.ROUND);
            outlinePaint.setStrokeWidth(dp(10));
            outlinePaint.setColor(0xEEFFFFFF);

            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            arcPaint.setStrokeWidth(dp(6));
            arcPaint.setColor(AppTheme.GEELY_BLUE);
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float pad = dp(8);
            float r = dp(16);
            arc.set(w - pad - r * 2, h - pad - r * 2, w - pad, h - pad);
            c.drawArc(arc, 0f, 90f, false, outlinePaint);
            c.drawArc(arc, 0f, 90f, false, arcPaint);
        }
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
        private int resizingIdx = -1;
        private float downX, downY;
        private float grabOffsetX, grabOffsetY;
        private int targetCol, targetRow;
        private int resizeSpanX, resizeSpanY;
        private boolean targetValid;
        private boolean resizeValid;
        private boolean emptyTapCandidate;
        private boolean swipingPages;

        GridCanvas(Context c) {
            super(c);
            setWillNotDraw(false);
            touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();

            cellFill.setStyle(Paint.Style.FILL);
            cellFill.setColor(AppTheme.dark ? 0x14FFFFFF : 0x12000000);
            cellStroke.setStyle(Paint.Style.STROKE);
            cellStroke.setStrokeWidth(1.5f);
            cellStroke.setColor(AppTheme.dark ? 0x30FFFFFF : 0x331995AD);

            targetFill.setStyle(Paint.Style.FILL);
            targetStroke.setStyle(Paint.Style.STROKE);
            targetStroke.setStrokeWidth(dp(3));

            longPressTask = () -> {
                if (editMode) return;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                setEditMode(true);
                if (downIdx >= 0 && downIdx < slotViews.size()) {
                    beginDrag(downIdx, downX, downY);
                }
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
            resizingIdx = -1;
            emptyTapCandidate = false;
            swipingPages = false;
            invalidate();
        }

        private boolean isInResizeHandle(int idx, float x, float y) {
            if (!editMode || idx < 0 || idx >= slotViews.size()) return false;
            View slot = slotViews.get(idx);
            float zone = dp(52);
            return x >= slot.getRight() - zone && x <= slot.getRight() + dp(8)
                    && y >= slot.getBottom() - zone && y <= slot.getBottom() + dp(8);
        }

        private void beginResize(int idx, float x, float y) {
            resizingIdx = idx;
            Placed p = activePlaced.get(idx);
            resizeSpanX = p.spanX;
            resizeSpanY = p.spanY;
            resizeValid = true;
            if (idx >= 0 && idx < jiggleAnims.size()) jiggleAnims.get(idx).pause();
            slotViews.get(idx).setRotation(0f);
            updateResize(x, y);
        }

        private void updateResize(float x, float y) {
            if (resizingIdx < 0 || resizingIdx >= activePlaced.size()) return;
            Placed p = activePlaced.get(resizingIdx);
            WidgetDef def = DashboardWidgets.findDef(p.id);
            int minX = def != null ? def.minSpanX : 1;
            int minY = def != null ? def.minSpanY : 1;
            int W = getWidth(), H = getHeight();
            int gap = dp(10);
            int cellW = Math.max(1, (W - (DashboardGrid.COLS - 1) * gap) / DashboardGrid.COLS);
            int cellH = Math.max(1, (H - (DashboardGrid.ROWS - 1) * gap) / DashboardGrid.ROWS);
            float originX = p.col * (cellW + gap);
            float originY = p.row * (cellH + gap);
            int sx = Math.round((x - originX + gap * 0.5f) / (cellW + gap));
            int sy = Math.round((y - originY + gap * 0.5f) / (cellH + gap));
            resizeSpanX = Math.max(minX, Math.min(DashboardGrid.COLS - p.col, sx));
            resizeSpanY = Math.max(minY, Math.min(DashboardGrid.ROWS - p.row, sy));
            resizeValid = DashboardGrid.canResizeAt(currentSpecs, p.id, resizeSpanX, resizeSpanY);
            invalidate();
        }

        private void finishResize(boolean commit) {
            int idx = resizingIdx;
            resizingIdx = -1;
            downIdx = -1;
            if (idx < 0 || idx >= activePlaced.size()) return;
            Placed p = activePlaced.get(idx);
            if (commit && resizeValid && (resizeSpanX != p.spanX || resizeSpanY != p.spanY)) {
                saveSpecs(DashboardGrid.resizeAt(currentSpecs, p.id, resizeSpanX, resizeSpanY));
            } else {
                if (editMode && idx < jiggleAnims.size()) jiggleAnims.get(idx).resume();
                invalidate();
            }
        }

        private void beginDrag(int idx, float x, float y) {
            draggingIdx = idx;
            View v = slotViews.get(idx);
            if (idx >= 0 && idx < jiggleAnims.size()) {
                jiggleAnims.get(idx).pause();
            }
            v.setRotation(0f);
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
                swipingPages = false;
                emptyTapCandidate = editMode && downIdx < 0;
                if (editMode) {
                    if (!onVirtualAddPage && downIdx >= 0) {
                        if (isInResizeHandle(downIdx, x, y)) {
                            beginResize(downIdx, x, y);
                            return true;
                        }
                        if (!isInEditBar(downIdx, x, y)) {
                            beginDrag(downIdx, x, y);
                            return true;
                        }
                    }
                    // On virtual "+" page, return false on DOWN so the confirm button receives taps;
                    // swipe-back is intercepted in ACTION_MOVE.
                    return emptyTapCandidate && !onVirtualAddPage;
                } else {
                    postDelayed(longPressTask, LONG_PRESS_MS);
                    return false;
                }
            }

            if (action == MotionEvent.ACTION_MOVE) {
                if (draggingIdx >= 0 || resizingIdx >= 0) return true;
                float dx = x - downX;
                float dy = y - downY;
                if (Math.hypot(dx, dy) > touchSlop) {
                    removeCallbacks(longPressTask);
                }
                boolean canSwipe = pagesState != null
                        && (pagesState.count() > 1 || (editMode && pagesState.count() < DashboardPages.MAX_PAGES));
                if (canSwipe && Math.abs(dx) > touchSlop * 1.2f && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                    swipingPages = true;
                    return true;
                }
                return false;
            }

            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                removeCallbacks(longPressTask);
                if (resizingIdx >= 0) {
                    finishResize(action == MotionEvent.ACTION_UP);
                    return true;
                }
                if (draggingIdx >= 0) {
                    boolean wasTap = action == MotionEvent.ACTION_UP
                            && Math.hypot(x - downX, y - downY) <= touchSlop;
                    Placed tapped = (wasTap && draggingIdx < activePlaced.size())
                            ? activePlaced.get(draggingIdx) : null;
                    finishDrag(action == MotionEvent.ACTION_UP);
                    if (tapped != null && editMode && HeatProgramDialog.isConfigurableWidget(tapped.id)) {
                        HeatProgramDialog.show(MainActivity.this, prefs, tapped.id);
                    }
                    return true;
                }
                swipingPages = false;
                downIdx = -1;
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            float x = ev.getX(), y = ev.getY();
            if (action == MotionEvent.ACTION_MOVE) {
                if (resizingIdx >= 0) {
                    updateResize(x, y);
                    return true;
                }
                if (draggingIdx >= 0) {
                    updateDragPosition(x, y);
                    return true;
                }
                float dx = x - downX;
                float dy = y - downY;
                if (Math.hypot(dx, dy) > touchSlop) {
                    removeCallbacks(longPressTask);
                }
                boolean canSwipe = pagesState != null
                        && (pagesState.count() > 1 || (editMode && pagesState.count() < DashboardPages.MAX_PAGES));
                if (!swipingPages && canSwipe
                        && Math.abs(dx) > touchSlop * 1.2f && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                    swipingPages = true;
                    emptyTapCandidate = false;
                }
                if (swipingPages) {
                    setTranslationX(dx * 0.35f);
                }
                return swipingPages;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                removeCallbacks(longPressTask);
                if (resizingIdx >= 0) {
                    finishResize(action == MotionEvent.ACTION_UP);
                    return true;
                }
                if (draggingIdx >= 0) {
                    boolean wasTap = action == MotionEvent.ACTION_UP
                            && Math.hypot(x - downX, y - downY) <= touchSlop;
                    Placed tapped = (wasTap && draggingIdx < activePlaced.size())
                            ? activePlaced.get(draggingIdx) : null;
                    finishDrag(action == MotionEvent.ACTION_UP);
                    if (tapped != null && editMode && HeatProgramDialog.isConfigurableWidget(tapped.id)) {
                        HeatProgramDialog.show(MainActivity.this, prefs, tapped.id);
                    }
                    return true;
                }
                if (swipingPages) {
                    swipingPages = false;
                    setTranslationX(0f);
                    if (action == MotionEvent.ACTION_UP) {
                        float dx = x - downX;
                        if (Math.abs(dx) > dp(56)) {
                            if (dx < 0) {
                                // Swipe left -> go to next page (or virtual "+" page in editMode)
                                if (!onVirtualAddPage) {
                                    if (currentPage + 1 < pagesState.count()) {
                                        switchToPage(currentPage + 1, 1);
                                    } else if (editMode && pagesState.count() < DashboardPages.MAX_PAGES) {
                                        enterVirtualAddPage();
                                    }
                                }
                            } else {
                                // Swipe right -> go to previous page
                                if (onVirtualAddPage) {
                                    switchToPage(pagesState.count() - 1, -1);
                                } else if (currentPage > 0) {
                                    switchToPage(currentPage - 1, -1);
                                }
                            }
                        }
                    }
                    downIdx = -1;
                    return true;
                }
                if (emptyTapCandidate && !onVirtualAddPage && action == MotionEvent.ACTION_UP
                        && Math.hypot(x - downX, y - downY) <= touchSlop) {
                    setEditMode(false);
                }
                emptyTapCandidate = false;
                downIdx = -1;
                return true;
            }
            return draggingIdx >= 0 || resizingIdx >= 0 || emptyTapCandidate || swipingPages
                    || (!editMode && action == MotionEvent.ACTION_DOWN);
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
                if (editMode && idx >= 0 && idx < jiggleAnims.size()) {
                    jiggleAnims.get(idx).resume();
                }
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
            if (resizingIdx >= 0 && resizingIdx < activePlaced.size()) {
                Placed p = activePlaced.get(resizingIdx);
                int W = getWidth(), H = getHeight();
                int gap = dp(10);
                int cellW = (W - (DashboardGrid.COLS - 1) * gap) / DashboardGrid.COLS;
                int cellH = (H - (DashboardGrid.ROWS - 1) * gap) / DashboardGrid.ROWS;
                float left = p.col * (cellW + gap);
                float top = p.row * (cellH + gap);
                float w = resizeSpanX * cellW + (resizeSpanX - 1) * gap;
                float h = resizeSpanY * cellH + (resizeSpanY - 1) * gap;
                rect.set(left, top, left + w, top + h);
                targetFill.setColor(resizeValid ? 0x331366F5 : AppTheme.badBg);
                targetStroke.setColor(resizeValid ? AppTheme.GEELY_BLUE : AppTheme.bad);
                float r = dp(18);
                canvas.drawRoundRect(rect, r, r, targetFill);
                canvas.drawRoundRect(rect, r, r, targetStroke);
            } else if (draggingIdx >= 0 && draggingIdx < activePlaced.size()) {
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
                targetFill.setColor(targetValid ? AppTheme.goodBg : AppTheme.badBg);
                targetStroke.setColor(targetValid ? AppTheme.good : AppTheme.bad);
                float r = dp(18);
                canvas.drawRoundRect(rect, r, r, targetFill);
                canvas.drawRoundRect(rect, r, r, targetStroke);
            }
        }
    }

    // ---------------------------------------------------------------- customizer modal (two-pane)

    private int activeSettingsTab = 0;
    private TextView infoPaneTitle;
    private TextView infoPaneBody;

    private void showSettingsInfo(String title, String body) {
        if (infoPaneTitle != null) infoPaneTitle.setText(Strings.tr(title));
        if (infoPaneBody != null) infoPaneBody.setText(Strings.tr(body));
    }

    private TextView buildInfoCircle(final String title, final String desc) {
        TextView info = label("i", 16, AppTheme.settingsMuted, true);
        info.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.TRANSPARENT);
        circle.setStroke(dp(1), AppTheme.settingsMuted);
        info.setBackground(circle);
        info.setOnClickListener(v -> showSettingsInfo(title, desc));
        return info;
    }

    private LinearLayout buildGeelyToggleRow(String title, String infoDesc, Switch sw) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(20);
        row.setLayoutParams(rlp);

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.rightMargin = dp(16);
        row.addView(sw, slp);

        TextView tv = label(title, 22, AppTheme.settingsText, false);
        row.addView(tv);

        if (infoDesc != null && !infoDesc.isEmpty()) {
            TextView ib = buildInfoCircle(title, infoDesc);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(28), dp(28));
            ilp.leftMargin = dp(12);
            row.addView(ib, ilp);
        }
        return row;
    }

    private FrameLayout buildCustomizerModal() {
        FrameLayout fullscreen = new FrameLayout(this);
        fullscreen.setBackgroundColor(AppTheme.settingsBg);
        fullscreen.setClickable(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // Minimal top-right close X (no heavy header bar, clean like Geely Flyme Auto)
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 1. Left Geely-style category sidebar (no divider line, blue left accent bar + soft highlight)
        ScrollView navScroll = new ScrollView(this);
        LinearLayout navCol = new LinearLayout(this);
        navCol.setOrientation(LinearLayout.VERTICAL);
        navCol.setPadding(0, dp(36), 0, dp(24));
        navScroll.addView(navCol);
        body.addView(navScroll, new LinearLayout.LayoutParams(dp(320), ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Center clean frameless settings column
        FrameLayout detailHost = new FrameLayout(this);
        detailHost.setPadding(dp(32), dp(32), dp(24), dp(24));
        body.addView(detailHost, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.35f));

        // 3. Right info & preview column (reserved for ⓘ descriptions & future static car visuals)
        LinearLayout rightPane = new LinearLayout(this);
        rightPane.setOrientation(LinearLayout.VERTICAL);
        rightPane.setPadding(dp(24), dp(20), dp(28), dp(24));

        LinearLayout closeRow = new LinearLayout(this);
        closeRow.setOrientation(LinearLayout.HORIZONTAL);
        closeRow.setGravity(Gravity.RIGHT);
        Button close = actionButton("✕", AppTheme.settingsPanel, AppTheme.settingsText, v -> closeModal());
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        close.setPadding(0, 0, 0, 0);
        closeRow.addView(close, new LinearLayout.LayoutParams(dp(50), dp(50)));
        rightPane.addView(closeRow);

        infoPaneTitle = label("Отображение", 24, AppTheme.settingsText, true);
        infoPaneTitle.setPadding(0, dp(32), 0, dp(10));
        rightPane.addView(infoPaneTitle);

        infoPaneBody = label("Нажмите ⓘ рядом с любой настройкой, чтобы увидеть подробное описание.",
                18, AppTheme.settingsMuted, false);
        rightPane.addView(infoPaneBody);

        // Geely EX2 studio car showcase (changes angle per tab; tap to spin through all 6 views!)
        final int[] carDrawables = {
                R.drawable.car_view_0,
                R.drawable.car_view_1,
                R.drawable.car_view_2,
                R.drawable.car_view_3,
                R.drawable.car_view_4,
                R.drawable.car_view_5
        };
        final int[] tabCarIdx = { 1, 5, 2, 4, 0 };
        final int[] curCarIdx = { 1 };

        final ImageView carShowcaseImg = new ImageView(this);
        carShowcaseImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        carShowcaseImg.setImageResource(carDrawables[curCarIdx[0]]);
        LinearLayout.LayoutParams cip = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        cip.topMargin = dp(18);
        rightPane.addView(carShowcaseImg, cip);

        TextView spinHint = label("Нажмите на авто, чтобы повернуть ракурс", 14, AppTheme.settingsMuted, false);
        spinHint.setGravity(Gravity.CENTER);
        spinHint.setAlpha(0.75f);
        rightPane.addView(spinHint);

        carShowcaseImg.setOnClickListener(v -> {
            curCarIdx[0] = (curCarIdx[0] + 1) % carDrawables.length;
            carShowcaseImg.setImageResource(carDrawables[curCarIdx[0]]);
        });

        body.addView(rightPane, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.72f));

        final FrameLayout storePageHost = new FrameLayout(this);
        final Runnable rebuildStorePage = new Runnable() {
            @Override public void run() {
                storePageHost.removeAllViews();
                ScrollView sv = new ScrollView(MainActivity.this);
                sv.setPadding(0, 0, dp(6), dp(12));
                sv.addView(AppStoreUi.buildPage(MainActivity.this, this));
                storePageHost.addView(sv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
        };
        rebuildStorePage.run();

        final View[] pages = new View[] {
                buildWidgetsSettingsPage(),
                buildWallpaperSettingsPage(),
                buildSoundSettingsPage(),
                buildSystemSettingsPage(),
                storePageHost
        };
        final String[] titles = new String[] {
                "Виджеты",
                "Отображение",
                "Звуки",
                "Система",
                "Витрина"
        };
        final String[] defaultDescs = new String[] {
                "Настройка виджетов и страниц рабочего стола (до 10 экранов). Последний виджет «Настройки» и его экран защищены от удаления.",
                "Выбор светлой или тёмной темы, толщины шрифта и линий иконок, а также загрузка своих обоев с телефона по QR-коду.",
                "Оповещение о превышении скорости (порог, кулдаун, свой звук по QR), а также звуки автомобиля.",
                "Язык интерфейса, обновления по воздуху (OTA), комплектация, шторка и режим ТО.",
                "Каталог проверенных приложений (YouTube, Яндекс Музыка, Spotify и др.) с тихой установкой в один клик."
        };
        final Icon[] navIcons = new Icon[] {
                Icon.WIDGETS,
                Icon.PALETTE,
                Icon.SOUND,
                Icon.SYSTEM,
                Icon.APPS
        };
        final LinearLayout[] navRows = new LinearLayout[titles.length];
        final View[] navBars = new View[titles.length];
        final IconView[] navIconViews = new IconView[titles.length];
        final TextView[] navTitles = new TextView[titles.length];

        for (int i = 0; i < pages.length; i++) {
            detailHost.addView(pages[i], new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(0, dp(22), dp(20), dp(22));

            View bar = new View(this);
            bar.setBackgroundColor(AppTheme.GEELY_BLUE);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(6), dp(40));
            blp.rightMargin = dp(28);
            item.addView(bar, blp);

            IconView iv = new IconView(this, navIcons[i], AppTheme.settingsMuted);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(32), dp(32));
            ilp.rightMargin = dp(18);
            item.addView(iv, ilp);

            TextView tvTitle = label(titles[i], 24, AppTheme.settingsText, false);
            item.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            navRows[i] = item;
            navBars[i] = bar;
            navIconViews[i] = iv;
            navTitles[i] = tvTitle;
            item.setOnClickListener(v -> {
                activeSettingsTab = idx;
                showSettingsInfo(titles[idx], defaultDescs[idx]);
                if (idx >= 0 && idx < tabCarIdx.length) {
                    curCarIdx[0] = tabCarIdx[idx];
                    carShowcaseImg.setImageResource(carDrawables[curCarIdx[0]]);
                }
                syncModal();
            });
            navCol.addView(item);
        }

        modalSyncers.add(() -> {
            fullscreen.setBackgroundColor(AppTheme.settingsBg);
            if (activeSettingsTab < 0 || activeSettingsTab >= pages.length) activeSettingsTab = 0;
            for (int i = 0; i < pages.length; i++) {
                boolean sel = (i == activeSettingsTab);
                pages[i].setVisibility(sel ? View.VISIBLE : View.GONE);
                navBars[i].setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
                if (sel) {
                    GradientDrawable rowHl = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                            new int[]{ AppTheme.dark ? 0x22FFFFFF : 0x66FFFFFF, Color.TRANSPARENT });
                    navRows[i].setBackground(rowHl);
                } else {
                    navRows[i].setBackground(null);
                }
                navIconViews[i].setTint(sel ? AppTheme.GEELY_BLUE : AppTheme.settingsMuted);
                navTitles[i].setTextColor(sel ? AppTheme.GEELY_BLUE : AppTheme.settingsText);
                navTitles[i].setTypeface(AppTheme.font(sel));
            }
            // Hide right-hand car showcase on App Store tab (index 4) so 3xN grid gets full width
            rightPane.setVisibility(activeSettingsTab == 4 ? View.GONE : View.VISIBLE);
            if (activeSettingsTab == 4) {
                rebuildStorePage.run();
            }
        });

        fullscreen.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return fullscreen;
    }

    private View buildWidgetsSettingsPage() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, dp(6), dp(12));
        col.addView(label("Настройка виджетов и экранов (сетка 10×5)", 24, AppTheme.settingsText, true));

        // Page switcher & manager card
        LinearLayout pagesCard = new LinearLayout(this);
        pagesCard.setOrientation(LinearLayout.VERTICAL);
        pagesCard.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        pagesCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams pcp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pcp.topMargin = dp(10);
        pcp.bottomMargin = dp(6);
        pagesCard.setLayoutParams(pcp);

        final TextView pagesHdr = label("", 19, AppTheme.settingsText, true);
        pagesCard.addView(pagesHdr);

        HorizontalScrollView tabsScroll = new HorizontalScrollView(this);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout tabsRow = new LinearLayout(this);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        tabsScroll.addView(tabsRow);
        LinearLayout.LayoutParams tsp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tsp.topMargin = dp(10);
        pagesCard.addView(tabsScroll, tsp);

        LinearLayout pageActions = new LinearLayout(this);
        pageActions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams pap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        pap.topMargin = dp(10);

        final Button setHomeBtn = actionButton("Сделать главным", AppTheme.settingsRow, AppTheme.settingsText,
                v -> makeCurrentPageHome());
        setHomeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        pageActions.addView(setHomeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        final Button addPageBtn = actionButton("+ Добавить экран", AppTheme.GEELY_BLUE, Color.WHITE,
                v -> addNewPage());
        addPageBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        LinearLayout.LayoutParams apLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        apLp.leftMargin = dp(8);
        pageActions.addView(addPageBtn, apLp);

        final Button delPageBtn = actionButton("Удалить экран", AppTheme.badBg, AppTheme.bad,
                v -> removeCurrentPage());
        delPageBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        LinearLayout.LayoutParams dpLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        dpLp.leftMargin = dp(8);
        pageActions.addView(delPageBtn, dpLp);
        pagesCard.addView(pageActions, pap);
        col.addView(pagesCard);

        modalSyncers.add(() -> {
            int count = pagesState.count();
            boolean isHome = (currentPage == pagesState.homeIndex);
            pagesHdr.setText("Экраны (" + count + " из " + DashboardPages.MAX_PAGES + ") · редактируется Экран "
                    + (currentPage + 1) + (isHome ? " (Главный)" : ""));

            tabsRow.removeAllViews();
            for (int i = 0; i < count; i++) {
                final int idx = i;
                boolean sel = (i == currentPage);
                boolean home = (i == pagesState.homeIndex);
                String t = "Экран " + (i + 1) + (home ? " ⌂" : "");
                Button tb = actionButton(t, sel ? AppTheme.GEELY_BLUE : AppTheme.settingsRow,
                        sel ? Color.WHITE : AppTheme.settingsText, v -> switchToPage(idx, 0));
                tb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                tb.setPadding(dp(16), 0, dp(16), 0);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
                if (i > 0) tlp.leftMargin = dp(8);
                tabsRow.addView(tb, tlp);
            }

            setHomeBtn.setText(isHome ? "⌂ Главный экран" : "Сделать главным");
            setHomeBtn.setEnabled(!isHome);
            setHomeBtn.setBackground(rounded(isHome ? AppTheme.settingsGoodBg : AppTheme.settingsRow, 10));
            setHomeBtn.setTextColor(isHome ? AppTheme.settingsGoodText : AppTheme.settingsText);

            boolean canAdd = count < DashboardPages.MAX_PAGES;
            addPageBtn.setEnabled(canAdd);
            addPageBtn.setAlpha(canAdd ? 1f : 0.4f);

            delPageBtn.setEnabled(count > 1);
            delPageBtn.setAlpha(count > 1 ? 1f : 0.4f);
        });

        TextView gridTitle = label("Виджеты на выбранном экране", 22, AppTheme.settingsText, false);
        gridTitle.setPadding(0, dp(22), 0, dp(10));
        col.addView(gridTitle);

        // Grouped 3xN tile grid by category: icon + title, tap toggles widget on/off
        int cols = 3;
        for (int g = 0; g < DashboardWidgets.CATEGORIES.length; g++) {
            String cat = DashboardWidgets.CATEGORIES[g];
            List<WidgetDef> items = new ArrayList<>();
            for (WidgetDef d : DashboardWidgets.CATALOG) {
                if (cat.equals(d.category)) items.add(d);
            }
            if (items.isEmpty()) continue;

            TextView catHdr = label(cat, 17, AppTheme.GEELY_BLUE, true);
            catHdr.setPadding(dp(2), g == 0 ? dp(4) : dp(18), 0, dp(8));
            col.addView(catHdr);

            int total = items.size();
            for (int i = 0; i < total; i += cols) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(112));
                if (i > 0) rlp.topMargin = dp(10);
                for (int c = 0; c < cols; c++) {
                    int idx = i + c;
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    if (c > 0) clp.leftMargin = dp(10);
                    if (idx < total) {
                        row.addView(buildWidgetGridTile(items.get(idx)), clp);
                    } else {
                        row.addView(new View(this), clp);
                    }
                }
                col.addView(row, rlp);
            }
        }

        col.addView(buildWidgetStyleCard());

        Button addSysWidget = actionButton("+ Добавить системный виджет Android", AppTheme.GEELY_BLUE, Color.WHITE,
                v -> openSystemWidgetPickerDialog());
        addSysWidget.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        swp.topMargin = dp(14);
        col.addView(addSysWidget, swp);

        Button resetGrid = actionButton("Сбросить текущий экран по умолчанию", AppTheme.settingsPanel, AppTheme.settingsMuted,
                v -> saveSpecs(DashboardGrid.defaultSpecs()));
        LinearLayout.LayoutParams rgp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        rgp.topMargin = dp(12);
        col.addView(resetGrid, rgp);
        scroll.addView(col);
        return scroll;
    }

    private View buildWidgetStyleCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(18);
        box.setLayoutParams(blp);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(label("Стиль виджетов · " + (AppTheme.dark ? "Тёмная тема" : "Светлая тема"),
                        21, AppTheme.settingsText, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button resetStyleBtn = actionButton("Сбросить", AppTheme.settingsRow, AppTheme.settingsMuted, v -> {
            AppTheme.resetWidgetStyle(prefs);
            rebuildGrid();
            syncModal();
        });
        resetStyleBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        resetStyleBtn.setPadding(dp(14), 0, dp(14), 0);
        hdr.addView(resetStyleBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        box.addView(hdr);

        // Top row: Live widget preview tile on the left + RGB Color Wheel on the right
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trp.topMargin = dp(14);
        trp.bottomMargin = dp(14);

        // Backdrop behind preview tile so transparency is immediately visible
        FrameLayout previewBg = new FrameLayout(this);
        GradientDrawable backdrop = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{ 0xFF1D4ED8, 0xFF0E7490, 0xFF312E81 });
        backdrop.setCornerRadius(dp(16));
        previewBg.setBackground(backdrop);
        previewBg.setPadding(dp(16), dp(16), dp(16), dp(16));

        final LinearLayout previewCard = new LinearLayout(this);
        previewCard.setOrientation(LinearLayout.VERTICAL);
        previewCard.setGravity(Gravity.CENTER_VERTICAL);
        previewCard.setPadding(dp(16), dp(14), dp(16), dp(14));

        LinearLayout pHdr = new LinearLayout(this);
        pHdr.setOrientation(LinearLayout.HORIZONTAL);
        pHdr.setGravity(Gravity.CENTER_VERTICAL);
        IconView pIcon = new IconView(this, Icon.BATTERY, AppTheme.good);
        LinearLayout.LayoutParams pip = new LinearLayout.LayoutParams(dp(22), dp(22));
        pip.rightMargin = dp(8);
        pHdr.addView(pIcon, pip);
        pHdr.addView(label("Заряд · пример", 16, AppTheme.muted, true));
        previewCard.addView(pHdr);

        TextView pVal = label("79%", 42, AppTheme.text, true);
        pVal.setIncludeFontPadding(false);
        pVal.setPadding(0, dp(6), 0, dp(2));
        previewCard.addView(pVal);

        previewCard.addView(label("~215 км · 31.1 кВт·ч", 16, AppTheme.accent, false));
        previewBg.addView(previewCard, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(148)));

        LinearLayout.LayoutParams pbp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
        pbp.rightMargin = dp(18);
        topRow.addView(previewBg, pbp);

        // RGB Color Wheel on the right
        final ColorWheelView wheel = new ColorWheelView(this);
        LinearLayout wheelWrap = new LinearLayout(this);
        wheelWrap.setOrientation(LinearLayout.VERTICAL);
        wheelWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        wheelWrap.addView(wheel, new LinearLayout.LayoutParams(dp(172), dp(172)));
        TextView wCap = label("Тон (RGB)", 14, AppTheme.settingsMuted, false);
        wCap.setPadding(0, dp(4), 0, 0);
        wheelWrap.addView(wCap);
        topRow.addView(wheelWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(topRow, trp);

        // Quick curated tint swatches
        LinearLayout swatchRow = new LinearLayout(this);
        swatchRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        srp.bottomMargin = dp(14);
        final String[] swNames = { "Авто", "Графит", "Стекло", "Синий", "Изумруд", "Янтарь" };
        final int[] swRgbs = { -1, 0x181B22, 0xFFFFFF, 0x123266, 0x0F3D36, 0x4A2B10 };
        for (int i = 0; i < swNames.length; i++) {
            final int rgb = swRgbs[i];
            Button sb = actionButton(swNames[i], AppTheme.settingsRow, AppTheme.settingsText, v -> {
                AppTheme.setWidgetTintRgb(prefs, rgb);
                wheel.setSelectedRgb(rgb);
                previewCard.setBackground(AppTheme.cardDrawable(this, AppTheme.cardSurface(), 18));
                rebuildGrid();
            });
            sb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            sb.setPadding(dp(6), 0, dp(6), 0);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) slp.leftMargin = dp(6);
            swatchRow.addView(sb, slp);
        }
        box.addView(swatchRow, srp);

        // 1. Opacity slider (0..100%)
        final TextView opLbl = label("Непрозрачность · " + AppTheme.effectiveOpacityPct() + "%", 17, AppTheme.settingsText, false);
        box.addView(opLbl);
        final SeekBar opBar = AppTheme.createSlider(this);
        opBar.setMax(100);
        opBar.setProgress(AppTheme.effectiveOpacityPct());
        opBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                opLbl.setText(Strings.tr("Непрозрачность · " + p + "%"));
                if (fromUser) {
                    AppTheme.setWidgetOpacityPct(prefs, p);
                    previewCard.setBackground(AppTheme.cardDrawable(MainActivity.this, AppTheme.cardSurface(), 18));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { rebuildGrid(); }
        });
        box.addView(opBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. Corner radius slider (6..32 dp)
        final TextView radLbl = label("Скругление углов · " + AppTheme.widgetRadiusDp + " dp", 17, AppTheme.settingsText, false);
        radLbl.setPadding(0, dp(10), 0, 0);
        box.addView(radLbl);
        final SeekBar radBar = AppTheme.createSlider(this);
        radBar.setMax(26); // 6..32
        radBar.setProgress(AppTheme.widgetRadiusDp - 6);
        radBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int rDp = 6 + p;
                radLbl.setText(Strings.tr("Скругление углов · " + rDp + " dp"));
                if (fromUser) {
                    AppTheme.setWidgetRadiusDp(prefs, rDp);
                    previewCard.setBackground(AppTheme.cardDrawable(MainActivity.this, AppTheme.cardSurface(), 18));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { rebuildGrid(); }
        });
        box.addView(radBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 3. Border visibility slider (0..100%)
        final TextView brdLbl = label("Яркость рамки · " + AppTheme.effectiveBorderPct() + "%", 17, AppTheme.settingsText, false);
        brdLbl.setPadding(0, dp(10), 0, 0);
        box.addView(brdLbl);
        final SeekBar brdBar = AppTheme.createSlider(this);
        brdBar.setMax(100);
        brdBar.setProgress(AppTheme.effectiveBorderPct());
        brdBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                brdLbl.setText(Strings.tr("Яркость рамки · " + p + "%"));
                if (fromUser) {
                    AppTheme.setWidgetBorderPct(prefs, p);
                    previewCard.setBackground(AppTheme.cardDrawable(MainActivity.this, AppTheme.cardSurface(), 18));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { rebuildGrid(); }
        });
        box.addView(brdBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 3b. Per-theme Liquid Glass toggle (independent for Light & Dark theme)
        final Switch lgSw = AppTheme.createSwitch(this);
        lgSw.setSaveEnabled(false);
        lgSw.setText("Liquid Glass (жидкое стекло)");
        lgSw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        lgSw.setTextColor(AppTheme.settingsText);
        lgSw.setPadding(0, dp(14), 0, dp(6));
        lgSw.setChecked(AppTheme.liquidGlass);
        lgSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) {
                AppTheme.setLiquidGlass(prefs, checked);
                previewCard.setBackground(AppTheme.frostedCard(MainActivity.this,
                        AppTheme.cardSurface(), AppTheme.effectiveCardBorder(), 18));
                rebuildGrid();
            }
        });
        box.addView(lgSw);

        // 4. Individual transparent (frameless floating) toggles for Clock, Charge, and Speed
        final Switch clockTrSw = AppTheme.createSwitch(this);
        clockTrSw.setSaveEnabled(false);
        clockTrSw.setText("Часы без подложки (прозрачные)");
        clockTrSw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        clockTrSw.setTextColor(AppTheme.settingsText);
        clockTrSw.setPadding(0, dp(14), 0, dp(6));
        clockTrSw.setChecked(AppTheme.clockTransparent);
        clockTrSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) {
                AppTheme.setClockTransparent(prefs, checked);
                rebuildGrid();
            }
        });
        box.addView(clockTrSw);

        final Switch chargeTrSw = AppTheme.createSwitch(this);
        chargeTrSw.setSaveEnabled(false);
        chargeTrSw.setText("Заряд без подложки (прозрачный)");
        chargeTrSw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        chargeTrSw.setTextColor(AppTheme.settingsText);
        chargeTrSw.setPadding(0, dp(6), 0, dp(6));
        chargeTrSw.setChecked(AppTheme.chargeTransparent);
        chargeTrSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) {
                AppTheme.setChargeTransparent(prefs, checked);
                rebuildGrid();
            }
        });
        box.addView(chargeTrSw);

        final Switch speedTrSw = AppTheme.createSwitch(this);
        speedTrSw.setSaveEnabled(false);
        speedTrSw.setText("Скорость без подложки (прозрачная)");
        speedTrSw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        speedTrSw.setTextColor(AppTheme.settingsText);
        speedTrSw.setPadding(0, dp(6), 0, dp(2));
        speedTrSw.setChecked(AppTheme.speedTransparent);
        speedTrSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) {
                AppTheme.setSpeedTransparent(prefs, checked);
                rebuildGrid();
            }
        });
        box.addView(speedTrSw);

        // 5. Widget text & icon color override (Auto / White / Black)
        TextView txtColLbl = label("Цвет шрифта и иконок на виджетах", 17, AppTheme.settingsText, false);
        txtColLbl.setPadding(0, dp(14), 0, dp(8));
        box.addView(txtColLbl);

        final String[] tcIds = { "auto", "white", "black" };
        final String[] tcNames = { "Авто", "Белый", "Чёрный" };
        final Button[] tcBtns = new Button[3];
        LinearLayout tcRow = new LinearLayout(this);
        tcRow.setOrientation(LinearLayout.HORIZONTAL);
        tcRow.setBackground(rounded(AppTheme.settingsRow, 8));
        for (int i = 0; i < 3; i++) {
            final String mid = tcIds[i];
            Button b = actionButton(tcNames[i], AppTheme.settingsRow, AppTheme.settingsText, v -> {
                AppTheme.setWidgetTextMode(prefs, mid);
                pVal.setTextColor(AppTheme.text);
                rebuildGrid();
                syncModal();
            });
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            tcBtns[i] = b;
            tcRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        box.addView(tcRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        wheel.setOnColorChangeListener((rgb, finished) -> {
            AppTheme.setWidgetTintRgb(prefs, rgb);
            previewCard.setBackground(AppTheme.cardDrawable(MainActivity.this, AppTheme.cardSurface(), 18));
            if (finished) rebuildGrid();
        });

        modalSyncers.add(() -> {
            wheel.setSelectedRgb(AppTheme.widgetTintRgb);
            previewCard.setBackground(AppTheme.cardDrawable(MainActivity.this, AppTheme.cardSurface(), 18));
            int op = AppTheme.effectiveOpacityPct();
            opLbl.setText("Непрозрачность · " + op + "%");
            if (!opBar.isPressed()) opBar.setProgress(op);
            radLbl.setText("Скругление углов · " + AppTheme.widgetRadiusDp + " dp");
            if (!radBar.isPressed()) radBar.setProgress(Math.max(0, AppTheme.widgetRadiusDp - 6));
            int bp = AppTheme.effectiveBorderPct();
            brdLbl.setText("Яркость рамки · " + bp + "%");
            if (!brdBar.isPressed()) brdBar.setProgress(bp);
            lgSw.setChecked(AppTheme.liquidGlass);
            clockTrSw.setChecked(AppTheme.clockTransparent);
            chargeTrSw.setChecked(AppTheme.chargeTransparent);
            speedTrSw.setChecked(AppTheme.speedTransparent);
            pVal.setTextColor(AppTheme.text);
            for (int i = 0; i < 3; i++) {
                boolean sel = tcIds[i].equals(AppTheme.widgetTextMode);
                tcBtns[i].setBackground(rounded(sel ? AppTheme.GEELY_BLUE : AppTheme.settingsRow, 8));
                tcBtns[i].setTextColor(sel ? Color.WHITE : AppTheme.settingsText);
            }
        });
        return box;
    }

    private View buildWallpaperSettingsPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, dp(8), dp(24));

        // 1. Theme segmented bar (frameless, exact Geely style)
        col.addView(label("Тема оформления", 22, AppTheme.settingsText, false));

        final String[] themeIds = { "auto", "dark", "light" };
        final String[] themeNames = { "Авто", "Тёмная тема", "Светлая тема" };
        final Button[] themeBtns = new Button[themeIds.length];
        LinearLayout themeRow = new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        themeRow.setBackground(rounded(AppTheme.settingsPanel, 8));
        LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        trp.topMargin = dp(12);
        for (int i = 0; i < themeIds.length; i++) {
            final String tid = themeIds[i];
            Button b = actionButton(themeNames[i], AppTheme.settingsPanel, AppTheme.settingsText, v -> {
                AppTheme.setMode(prefs, tid);
                rebuildUiForTheme();
            });
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
            themeBtns[i] = b;
            themeRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        col.addView(themeRow, trp);

        // 2. Big "Изменить обои" visual gallery button + quick preset bar
        TextView bgLbl = label("Фон экрана и обои", 22, AppTheme.settingsText, false);
        bgLbl.setPadding(0, dp(26), 0, dp(12));
        col.addView(bgLbl);

        Button galleryBtn = actionButton("Изменить обои (галерея и системные)", AppTheme.GEELY_BLUE, Color.WHITE,
                v -> openWallpaperGalleryDialog());
        galleryBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        LinearLayout.LayoutParams gbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        gbp.bottomMargin = dp(12);
        col.addView(galleryBtn, gbp);

        final String[] presetIds = { "default", "ocean", "aurora", "sunset" };
        final String[] presetNames = { "Стандарт", "Океан", "Сияние", "Закат" };
        final Button[] presetBtns = new Button[presetIds.length];
        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setBackground(rounded(AppTheme.settingsPanel, 8));
        LinearLayout.LayoutParams prp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        for (int i = 0; i < presetIds.length; i++) {
            final String pid = presetIds[i];
            Button b = actionButton(presetNames[i], AppTheme.settingsPanel, AppTheme.settingsText, v -> {
                prefs.edit().putString(KEY_WALLPAPER, pid).apply();
                wallpaperStatusMsg = "";
                applyWallpaper(true);
                syncModal();
            });
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            presetBtns[i] = b;
            presetRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        col.addView(presetRow, prp);

        // 3. Dimming level (frameless segmented bar)
        TextView dimLbl = label("Затемнение обоев", 22, AppTheme.settingsText, false);
        dimLbl.setPadding(0, dp(26), 0, dp(12));
        col.addView(dimLbl);

        final int[] dimVals = { 0, 25, 45, 65 };
        final Button[] dimBtns = new Button[dimVals.length];
        LinearLayout dimRow = new LinearLayout(this);
        dimRow.setOrientation(LinearLayout.HORIZONTAL);
        dimRow.setBackground(rounded(AppTheme.settingsPanel, 8));
        LinearLayout.LayoutParams drp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60));
        for (int i = 0; i < dimVals.length; i++) {
            final int dv = dimVals[i];
            Button b = actionButton(dv + "%", AppTheme.settingsPanel, AppTheme.settingsText, v -> {
                prefs.edit().putInt(KEY_WALLPAPER_DIM, dv).apply();
                applyWallpaper(false);
                syncModal();
            });
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            dimBtns[i] = b;
            dimRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        col.addView(dimRow, drp);

        // 4. Stroke & font weight slider
        final TextView wLbl = label("Ширина шрифта и иконок · " + AppTheme.weightPct + "%", 22, AppTheme.settingsText, false);
        wLbl.setPadding(0, dp(26), 0, dp(10));
        col.addView(wLbl);

        final SeekBar weightBar = AppTheme.createSlider(this);
        weightBar.setMax(100);
        weightBar.setProgress(AppTheme.weightPct);
        weightBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                wLbl.setText(Strings.tr("Ширина шрифта и иконок · " + progress + "%"));
                if (fromUser) {
                    AppTheme.setWeightPct(prefs, progress);
                    rebuildGrid();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
        col.addView(weightBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 5. Clean Geely-style toggles with ⓘ info buttons
        final Switch tileLblSw = AppTheme.createSwitch(this);
        tileLblSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) {
                AppTheme.setShowTileLabels(prefs, checked);
                rebuildUiForTheme();
            }
        });
        col.addView(buildGeelyToggleRow("Подписи под иконками",
                "Показывает короткое название под векторной иконкой на плитках-кнопках (обдув, A/C, обогревы, CarPlay).",
                tileLblSw));

        final Switch clockSecSw = AppTheme.createSwitch(this);
        clockSecSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) {
                AppTheme.setShowClockSeconds(prefs, checked);
                rebuildGrid();
            }
        });
        col.addView(buildGeelyToggleRow("Секунды на часах",
                "Переключает формат виджета часов между ЧЧ:ММ:СС и ЧЧ:ММ. Цифры используют моноширинное начертание и не смещаются.",
                clockSecSw));

        final TextView clkScaleLbl = label("Размер шрифта часов · " + AppTheme.clockScalePct + "%", 22, AppTheme.settingsText, false);
        clkScaleLbl.setPadding(0, dp(22), 0, dp(10));
        col.addView(clkScaleLbl);

        final SeekBar clkScaleBar = AppTheme.createSlider(this);
        clkScaleBar.setMax(120); // 60..180%
        clkScaleBar.setProgress(Math.max(0, AppTheme.clockScalePct - 60));
        clkScaleBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                int pct = 60 + progress;
                clkScaleLbl.setText(Strings.tr("Размер шрифта часов · " + pct + "%"));
                if (fromUser) {
                    AppTheme.setClockScalePct(prefs, pct);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { rebuildGrid(); }
        });
        col.addView(clkScaleBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 6. QR code phone upload over Wi-Fi (frameless)
        TextView qrHdr = label("Загрузка обоев с телефона (QR)", 22, AppTheme.settingsText, false);
        qrHdr.setPadding(0, dp(28), 0, dp(12));
        col.addView(qrHdr);

        LinearLayout qrRow = new LinearLayout(this);
        qrRow.setOrientation(LinearLayout.HORIZONTAL);
        qrRow.setGravity(Gravity.CENTER_VERTICAL);

        final ImageView qrImg = new ImageView(this);
        qrImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImg.setBackground(rounded(Color.WHITE, 10));
        qrImg.setPadding(dp(6), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams qip = new LinearLayout.LayoutParams(dp(168), dp(168));
        qip.rightMargin = dp(18);
        qrRow.addView(qrImg, qip);

        LinearLayout qrInfo = new LinearLayout(this);
        qrInfo.setOrientation(LinearLayout.VERTICAL);
        final TextView qrUrlTv = label("Запуск сервера...", 20, AppTheme.GEELY_BLUE, true);
        qrInfo.addView(qrUrlTv);
        TextView qrHintTv = label("Отсканируйте QR-код с телефона в той же Wi-Fi сети, чтобы отправить фото на экран машины.",
                16, AppTheme.settingsMuted, false);
        qrHintTv.setPadding(0, dp(6), 0, 0);
        qrInfo.addView(qrHintTv);
        qrRow.addView(qrInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(qrRow);

        // 7. Saved & /sdcard images list (frameless)
        LinearLayout hdrRow = new LinearLayout(this);
        hdrRow.setOrientation(LinearLayout.HORIZONTAL);
        hdrRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(26);
        hdrRow.setLayoutParams(hlp);
        hdrRow.addView(label("Сохранённые изображения", 22, AppTheme.settingsText, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final LinearLayout fileList = new LinearLayout(this);
        fileList.setOrientation(LinearLayout.VERTICAL);

        Button scanBtn = actionButton("Обновить", AppTheme.settingsPanel, AppTheme.settingsText,
                v -> populateLocalWallpapers(fileList));
        scanBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        hdrRow.addView(scanBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)));
        col.addView(hdrRow);

        final TextView statusTv = label("", 16, AppTheme.settingsMuted, false);
        statusTv.setPadding(0, dp(4), 0, dp(8));
        col.addView(statusTv);
        col.addView(fileList);

        modalSyncers.add(() -> {
            for (int i = 0; i < themeIds.length; i++) {
                boolean active = themeIds[i].equals(AppTheme.mode);
                themeBtns[i].setBackground(rounded(active ? AppTheme.GEELY_BLUE : AppTheme.settingsPanel, 6));
                themeBtns[i].setTextColor(active ? Color.WHITE : AppTheme.settingsText);
            }
            weightBar.setProgress(AppTheme.weightPct);
            wLbl.setText("Ширина шрифта и иконок · " + AppTheme.weightPct + "%");
            tileLblSw.setChecked(AppTheme.showTileLabels);
            clockSecSw.setChecked(AppTheme.showClockSeconds);
            clkScaleLbl.setText("Размер шрифта часов · " + AppTheme.clockScalePct + "%");
            if (!clkScaleBar.isPressed()) clkScaleBar.setProgress(Math.max(0, AppTheme.clockScalePct - 60));

            String cur = prefs.getString(KEY_WALLPAPER, "default");
            for (int i = 0; i < presetIds.length; i++) {
                boolean active = presetIds[i].equals(cur);
                presetBtns[i].setBackground(rounded(active ? AppTheme.GEELY_BLUE : AppTheme.settingsPanel, 6));
                presetBtns[i].setTextColor(active ? Color.WHITE : AppTheme.settingsText);
            }
            int dim = prefs.getInt(KEY_WALLPAPER_DIM, 25);
            for (int i = 0; i < dimVals.length; i++) {
                boolean active = dimVals[i] == dim;
                dimBtns[i].setBackground(rounded(active ? AppTheme.GEELY_BLUE : AppTheme.settingsPanel, 6));
                dimBtns[i].setTextColor(active ? Color.WHITE : AppTheme.settingsText);
            }
            if (!wallpaperStatusMsg.isEmpty()) {
                statusTv.setText(wallpaperStatusMsg);
                statusTv.setTextColor(AppTheme.GEELY_BLUE);
            } else if ("custom".equals(cur)) {
                statusTv.setText("Активны пользовательские обои");
                statusTv.setTextColor(AppTheme.GEELY_BLUE);
            } else {
                statusTv.setText("");
            }
            if (modalOpen && activeSettingsTab == 1) {
                ensureWallpaperServerStarted();
                String url = WallpaperServer.findLocalUrl();
                if (url != null) {
                    qrUrlTv.setText(url);
                    qrUrlTv.setTextColor(AppTheme.GEELY_BLUE);
                    if (!url.equals(lastQrUrl) || qrBitmap == null) {
                        lastQrUrl = url;
                        if (qrBitmap != null && !qrBitmap.isRecycled()) qrBitmap.recycle();
                        qrBitmap = QrCode.render(url, dp(156));
                        qrImg.setImageBitmap(qrBitmap);
                    }
                    qrImg.setVisibility(View.VISIBLE);
                } else {
                    qrUrlTv.setText("Нет Wi-Fi подключения");
                    qrUrlTv.setTextColor(AppTheme.settingsMuted);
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
            Button grantBtn = actionButton("Разрешить доступ к памяти ГУ (/sdcard)", AppTheme.settingsRow, AppTheme.GEELY_BLUE,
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
            TextView empty = label("Пока нет изображений. Отсканируйте QR-код выше или скопируйте фото в /sdcard/Pictures.", 15, AppTheme.settingsMuted, false);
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
            row.setBackground(rounded(sel ? 0x261366F5 : AppTheme.settingsRow, 10));
            row.setPadding(dp(14), dp(10), dp(14), dp(10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(6);
            row.setLayoutParams(rlp);

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.addView(label((sel ? "● " : "") + f.getName(), 18, sel ? AppTheme.GEELY_BLUE : AppTheme.settingsText, sel));
            File parent = f.getParentFile();
            String folderLabel = (parent != null && parent.equals(appWpDir))
                    ? "Загружено с телефона"
                    : (parent != null ? parent.getName() : "");
            String sub = folderLabel + "  •  " + Math.max(1, f.length() / 1024) + " КБ";
            info.addView(label(sub, 14, AppTheme.settingsMuted, false));
            row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button useBtn = actionButton("Применить", sel ? AppTheme.GEELY_BLUE : AppTheme.settingsRow, sel ? Color.WHITE : AppTheme.settingsText,
                    v -> applyLocalFileWallpaper(f));
            useBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            useBtn.setPadding(dp(14), 0, dp(14), 0);
            row.addView(useBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));

            Button delBtn = actionButton("Удалить", AppTheme.badBg, AppTheme.bad,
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
                wallpaperView.setBackgroundColor(AppTheme.bg);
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
            wallpaperView.setBackgroundColor(AppTheme.bg);
        }

        int alpha = hasFancyBg ? Math.round(255f * (Math.max(0, Math.min(80, dimPct)) / 100f)) : 0;
        wallpaperScrim.setBackgroundColor(Color.argb(alpha, 0, 0, 0));

        // Update pre-blurred wallpaper copy for real frosted-glass widget blur
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        AppTheme.screenW = dm.widthPixels;
        AppTheme.screenH = dm.heightPixels;
        Bitmap oldBlur = AppTheme.blurredWallpaper;
        if (wallpaperBitmap != null && !wallpaperBitmap.isRecycled()) {
            AppTheme.blurredWallpaper = AppTheme.createBlurredWallpaper(this, wallpaperBitmap);
        } else if (hasFancyBg) {
            // Render gradient preset into a small 320x180 bitmap so frosted glass blurs it too
            Bitmap gradBmp = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas gc = new android.graphics.Canvas(gradBmp);
            android.graphics.drawable.Drawable bgDr = wallpaperView.getBackground();
            if (bgDr != null) {
                bgDr.setBounds(0, 0, 320, 180);
                bgDr.draw(gc);
            }
            AppTheme.blurredWallpaper = AppTheme.createBlurredWallpaper(this, gradBmp);
            gradBmp.recycle();
        } else {
            AppTheme.blurredWallpaper = null;
        }
        if (oldBlur != null && oldBlur != AppTheme.blurredWallpaper && !oldBlur.isRecycled()) {
            oldBlur.recycle();
        }

        boolean prev = AppTheme.wallpaperActive;
        AppTheme.wallpaperActive = hasFancyBg;
        if (rebuildCards && prev != hasFancyBg) {
            rebuildGrid();
        } else if (gridArea != null) {
            for (View sv : slotViews) sv.invalidate();
            gridArea.invalidate();
        }
    }

    private View buildCarplaySettingsPage() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, dp(6), dp(12));
        col.addView(label("Apple CarPlay & Android Auto", 24, AppTheme.settingsText, true));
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
        col.addView(label("Система", 24, AppTheme.settingsText, true));
        col.addView(buildLanguageCard());
        col.addView(buildOtaUpdateCard());
        col.addView(buildServiceModeCard());
        col.addView(buildHomeToggleCard());
        col.addView(buildInteractiveStatusBarCard());
        col.addView(buildOverlayTogglesCard());
        col.addView(buildAutoFrontHeatCard());
        col.addView(buildAutoWifiCard());
        col.addView(buildAdbToggleCard());
        col.addView(buildDebugCaptureCard());
        scroll.addView(col);
        return scroll;
    }

    private View buildAutoWifiCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);

        final Switch wifiAutoSw = AppTheme.createSwitch(this);
        wifiAutoSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) setOverlayFlag("auto_wifi", checked);
        });
        box.addView(buildGeelyToggleRow(
                "Автовключение Wi-Fi после запуска авто",
                "Автоматически включает Wi-Fi на ГУ при пробуждении и запуске автомобиля (чтобы машина сама цеплялась к раздаче телефона или домашней сети).",
                wifiAutoSw));

        modalSyncers.add(() -> {
            boolean on = lastStatus != null && lastStatus.getInt("cfg_auto_wifi", 0) == 1;
            wifiAutoSw.setChecked(on);
        });
        return box;
    }

    private View buildAdbToggleCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);

        final Switch adbSw = AppTheme.createSwitch(this);
        adbSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) {
                io.execute(() -> {
                    Bundle ex = new Bundle();
                    ex.putBoolean("enabled", checked);
                    try {
                        Bundle res = getContentResolver().call(HELPER, "adb_set", checked ? "1" : "0", ex);
                        if (res != null) ui.post(() -> render(res, null));
                    } catch (Throwable ignored) { }
                });
            }
        });
        box.addView(buildGeelyToggleRow(
                "Wi-Fi ADB (отладка по сети)",
                "Постоянно держит открытым порт 5555 без автоотключения по таймеру. В Режиме ТО отключается автоматически.",
                adbSw));

        final TextView adbHint = label("Порт: 5555", 14, AppTheme.settingsMuted, false);
        adbHint.setPadding(0, dp(4), 0, 0);
        box.addView(adbHint);

        modalSyncers.add(() -> {
            boolean on = lastStatus != null && lastStatus.getBoolean("adb_enabled", false);
            adbSw.setChecked(on);
            String ip = WallpaperServer.findLanIpv4();
            if (on && ip != null && !ip.isEmpty()) {
                adbHint.setText("adb connect " + ip + ":5555");
            } else {
                adbHint.setText(Strings.tr(on ? "ADB включён (порт 5555)" : "ADB выключен"));
            }
        });
        return box;
    }

    private View buildAutoFrontHeatCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);

        final Switch fhSw = AppTheme.createSwitch(this);
        fhSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) setOverlayFlag("block_auto_fheat", checked);
        });
        box.addView(buildGeelyToggleRow(
                "Отключить автоподогрев лобового стекла",
                "В холод (ниже +5 °C) машина сама включает подогрев лобового при открытии двери и нажатии на педаль тормоза. Если включить этот тумблер, Smart Geely сразу гасит автоматическое включение, но оставляет возможность включить подогрев вручную.",
                fhSw));

        modalSyncers.add(() -> {
            boolean on = lastStatus != null && lastStatus.getInt("cfg_block_auto_fheat", 0) == 1;
            fhSw.setChecked(on);
        });
        return box;
    }

    private View buildDebugCaptureCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);

        final Switch capSw = AppTheme.createSwitch(this);
        capSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) setOverlayFlag("debug_cap", checked);
        });
        box.addView(buildGeelyToggleRow(
                "Панель съёмки экрана (Скрин / Видео)",
                "Показывает плавающие кнопки «📷 Скрин» и «⏺ Видео» поверх всех экранов. Файлы сохраняются в /sdcard/SmartGeely/captures/. Сами кнопки помечены FLAG_SECURE и не попадают на скриншоты и видеозаписи.",
                capSw));

        TextView pathHint = label("Папка сохранения: /sdcard/SmartGeely/captures/", 14, AppTheme.settingsMuted, false);
        pathHint.setPadding(0, dp(4), 0, 0);
        box.addView(pathHint);

        modalSyncers.add(() -> {
            boolean on = lastStatus != null && lastStatus.getInt("cfg_debug_cap", 0) == 1;
            capSw.setChecked(on);
        });
        return box;
    }

    private View buildLanguageCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);

        box.addView(label("Язык интерфейса", 21, AppTheme.settingsText, true));
        TextView hint = label("Переключение языка применяется мгновенно ко всем виджетам и настройкам.",
                15, AppTheme.settingsMuted, false);
        hint.setPadding(0, dp(4), 0, dp(12));
        box.addView(hint);

        final String[] codes = { "ru", "be", "en" };
        final String[] names = { "Русский", "Беларуская", "English" };
        final Button[] btns = new Button[3];
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackground(rounded(AppTheme.settingsBg, 10));
        for (int i = 0; i < 3; i++) {
            final String code = codes[i];
            Button b = actionButton(names[i], AppTheme.settingsBg, AppTheme.settingsText, v -> {
                if (!code.equals(Strings.lang)) {
                    Strings.setLang(prefs, code);
                    boolean wasOpen = modalOpen;
                    buildContentTree();
                    if (wasOpen) openModal();
                }
            });
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            btns[i] = b;
            row.addView(b, new LinearLayout.LayoutParams(0, dp(46), 1f));
        }
        box.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        modalSyncers.add(() -> {
            for (int i = 0; i < 3; i++) {
                boolean active = codes[i].equals(Strings.lang);
                btns[i].setBackground(rounded(active ? AppTheme.GEELY_BLUE : AppTheme.settingsBg, 10));
                btns[i].setTextColor(active ? Color.WHITE : AppTheme.settingsText);
            }
        });
        return box;
    }

    private View buildInteractiveStatusBarCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);

        box.addView(label("Интерактивная мини-шторка", 21, AppTheme.settingsText, true));
        TextView hint = label("Нажмите на элемент, затем на другой, чтобы поменять их местами в верхней шторке",
                15, AppTheme.settingsMuted, false);
        hint.setPadding(0, dp(4), 0, dp(12));
        box.addView(hint);

        // Mini dark status bar preview
        final LinearLayout barPreview = new LinearLayout(this);
        barPreview.setOrientation(LinearLayout.HORIZONTAL);
        barPreview.setGravity(Gravity.CENTER);
        barPreview.setBackground(rounded(0xFF12161E, 12));
        barPreview.setPadding(dp(14), dp(12), dp(14), dp(12));
        box.addView(barPreview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        TextView pctLbl = label("Проценты батареи в шторке", 18, AppTheme.settingsText, false);
        pctLbl.setPadding(0, dp(16), 0, dp(8));
        box.addView(pctLbl);

        final String[] pctNames = { "Снаружи", "Внутри", "Скрыть" };
        final Button[] pctBtns = new Button[3];
        LinearLayout pctRow = new LinearLayout(this);
        pctRow.setOrientation(LinearLayout.HORIZONTAL);
        pctRow.setBackground(rounded(AppTheme.settingsBg, 8));
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            Button b = actionButton(pctNames[i], AppTheme.settingsBg, AppTheme.settingsText,
                    v -> setOverlayInt("batt_pct_mode", mode));
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            pctBtns[i] = b;
            pctRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        box.addView(pctRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        TextView hvacLbl = label("Температура климата в нижней панели", 18, AppTheme.settingsText, false);
        hvacLbl.setPadding(0, dp(16), 0, dp(8));
        box.addView(hvacLbl);

        final String[] hvacNames = { "Градусы (цифры)", "Палочки (штатно)" };
        final Button[] hvacBtns = new Button[2];
        LinearLayout hvacRow = new LinearLayout(this);
        hvacRow.setOrientation(LinearLayout.HORIZONTAL);
        hvacRow.setBackground(rounded(AppTheme.settingsBg, 8));
        for (int i = 0; i < 2; i++) {
            final boolean showDeg = (i == 0);
            Button b = actionButton(hvacNames[i], AppTheme.settingsBg, AppTheme.settingsText,
                    v -> setOverlayFlag("hvac_on", showDeg));
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            hvacBtns[i] = b;
            hvacRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        box.addView(hvacRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        final int[] selectedSlot = { -1 };
        modalSyncers.add(() -> {
            int order = lastStatus != null ? lastStatus.getInt("cfg_top_order", 123) : 123;
            int pctMode = lastStatus != null ? lastStatus.getInt("cfg_batt_pct_mode", 0) : 0;
            boolean hvacDeg = lastStatus == null || lastStatus.getInt("cfg_hvac_on", 1) == 1;
            int[] slots = decodeTopOrder(order);

            barPreview.removeAllViews();
            for (int i = 0; i < 3; i++) {
                final int pos = i;
                int id = slots[i];
                String txt = (id == 1) ? "0°C" : (id == 2 ? (pctMode == 1 ? "[79]" : (pctMode == 2 ? "[ 🔋 ]" : "79%")) : "Wi-Fi");
                boolean sel = (selectedSlot[0] == pos);
                Button chip = actionButton(txt, sel ? AppTheme.GEELY_BLUE : 0xFF232B38, Color.WHITE, v -> {
                    if (selectedSlot[0] < 0) {
                        selectedSlot[0] = pos;
                        syncModal();
                    } else if (selectedSlot[0] == pos) {
                        selectedSlot[0] = -1;
                        syncModal();
                    } else {
                        int a = selectedSlot[0];
                        int tmp = slots[a];
                        slots[a] = slots[pos];
                        slots[pos] = tmp;
                        selectedSlot[0] = -1;
                        int nextOrder = slots[0] * 100 + slots[1] * 10 + slots[2];
                        setOverlayInt("top_order", nextOrder);
                    }
                });
                chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                chip.setPadding(dp(18), 0, dp(18), 0);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
                if (i > 0) clp.leftMargin = dp(12);
                barPreview.addView(chip, clp);
            }

            for (int i = 0; i < 3; i++) {
                boolean active = (pctMode == i);
                pctBtns[i].setBackground(rounded(active ? AppTheme.GEELY_BLUE : AppTheme.settingsBg, 8));
                pctBtns[i].setTextColor(active ? Color.WHITE : AppTheme.settingsText);
            }
            for (int i = 0; i < 2; i++) {
                boolean active = (i == 0) ? hvacDeg : !hvacDeg;
                hvacBtns[i].setBackground(rounded(active ? AppTheme.GEELY_BLUE : AppTheme.settingsBg, 8));
                hvacBtns[i].setTextColor(active ? Color.WHITE : AppTheme.settingsText);
            }
        });
        return box;
    }

    private static int[] decodeTopOrder(int order) {
        int a = (order / 100) % 10;
        int b = (order / 10) % 10;
        int c = order % 10;
        if (a >= 1 && a <= 3 && b >= 1 && b <= 3 && c >= 1 && c <= 3 && a != b && b != c && a != c) {
            return new int[] { a, b, c };
        }
        return new int[] { 1, 2, 3 };
    }

    private View buildWidgetGridTile(final WidgetDef def) {
        final boolean isProtected = DashboardWidgets.isProtectedWidget(def.id);
        final LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(10), dp(12), dp(10), dp(12));

        final IconView iconView = new IconView(this, def.icon, AppTheme.settingsText);
        tile.addView(iconView, new LinearLayout.LayoutParams(dp(40), dp(40)));

        final TextView titleTv = label(def.title, 17, AppTheme.settingsText, false);
        titleTv.setGravity(Gravity.CENTER);
        titleTv.setMaxLines(2);
        titleTv.setPadding(0, dp(6), 0, 0);
        tile.addView(titleTv);

        tile.setOnClickListener(v -> {
            showSettingsInfo(def.title, def.desc);
            boolean on = false;
            for (Placed p : activePlaced) {
                if (p.id.equals(def.id)) { on = true; break; }
            }
            if (!on) {
                tryAddWidgetSmart(def);
            } else if (DashboardPages.canRemoveWidget(pagesState, currentPage, def.id)) {
                saveSpecs(DashboardGrid.remove(currentSpecs, def.id));
            } else {
                String msg = "Нельзя удалить последний виджет «Настройки» — иначе вы не сможете открыть настройки. Сначала добавьте «Настройки» на другой экран.";
                showSettingsInfo("Настройки", msg);
                android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show();
            }
        });

        modalSyncers.add(() -> {
            boolean on = false;
            for (Placed p : activePlaced) {
                if (p.id.equals(def.id)) { on = true; break; }
            }
            tile.setBackground(rounded(on ? AppTheme.GEELY_BLUE : AppTheme.settingsPanel, 10));
            iconView.setTint(on ? Color.WHITE : AppTheme.settingsText);
            titleTv.setTextColor(on ? Color.WHITE : AppTheme.settingsText);
            titleTv.setTypeface(AppTheme.font(on));
        });
        return tile;
    }

    private boolean fitsInGrid(List<Spec> candidate, String targetId) {
        List<Placed> placed = DashboardGrid.place(candidate);
        for (Placed p : placed) {
            if (p.id.equals(targetId)) return true;
        }
        return false;
    }

    private void tryAddWidgetSmart(WidgetDef def) {
        // 1. Try default size first
        List<Spec> defCand = DashboardGrid.upsert(currentSpecs, def.id, def.defaultSpanX, def.defaultSpanY);
        if (fitsInGrid(defCand, def.id)) {
            saveSpecs(defCand);
            return;
        }
        // 2. Fallback: try smallest available sizes (ascending by area)
        List<int[]> candidates = new ArrayList<>();
        if (def.sizes != null) {
            for (int[] s : def.sizes) candidates.add(s);
        }
        candidates.add(new int[] { def.minSpanX, def.minSpanY });
        candidates.add(new int[] { 1, 1 });
        java.util.Collections.sort(candidates, (a, b) -> Integer.compare(a[0] * a[1], b[0] * b[1]));
        for (int[] sz : candidates) {
            int sx = Math.max(def.minSpanX, sz[0]);
            int sy = Math.max(def.minSpanY, sz[1]);
            List<Spec> cand = DashboardGrid.upsert(currentSpecs, def.id, sx, sy);
            if (fitsInGrid(cand, def.id)) {
                saveSpecs(cand);
                android.widget.Toast.makeText(this,
                        "Добавлено в компактном размере (" + sx + "×" + sy + ")",
                        android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
        }
        // 3. No free space even at minimum size
        showSettingsInfo("Нет места на экране",
                "На текущем экране недостаточно свободных ячеек для виджета «" + def.title
                        + "». Уменьшите/удалите другой виджет или добавьте новый экран.");
        android.widget.Toast.makeText(this,
                "Нет места на экране — уменьшите виджеты или добавьте новый экран",
                android.widget.Toast.LENGTH_LONG).show();
    }

    private View buildWidgetPickerRow(WidgetDef def) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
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
        txt.addView(label(def.title, 21, AppTheme.settingsText, true));
        txt.addView(label(def.desc, 15, AppTheme.settingsMuted, false));
        top.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Switch sw = AppTheme.createSwitch(this);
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
            Button b = actionButton(sx + "×" + sy, AppTheme.settingsRow, AppTheme.settingsText,
                    v -> saveSpecs(DashboardGrid.upsert(currentSpecs, def.id, sx, sy)));
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            b.setPadding(dp(10), 0, dp(10), 0);
            sBtns[i] = b;
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(40), 1f);
            sp.setMargins(dp(2), 0, dp(2), 0);
            controls.addView(b, sp);
        }
        box.addView(controls);

        final boolean isProtected = DashboardWidgets.isProtectedWidget(def.id);
        sw.setOnCheckedChangeListener((v, checked) -> {
            if (updatingControls) return;
            if (checked) {
                saveSpecs(DashboardGrid.upsert(currentSpecs, def.id, def.defaultSpanX, def.defaultSpanY));
            } else if (!isProtected) {
                saveSpecs(DashboardGrid.remove(currentSpecs, def.id));
            } else {
                // Keep protected widget enabled
                v.setChecked(true);
            }
        });

        modalSyncers.add(() -> {
            Placed placed = null;
            for (Placed p : activePlaced) {
                if (p.id.equals(def.id)) { placed = p; break; }
            }
            boolean on = placed != null;
            sw.setChecked(on);
            sw.setEnabled(!isProtected || !on);
            controls.setVisibility(on ? View.VISIBLE : View.GONE);
            if (placed != null) {
                for (int i = 0; i < dims.length; i++) {
                    boolean active = placed.spanX == dims[i][0] && placed.spanY == dims[i][1];
                    sBtns[i].setBackground(rounded(active ? AppTheme.GEELY_BLUE : AppTheme.settingsRow, 8));
                    sBtns[i].setTextColor(active ? Color.WHITE : AppTheme.settingsText);
                }
            }
        });
        return box;
    }

    private View buildServiceModeCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);

        box.addView(label("Режим ТО (скрыть Smart Geely)", 21, AppTheme.settingsText, true));
        TextView hint = label(
                "Полностью скрывает иконку приложения, шторку, градусы климата, звук AVAS, голос и ADB перед визитом к дилеру.\n"
                        + "Вернуть обратно: 5 быстрых нажатий кнопки голоса на руле (в P) или кнопка «Выйти из ТО» в админке.",
                15, AppTheme.settingsMuted, false);
        hint.setPadding(0, dp(6), 0, dp(12));
        box.addView(hint);

        Button btn = actionButton("Скрыть приложение (Режим ТО)", AppTheme.badBg, AppTheme.bad,
                v -> confirmEnterServiceMode());
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        box.addView(btn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        return box;
    }

    private void confirmEnterServiceMode() {
        new android.app.AlertDialog.Builder(this)
                .setTitle(Strings.tr("Включить Режим ТО?"))
                .setMessage(Strings.tr("Smart Geely полностью скроется (иконка, шторка, AVAS, голос и ADB).\n\n"
                        + "Чтобы вернуть приложение после ТО:\n"
                        + "• Офлайн: в режиме P быстро нажмите кнопку голоса на руле 5 раз подряд (за 6 сек).\n"
                        + "• Онлайн: подключите Wi-Fi и нажмите «Выйти из ТО» в админке."))
                .setPositiveButton(Strings.tr("Скрыть сейчас"), (d, w) -> {
                    if (modalOpen) closeModal();
                    io.execute(() -> {
                        try {
                            getContentResolver().call(HELPER, "service_mode_enter", null, null);
                        } catch (Throwable ignored) { }
                        ui.post(this::finishAndRemoveTask);
                    });
                })
                .setNegativeButton(Strings.tr("Отмена"), null)
                .show();
    }

    private View buildHomeToggleCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        box.setLayoutParams(lp);

        final Switch homeSw = AppTheme.createSwitch(this);
        homeSw.setText("Перехватывать кнопку «Главная» (HOME)");
        homeSw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        homeSw.setTextColor(AppTheme.settingsText);
        box.addView(homeSw);

        final TextView note = label("", 16, AppTheme.settingsMuted, false);
        note.setPadding(0, dp(6), 0, dp(10));
        box.addView(note);

        final Button chooseBtn = actionButton("Выбрать лаунчер в Android", AppTheme.settingsRow, AppTheme.settingsText,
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
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);

        final Switch cpSw = AppTheme.createSwitch(this);
        cpSw.setText("Беспроводной CarPlay (без провода)");
        cpSw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        cpSw.setTextColor(AppTheme.settingsText);
        box.addView(cpSw);

        final TextView note = label("", 16, AppTheme.settingsMuted, false);
        note.setPadding(0, dp(8), 0, dp(12));
        box.addView(note);

        final Button connectBtn = actionButton("Подключить CarPlay сейчас", AppTheme.GEELY_BLUE, Color.WHITE,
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
                note.setTextColor(lastCpWirelessMsg.startsWith("ok") || lastCpWirelessMsg.startsWith("target=") ? AppTheme.good : AppTheme.GEELY_BLUE);
            } else {
                note.setText(on
                        ? "Включено: автоподключение при пробуждении машины и подключении iPhone по Bluetooth."
                        : "Включает беспроводной CarPlay (5 ГГц точка доступа + Bonjour-мост). Проводной CarPlay тоже поддерживается.");
                note.setTextColor(AppTheme.settingsMuted);
            }
        });
        return box;
    }

    private String lastRenderedBtDevices = null;
    private String lastRenderedTargetMac = null;

    private View buildCarplayDevicePickerCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        box.setLayoutParams(lp);

        box.addView(label("Устройство для запуска CarPlay", 21, AppTheme.settingsText, true));
        TextView hint = label("Выберите телефон, на который запускать беспроводной CarPlay (или «Авто» — любой подключённый по Bluetooth).", 15, AppTheme.settingsMuted, false);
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
        row.setBackground(rounded(selected ? 0x261366F5 : AppTheme.settingsRow, 12));
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.addView(label((selected ? "● " : "") + name, 20, selected ? AppTheme.GEELY_BLUE : AppTheme.settingsText, selected));
        if (!mac.isEmpty()) {
            String sub = mac + (connected ? "  •  Подключён" : "  •  Не подключён");
            info.addView(label(sub, 15, connected ? AppTheme.good : AppTheme.settingsMuted, false));
        }
        row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!mac.isEmpty()) {
            Button launchBtn = actionButton("Запустить", selected ? AppTheme.GEELY_BLUE : AppTheme.settingsRow, selected ? Color.WHITE : AppTheme.settingsText,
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
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.setLayoutParams(lp);

        box.addView(label("Оверлей в шторке и внизу", 21, AppTheme.settingsText, true));
        addOverlaySwitch(box, "top_on", "Заряд и температура сверху");
        addOverlaySwitch(box, "w_on", "Кнопка Wi-Fi в шторке");
        addOverlaySwitch(box, "hvac_on", "Температура климата снизу");
        return box;
    }

    private void addOverlaySwitch(LinearLayout parent, String key, String title) {
        final Switch sw = AppTheme.createSwitch(this);
        sw.setText(title);
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        sw.setTextColor(AppTheme.settingsText);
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
        syncSystemDarkFromConfig(getResources().getConfiguration(), false);
        ensureThemeMatchesBuiltUi();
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
        if (soundUploadServer != null && soundUploadServer.isRunning()) {
            soundUploadServer.stop();
        }
    }

    private View buildSoundSettingsPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, dp(8), dp(24));

        // 1. Speed limit alert master switch
        final Switch spdSw = AppTheme.createSwitch(this);
        spdSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) setOverlayFlag("spd_on", checked);
        });
        col.addView(buildGeelyToggleRow("Оповещение о превышении скорости",
                "При превышении порога сверху на 2 секунды всплывает баннер с крестиком и звуковым сигналом (работает поверх CarPlay и всех приложений). После срабатывания включается кулдаун.",
                spdSw));

        // 2. Speed threshold (stepper + presets)
        final TextView limHdr = label("Порог скорости: 70 км/ч", 22, AppTheme.settingsText, false);
        limHdr.setPadding(0, dp(22), 0, dp(10));
        col.addView(limHdr);

        LinearLayout stepRow = new LinearLayout(this);
        stepRow.setOrientation(LinearLayout.HORIZONTAL);
        stepRow.setGravity(Gravity.CENTER_VERTICAL);
        stepRow.setBackground(rounded(AppTheme.settingsPanel, 8));
        LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        Button minus5Btn = actionButton("− 5", AppTheme.settingsPanel, AppTheme.settingsText, v -> {
            int cur = lastStatus != null ? lastStatus.getInt("cfg_spd_kmh", 70) : 70;
            setOverlayInt("spd_kmh", Math.max(5, cur - 5));
        });
        minus5Btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        Button minus1Btn = actionButton("− 1", AppTheme.settingsPanel, AppTheme.settingsText, v -> {
            int cur = lastStatus != null ? lastStatus.getInt("cfg_spd_kmh", 70) : 70;
            setOverlayInt("spd_kmh", Math.max(5, cur - 1));
        });
        minus1Btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        final TextView curLimTv = label("70 км/ч", 22, AppTheme.GEELY_BLUE, true);
        curLimTv.setGravity(Gravity.CENTER);
        Button plus1Btn = actionButton("+ 1", AppTheme.settingsPanel, AppTheme.settingsText, v -> {
            int cur = lastStatus != null ? lastStatus.getInt("cfg_spd_kmh", 70) : 70;
            setOverlayInt("spd_kmh", Math.min(180, cur + 1));
        });
        plus1Btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        Button plus5Btn = actionButton("+ 5", AppTheme.settingsPanel, AppTheme.settingsText, v -> {
            int cur = lastStatus != null ? lastStatus.getInt("cfg_spd_kmh", 70) : 70;
            setOverlayInt("spd_kmh", Math.min(180, cur + 5));
        });
        plus5Btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        stepRow.addView(minus5Btn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        stepRow.addView(minus1Btn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        stepRow.addView(curLimTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.4f));
        stepRow.addView(plus1Btn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        stepRow.addView(plus5Btn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        col.addView(stepRow, srp);

        final int[] limPresets = { 60, 70, 80, 90, 110 };
        final Button[] limBtns = new Button[limPresets.length];
        LinearLayout limRow = new LinearLayout(this);
        limRow.setOrientation(LinearLayout.HORIZONTAL);
        limRow.setBackground(rounded(AppTheme.settingsPanel, 8));
        LinearLayout.LayoutParams lrp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        lrp.topMargin = dp(8);
        for (int i = 0; i < limPresets.length; i++) {
            final int lv = limPresets[i];
            Button b = actionButton(String.valueOf(lv), AppTheme.settingsPanel, AppTheme.settingsText,
                    v -> setOverlayInt("spd_kmh", lv));
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            limBtns[i] = b;
            limRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        col.addView(limRow, lrp);

        // 3. Cooldown selector
        TextView cdHdr = label("Кулдаун между оповещениями", 22, AppTheme.settingsText, false);
        cdHdr.setPadding(0, dp(22), 0, dp(10));
        col.addView(cdHdr);

        final int[] cdVals = { 10, 12, 15, 30 };
        final Button[] cdBtns = new Button[cdVals.length];
        LinearLayout cdRow = new LinearLayout(this);
        cdRow.setOrientation(LinearLayout.HORIZONTAL);
        cdRow.setBackground(rounded(AppTheme.settingsPanel, 8));
        for (int i = 0; i < cdVals.length; i++) {
            final int cv = cdVals[i];
            Button b = actionButton(cv + " сек", AppTheme.settingsPanel, AppTheme.settingsText,
                    v -> setOverlayInt("spd_cd", cv));
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            cdBtns[i] = b;
            cdRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        col.addView(cdRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));

        // 4. Alert sound selector
        TextView sndHdr = label("Звук оповещения", 22, AppTheme.settingsText, false);
        sndHdr.setPadding(0, dp(22), 0, dp(10));
        col.addView(sndHdr);

        final int[] sndIds = { 0, 1, 2, 3, 4 };
        final String[] sndNames = { "Без звука", "Динь-дон", "Мягкий", "Двойной", "Свой" };
        final Button[] sndBtns = new Button[sndIds.length];
        LinearLayout sndRow = new LinearLayout(this);
        sndRow.setOrientation(LinearLayout.HORIZONTAL);
        sndRow.setBackground(rounded(AppTheme.settingsPanel, 8));
        for (int i = 0; i < sndIds.length; i++) {
            final int sid = sndIds[i];
            Button b = actionButton(sndNames[i], AppTheme.settingsPanel, AppTheme.settingsText,
                    v -> setOverlayInt("spd_snd", sid));
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            sndBtns[i] = b;
            sndRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        col.addView(sndRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        // Test & QR Upload buttons
        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        arp.topMargin = dp(12);

        Button testBtn = actionButton("Проверить оповещение", AppTheme.GEELY_BLUE, Color.WHITE,
                v -> testSpeedAlert());
        testBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        actRow.addView(testBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        final Button clearSndBtn = actionButton("Удалить свой звук", AppTheme.badBg, AppTheme.bad,
                v -> clearCustomSound("speed"));
        clearSndBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.85f);
        clp.leftMargin = dp(10);
        actRow.addView(clearSndBtn, clp);
        col.addView(actRow, arp);

        // 5. Custom AVAS (exterior speaker bus6_avas_out)
        TextView avasTitle = label("Свой звук движения AVAS (внешний динамик)", 22, AppTheme.settingsText, true);
        avasTitle.setPadding(0, dp(28), 0, dp(8));
        col.addView(avasTitle);

        final Switch avasSw = AppTheme.createSwitch(this);
        avasSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) setOverlayFlag("avas_on", checked);
        });
        col.addView(buildGeelyToggleRow("Свой звук AVAS при движении (1–30 км/ч)",
                "При включении штатный AVAS приглушается, а при движении в D/R на скорости 1–30 км/ч на внешний динамик (bus6_avas_out) циклично выводится загруженный звук. Используйте только безопасный для пешеходов звук.",
                avasSw));

        final TextView avasFileTv = label("Файл AVAS не загружен", 16, AppTheme.settingsMuted, false);
        avasFileTv.setPadding(0, dp(6), 0, dp(8));
        col.addView(avasFileTv);

        final TextView avasVolTv = label("Громкость AVAS · 80%", 18, AppTheme.settingsText, false);
        avasVolTv.setPadding(0, dp(8), 0, dp(4));
        col.addView(avasVolTv);

        final SeekBar avasVolBar = AppTheme.createSlider(this);
        avasVolBar.setMax(90); // 10..100%
        avasVolBar.setProgress(70);
        avasVolBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                int pct = 10 + progress;
                avasVolTv.setText(Strings.tr("Громкость AVAS · " + pct + "%"));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                setOverlayInt("avas_vol", 10 + sb.getProgress());
            }
        });
        LinearLayout.LayoutParams avbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        avbp.bottomMargin = dp(10);
        col.addView(avasVolBar, avbp);

        LinearLayout avasActRow = new LinearLayout(this);
        avasActRow.setOrientation(LinearLayout.HORIZONTAL);
        final Button testAvasBtn = actionButton("Проверить AVAS (снаружи)", AppTheme.GEELY_BLUE, Color.WHITE,
                v -> testExternalSound("avas"));
        testAvasBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        avasActRow.addView(testAvasBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        final Button clearAvasBtn = actionButton("Удалить AVAS", AppTheme.badBg, AppTheme.bad,
                v -> clearCustomSound("avas"));
        clearAvasBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        LinearLayout.LayoutParams calp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.7f);
        calp.leftMargin = dp(10);
        avasActRow.addView(clearAvasBtn, calp);
        col.addView(avasActRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));

        // 6. Custom Car Lock Sound (exterior speaker bus6_avas_out)
        TextView lockTitle = label("Звук закрытия авто (внешний динамик)", 22, AppTheme.settingsText, true);
        lockTitle.setPadding(0, dp(26), 0, dp(8));
        col.addView(lockTitle);

        final Switch lockSw = AppTheme.createSwitch(this);
        lockSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) setOverlayFlag("lock_snd_on", checked);
        });
        col.addView(buildGeelyToggleRow("Проигрывать звук при закрытии замков",
                "При запирании дверей на внешний динамик (bus6_avas_out) проигрывается загруженный аудиофайл.",
                lockSw));

        final TextView lockFileTv = label("Файл закрытия не загружен", 16, AppTheme.settingsMuted, false);
        lockFileTv.setPadding(0, dp(6), 0, dp(8));
        col.addView(lockFileTv);

        LinearLayout lockActRow = new LinearLayout(this);
        lockActRow.setOrientation(LinearLayout.HORIZONTAL);
        final Button testLockBtn = actionButton("Проверить закрытие (снаружи)", AppTheme.GEELY_BLUE, Color.WHITE,
                v -> testExternalSound("lock"));
        testLockBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        lockActRow.addView(testLockBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        final Button clearLockBtn = actionButton("Удалить звук", AppTheme.badBg, AppTheme.bad,
                v -> clearCustomSound("lock"));
        clearLockBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        LinearLayout.LayoutParams cllp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.7f);
        cllp.leftMargin = dp(10);
        lockActRow.addView(clearLockBtn, cllp);
        col.addView(lockActRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));

        // 7. Door & Media section (separate from Speed Alert)
        TextView doorMediaTitle = label("Дверь и мультимедиа", 22, AppTheme.settingsText, true);
        doorMediaTitle.setPadding(0, dp(26), 0, dp(8));
        col.addView(doorMediaTitle);

        final Switch doorPauseSw = AppTheme.createSwitch(this);
        doorPauseSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) setOverlayFlag("door_pause_audio", checked);
        });
        col.addView(buildGeelyToggleRow("Пауза музыки при открытии двери водителя",
                "При открытии водительской двери музыка автоматически ставится на паузу, а после закрытия двери — возобновляется (только если она играла до открытия).",
                doorPauseSw));

        // 8. Unified QR Wi-Fi uploader for all 3 sounds (Speed / AVAS / Lock)
        final LinearLayout qrBox = new LinearLayout(this);
        qrBox.setOrientation(LinearLayout.HORIZONTAL);
        qrBox.setGravity(Gravity.CENTER_VERTICAL);
        qrBox.setBackground(rounded(AppTheme.settingsPanel, 12));
        qrBox.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams qbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qbp.topMargin = dp(20);

        final ImageView qrImg = new ImageView(this);
        qrImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams qip = new LinearLayout.LayoutParams(dp(140), dp(140));
        qip.rightMargin = dp(16);
        qrBox.addView(qrImg, qip);

        LinearLayout qrTxt = new LinearLayout(this);
        qrTxt.setOrientation(LinearLayout.VERTICAL);
        qrTxt.addView(label("Загрузить звуки с телефона (QR)", 19, AppTheme.settingsText, true));
        final TextView qrUrlTv = label("Скорость, AVAS и закрытие авто — на одной странице", 15, AppTheme.settingsMuted, false);
        qrUrlTv.setPadding(0, dp(4), 0, dp(8));
        qrTxt.addView(qrUrlTv);
        final TextView sndStatusTv = label("", 15, AppTheme.settingsGoodText, false);
        qrTxt.addView(sndStatusTv);
        qrBox.addView(qrTxt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(qrBox, qbp);

        modalSyncers.add(() -> {
            boolean on = lastStatus != null && lastStatus.getInt("cfg_spd_on", 0) == 1;
            int lim = lastStatus != null ? lastStatus.getInt("cfg_spd_kmh", 70) : 70;
            int cd = lastStatus != null ? lastStatus.getInt("cfg_spd_cd", 12) : 12;
            int snd = lastStatus != null ? lastStatus.getInt("cfg_spd_snd", 2) : 2;
            boolean hasCustom = lastStatus != null && lastStatus.getBoolean("spd_snd_custom", false);
            String customName = lastStatus != null ? lastStatus.getString("spd_snd_name", "") : "";

            boolean avasOn = lastStatus != null && lastStatus.getInt("cfg_avas_on", 0) == 1;
            boolean hasAvas = lastStatus != null && lastStatus.getBoolean("avas_snd_custom", false);
            String avasName = lastStatus != null ? lastStatus.getString("avas_snd_name", "") : "";

            boolean lockOn = lastStatus != null && lastStatus.getInt("cfg_lock_snd_on", 0) == 1;
            boolean hasLock = lastStatus != null && lastStatus.getBoolean("lock_snd_custom", false);
            String lockName = lastStatus != null ? lastStatus.getString("lock_snd_name", "") : "";
            boolean doorPauseOn = lastStatus != null && lastStatus.getInt("cfg_door_pause_audio", 0) == 1;

            spdSw.setChecked(on);
            doorPauseSw.setChecked(doorPauseOn);
            limHdr.setText("Порог скорости: " + lim + " км/ч");
            curLimTv.setText(lim + " км/ч");
            for (int i = 0; i < limPresets.length; i++) {
                boolean sel = (limPresets[i] == lim);
                limBtns[i].setBackground(rounded(sel ? AppTheme.GEELY_BLUE : AppTheme.settingsPanel, 8));
                limBtns[i].setTextColor(sel ? Color.WHITE : AppTheme.settingsText);
            }
            for (int i = 0; i < cdVals.length; i++) {
                boolean sel = (cdVals[i] == cd);
                cdBtns[i].setBackground(rounded(sel ? AppTheme.GEELY_BLUE : AppTheme.settingsPanel, 8));
                cdBtns[i].setTextColor(sel ? Color.WHITE : AppTheme.settingsText);
            }
            for (int i = 0; i < sndIds.length; i++) {
                boolean sel = (sndIds[i] == snd);
                boolean enabled = (sndIds[i] != 4 || hasCustom);
                sndBtns[i].setEnabled(enabled);
                sndBtns[i].setAlpha(enabled ? 1f : 0.4f);
                sndBtns[i].setBackground(rounded(sel ? AppTheme.GEELY_BLUE : AppTheme.settingsPanel, 8));
                sndBtns[i].setTextColor(sel ? Color.WHITE : AppTheme.settingsText);
            }
            clearSndBtn.setEnabled(hasCustom);
            clearSndBtn.setAlpha(hasCustom ? 1f : 0.35f);

            avasSw.setChecked(avasOn);
            avasSw.setEnabled(hasAvas);
            avasFileTv.setText(hasAvas ? ("Загружен: " + avasName) : "Файл AVAS не загружен — отсканируйте QR ниже");
            int avasVol = lastStatus != null ? lastStatus.getInt("cfg_avas_vol", 80) : 80;
            avasVol = Math.max(10, Math.min(100, avasVol));
            avasVolTv.setText("Громкость AVAS · " + avasVol + "%");
            if (!avasVolBar.isPressed()) avasVolBar.setProgress(avasVol - 10);
            testAvasBtn.setEnabled(hasAvas);
            testAvasBtn.setAlpha(hasAvas ? 1f : 0.4f);
            clearAvasBtn.setEnabled(hasAvas);
            clearAvasBtn.setAlpha(hasAvas ? 1f : 0.35f);

            lockSw.setChecked(lockOn);
            lockSw.setEnabled(hasLock);
            lockFileTv.setText(hasLock ? ("Загружен: " + lockName) : "Файл закрытия не загружен — отсканируйте QR ниже");
            testLockBtn.setEnabled(hasLock);
            testLockBtn.setAlpha(hasLock ? 1f : 0.4f);
            clearLockBtn.setEnabled(hasLock);
            clearLockBtn.setAlpha(hasLock ? 1f : 0.35f);

            // Start QR sound uploader only while "Звуки" tab (index 2) is open
            if (modalOpen && activeSettingsTab == 2) {
                if (soundUploadServer == null) {
                    soundUploadServer = new SoundUploadServer((target, name, data) ->
                            ui.post(() -> uploadCustomSound(target, name, data)));
                }
                if (!soundUploadServer.isRunning()) soundUploadServer.start();
                String wpUrl = WallpaperServer.findLocalUrl();
                if (wpUrl != null) {
                    String url = wpUrl.replace(":" + WallpaperServer.PORT, ":" + SoundUploadServer.PORT);
                    qrUrlTv.setText("Отсканируйте QR или откройте: " + url);
                    if (!url.equals(lastSoundQrUrl) || soundQrBitmap == null) {
                        lastSoundQrUrl = url;
                        if (soundQrBitmap != null && !soundQrBitmap.isRecycled()) soundQrBitmap.recycle();
                        soundQrBitmap = QrCode.render(url, dp(140));
                    }
                    qrImg.setImageBitmap(soundQrBitmap);
                    qrImg.setVisibility(View.VISIBLE);
                } else {
                    qrUrlTv.setText("Подключите авто к Wi-Fi / точке доступа телефона");
                    qrImg.setVisibility(View.GONE);
                }
            } else if (soundUploadServer != null && soundUploadServer.isRunning()) {
                soundUploadServer.stop();
            }

            if (!soundStatusMsg.isEmpty()) {
                sndStatusTv.setText(soundStatusMsg);
            } else if (hasCustom && !customName.isEmpty()) {
                sndStatusTv.setText("Загружен файл: " + customName);
            } else {
                sndStatusTv.setText("Форматы: .mp3, .wav, .ogg, .m4a (до 3 МБ)");
            }
        });

        scroll.addView(col);
        return scroll;
    }

    private void syncModal() {
        if (!rebuildingUi && (builtForDark == null || builtForDark != AppTheme.dark)) {
            rebuildUiForTheme();
            return;
        }
        updatingControls = true;
        for (Runnable r : modalSyncers) r.run();
        Strings.translateTree(modalBackdrop);
        updatingControls = false;
    }

    // ---------------------------------------------------------------- visual wallpaper gallery modal

    private static final class WallpaperItem {
        final String title;
        final String presetId;
        final File file;
        final String resPkg;
        final int resId;
        final boolean isSystemCurrent;
        final String zipPath;
        final String zipEntry;

        WallpaperItem(String title, String presetId, File file, String resPkg, int resId, boolean isSystemCurrent) {
            this(title, presetId, file, resPkg, resId, isSystemCurrent, null, null);
        }

        WallpaperItem(String title, String presetId, File file, String resPkg, int resId,
                      boolean isSystemCurrent, String zipPath, String zipEntry) {
            this.title = title;
            this.presetId = presetId;
            this.file = file;
            this.resPkg = resPkg;
            this.resId = resId;
            this.isSystemCurrent = isSystemCurrent;
            this.zipPath = zipPath;
            this.zipEntry = zipEntry;
        }
    }

    private void openWallpaperGalleryDialog() {
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(AppTheme.settingsBg);
        root.setPadding(dp(36), dp(28), dp(36), dp(28));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(label("Выбор обоев", 28, AppTheme.settingsText, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button closeBtn = actionButton("✕  Закрыть", AppTheme.settingsPanel, AppTheme.settingsText, v -> dlg.dismiss());
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        closeBtn.setPadding(dp(20), 0, dp(20), 0);
        hdr.addView(closeBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(50)));
        root.addView(hdr);

        final TextView subTv = label("Поиск системных и загруженных обоев...", 17, AppTheme.settingsMuted, false);
        subTv.setPadding(0, dp(6), 0, dp(16));
        root.addView(subTv);

        ScrollView scroll = new ScrollView(this);
        final LinearLayout gridCol = new LinearLayout(this);
        gridCol.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(gridCol);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dlg.setContentView(root);
        dlg.show();

        io.execute(() -> {
            final List<WallpaperItem> items = collectAvailableWallpapers();
            ui.post(() -> {
                if (!dlg.isShowing()) return;
                subTv.setText(Strings.tr("Доступно обоев: " + items.size() + " · нажмите на плитку, чтобы применить"));
                gridCol.removeAllViews();
                int cols = 4;
                String curSpec = prefs.getString(KEY_WALLPAPER, "default");
                for (int i = 0; i < items.size(); i += cols) {
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(196));
                    if (i > 0) rlp.topMargin = dp(14);
                    for (int c = 0; c < cols; c++) {
                        int idx = i + c;
                        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                        if (c > 0) clp.leftMargin = dp(14);
                        if (idx < items.size()) {
                            row.addView(buildWallpaperThumbTile(items.get(idx), curSpec, dlg), clp);
                        } else {
                            row.addView(new View(this), clp);
                        }
                    }
                    gridCol.addView(row, rlp);
                }
            });
        });
    }

    private View buildWallpaperThumbTile(final WallpaperItem item, String curSpec, final android.app.Dialog dlg) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        boolean active = (item.presetId != null && item.presetId.equals(curSpec));
        tile.setBackground(AppTheme.cardDrawable(this, AppTheme.settingsPanel,
                active ? AppTheme.GEELY_BLUE : AppTheme.settingsDivider, 12));
        tile.setPadding(dp(8), dp(8), dp(8), dp(8));

        final ImageView preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if ("default".equals(item.presetId)) {
            preview.setBackgroundColor(AppTheme.bg);
        } else if ("ocean".equals(item.presetId)) {
            preview.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF0A192F, 0xFF112D4E, 0xFF0F4C5C}));
        } else if ("aurora".equals(item.presetId)) {
            preview.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF0B1F1E, 0xFF123C3B, 0xFF1B2B4B}));
        } else if ("sunset".equals(item.presetId)) {
            preview.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF1F1222, 0xFF3E1F31, 0xFF5A2E1F}));
        } else {
            preview.setBackgroundColor(0xFF1E242E);
            io.execute(() -> {
                final Bitmap thumb = loadWallpaperThumb(item);
                if (thumb != null) {
                    ui.post(() -> preview.setImageBitmap(thumb));
                }
            });
        }
        tile.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView tv = label(item.title, 16, active ? AppTheme.GEELY_BLUE : AppTheme.settingsText, active);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(0, dp(6), 0, 0);
        tile.addView(tv);

        tile.setOnClickListener(v -> {
            if (item.presetId != null && !"custom".equals(item.presetId)) {
                prefs.edit().putString(KEY_WALLPAPER, item.presetId).apply();
                applyWallpaper(true);
                syncModal();
                dlg.dismiss();
            } else if ("custom".equals(item.presetId)) {
                prefs.edit().putString(KEY_WALLPAPER, "custom").apply();
                applyWallpaper(true);
                syncModal();
                dlg.dismiss();
            } else {
                io.execute(() -> {
                    boolean ok = applyExternalWallpaperItem(item);
                    ui.post(() -> {
                        if (ok) {
                            prefs.edit().putString(KEY_WALLPAPER, "custom").apply();
                            wallpaperStatusMsg = "Установлены обои: " + item.title;
                            applyWallpaper(true);
                            syncModal();
                            dlg.dismiss();
                        }
                    });
                });
            }
        });
        return tile;
    }

    private List<WallpaperItem> collectAvailableWallpapers() {
        List<WallpaperItem> out = new ArrayList<>();
        out.add(new WallpaperItem("Стандарт", "default", null, null, 0, false));
        out.add(new WallpaperItem("Океан", "ocean", null, null, 0, false));
        out.add(new WallpaperItem("Сияние", "aurora", null, null, 0, false));
        out.add(new WallpaperItem("Закат", "sunset", null, null, 0, false));

        File customFile = new File(getFilesDir(), CUSTOM_WALLPAPER_FILE);
        if (customFile.isFile() && customFile.length() > 0) {
            out.add(new WallpaperItem("Мои обои", "custom", customFile, null, 0, false));
        }

        try {
            android.app.WallpaperManager wm = android.app.WallpaperManager.getInstance(this);
            if (wm != null && wm.peekDrawable() != null) {
                out.add(new WallpaperItem("Текущие Geely", null, null, null, 0, true));
            }
        } catch (Throwable ignored) { }

        // 1. Geely / Flyme Auto system wallpaper directories (recursive, filter by real HD size)
        int sysIdx = 0;
        File[] sysDirs = {
                new File("/system/customizecenter/wallpaper"),
                new File("/system/media/wallpaper"),
                new File("/system/media/wallpapers"),
                new File("/system/etc/wallpaper"),
                new File("/vendor/etc/wallpaper")
        };
        List<File> sysFiles = new ArrayList<>();
        for (File d : sysDirs) {
            collectImagesRecursive(d, sysFiles, 3, 24);
        }
        for (File f : sysFiles) {
            if (f.length() < 30_000) continue;
            String lo = f.getName().toLowerCase(Locale.US);
            if (lo.contains("thumb") || lo.contains("icon") || lo.contains("preview") || lo.contains("small")) continue;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth >= 800 && o.outHeight >= 400) {
                sysIdx++;
                out.add(new WallpaperItem("Geely " + sysIdx, null, f, null, 0, false));
            }
        }

        // 2. Scan GeelyAutoWallpaperLauncher.apk directly as ZipFile (catches res/drawable* & assets/)
        String[] apkPaths = {
                "/system/priv-app/GeelyAutoWallpaperLauncher/GeelyAutoWallpaperLauncher.apk"
        };
        for (String apkPath : apkPaths) {
            File apkFile = new File(apkPath);
            if (!apkFile.isFile()) continue;
            try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(apkFile)) {
                java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zf.entries();
                int apkAdded = 0;
                while (en.hasMoreElements() && apkAdded < 16) {
                    java.util.zip.ZipEntry ze = en.nextElement();
                    if (ze.isDirectory() || ze.getSize() < 40_000) continue;
                    String name = ze.getName();
                    String lo = name.toLowerCase(Locale.US);
                    if (!(lo.endsWith(".jpg") || lo.endsWith(".jpeg") || lo.endsWith(".png") || lo.endsWith(".webp"))) {
                        continue;
                    }
                    if (lo.contains("thumb") || lo.contains("icon") || lo.contains("ic_") || lo.contains("btn")) continue;
                    try (InputStream is = zf.getInputStream(ze)) {
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inJustDecodeBounds = true;
                        BitmapFactory.decodeStream(is, null, o);
                        if (o.outWidth >= 800 && o.outHeight >= 400) {
                            sysIdx++;
                            apkAdded++;
                            out.add(new WallpaperItem("Geely " + sysIdx, null, null, null, 0, false, apkPath, name));
                        }
                    } catch (Throwable ignored) { }
                }
            } catch (Throwable ignored) { }
        }

        // 3. User-uploaded (QR) & /sdcard images
        File[] userDirs = {
                new File(getFilesDir(), "wallpapers"),
                new File("/sdcard/Wallpapers"),
                new File("/sdcard/Pictures"),
                new File("/sdcard/Download")
        };
        int fileCount = 0;
        for (File d : userDirs) {
            if (!d.isDirectory()) continue;
            File[] files = d.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (fileCount >= 16) break;
                if (!f.isFile() || f.length() < 20_000) continue;
                String lo = f.getName().toLowerCase(Locale.US);
                if (lo.endsWith(".jpg") || lo.endsWith(".jpeg") || lo.endsWith(".png") || lo.endsWith(".webp")) {
                    out.add(new WallpaperItem(f.getName(), null, f, null, 0, false));
                    fileCount++;
                }
            }
        }
        return out;
    }

    private static void collectImagesRecursive(File dir, List<File> out, int depth, int limit) {
        if (dir == null || !dir.isDirectory() || depth < 0 || out.size() >= limit) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : files) {
            if (out.size() >= limit) return;
            if (f.isDirectory()) {
                collectImagesRecursive(f, out, depth - 1, limit);
            } else if (f.isFile()) {
                String lo = f.getName().toLowerCase(Locale.US);
                if (lo.endsWith(".jpg") || lo.endsWith(".jpeg") || lo.endsWith(".png") || lo.endsWith(".webp")) {
                    out.add(f);
                }
            }
        }
    }

    private Bitmap decodeZipWallpaper(String zipPath, String entryName, int maxW, int maxH) {
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(zipPath)) {
            java.util.zip.ZipEntry ze = zf.getEntry(entryName);
            if (ze == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream is = zf.getInputStream(ze)) {
                BitmapFactory.decodeStream(is, null, o);
            }
            o.inSampleSize = computeSampleSize(o.outWidth, o.outHeight, maxW, maxH);
            o.inJustDecodeBounds = false;
            try (InputStream is = zf.getInputStream(ze)) {
                return BitmapFactory.decodeStream(is, null, o);
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Bitmap loadWallpaperThumb(WallpaperItem item) {
        try {
            if (item.isSystemCurrent) {
                android.graphics.drawable.Drawable dr = android.app.WallpaperManager.getInstance(this).getDrawable();
                if (dr instanceof android.graphics.drawable.BitmapDrawable) {
                    Bitmap b = ((android.graphics.drawable.BitmapDrawable) dr).getBitmap();
                    if (b != null) return Bitmap.createScaledBitmap(b, 360, 200, true);
                }
                return null;
            }
            if (item.zipPath != null && item.zipEntry != null) {
                return decodeZipWallpaper(item.zipPath, item.zipEntry, 360, 200);
            }
            if (item.resPkg != null && item.resId != 0) {
                Context pCtx = createPackageContext(item.resPkg, 0);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeResource(pCtx.getResources(), item.resId, o);
                o.inSampleSize = computeSampleSize(o.outWidth, o.outHeight, 360, 200);
                o.inJustDecodeBounds = false;
                return BitmapFactory.decodeResource(pCtx.getResources(), item.resId, o);
            }
            if (item.file != null && item.file.isFile()) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(item.file.getAbsolutePath(), o);
                o.inSampleSize = computeSampleSize(o.outWidth, o.outHeight, 360, 200);
                o.inJustDecodeBounds = false;
                return BitmapFactory.decodeFile(item.file.getAbsolutePath(), o);
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private boolean applyExternalWallpaperItem(WallpaperItem item) {
        try {
            if (item.isSystemCurrent) {
                android.graphics.drawable.Drawable dr = android.app.WallpaperManager.getInstance(this).getDrawable();
                if (dr instanceof android.graphics.drawable.BitmapDrawable) {
                    Bitmap b = ((android.graphics.drawable.BitmapDrawable) dr).getBitmap();
                    if (b != null) {
                        Bitmap copy = b.copy(Bitmap.Config.ARGB_8888, false);
                        return saveWallpaperBitmap(copy);
                    }
                }
                return false;
            }
            if (item.zipPath != null && item.zipEntry != null) {
                Bitmap bmp = decodeZipWallpaper(item.zipPath, item.zipEntry, 1920, 1080);
                return saveWallpaperBitmap(bmp);
            }
            if (item.resPkg != null && item.resId != 0) {
                Context pCtx = createPackageContext(item.resPkg, 0);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeResource(pCtx.getResources(), item.resId, o);
                o.inSampleSize = computeSampleSize(o.outWidth, o.outHeight, 1920, 1080);
                o.inJustDecodeBounds = false;
                Bitmap bmp = BitmapFactory.decodeResource(pCtx.getResources(), item.resId, o);
                return saveWallpaperBitmap(bmp);
            }
            if (item.file != null && item.file.isFile()) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(item.file.getAbsolutePath(), o);
                o.inSampleSize = computeSampleSize(o.outWidth, o.outHeight, 1920, 1080);
                o.inJustDecodeBounds = false;
                Bitmap bmp = BitmapFactory.decodeFile(item.file.getAbsolutePath(), o);
                return saveWallpaperBitmap(bmp);
            }
        } catch (Throwable ignored) { }
        return false;
    }

    // ---------------------------------------------------------------- Android system AppWidgets

    private void openSystemWidgetPickerDialog() {
        if (appWidgetManager == null || appWidgetHost == null) {
            android.widget.Toast.makeText(this, "AppWidgetHost недоступен на этом ГУ", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        final List<android.appwidget.AppWidgetProviderInfo> providers = appWidgetManager.getInstalledProviders();
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(AppTheme.settingsBg);
        root.setPadding(dp(36), dp(28), dp(36), dp(28));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(label("Системные виджеты Android", 28, AppTheme.settingsText, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button closeBtn = actionButton("✕  Закрыть", AppTheme.settingsPanel, AppTheme.settingsText, v -> dlg.dismiss());
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        closeBtn.setPadding(dp(20), 0, dp(20), 0);
        hdr.addView(closeBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(50)));
        root.addView(hdr);

        TextView sub = label(providers == null || providers.isEmpty()
                ? "На ГУ не найдено стандартных Android-виджетов."
                : ("Найдено виджетов: " + providers.size() + " · нажмите, чтобы добавить на текущий экран"),
                17, AppTheme.settingsMuted, false);
        sub.setPadding(0, dp(6), 0, dp(16));
        root.addView(sub);

        ScrollView scroll = new ScrollView(this);
        LinearLayout listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);
        if (providers != null) {
            PackageManager pm = getPackageManager();
            for (final android.appwidget.AppWidgetProviderInfo info : providers) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(rounded(AppTheme.settingsPanel, 12));
                row.setPadding(dp(16), dp(12), dp(16), dp(12));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = dp(10);
                row.setLayoutParams(rlp);

                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                try {
                    android.graphics.drawable.Drawable dr = info.loadPreviewImage(this, 0);
                    if (dr == null) dr = info.loadIcon(this, 0);
                    if (dr != null) iv.setImageDrawable(dr);
                } catch (Throwable ignored) { }
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(84), dp(58));
                ilp.rightMargin = dp(16);
                row.addView(iv, ilp);

                LinearLayout txt = new LinearLayout(this);
                txt.setOrientation(LinearLayout.VERTICAL);
                String lbl = info.loadLabel(pm);
                if (lbl == null || lbl.isEmpty()) lbl = info.provider.getShortClassName();
                String appName = info.provider.getPackageName();
                try {
                    CharSequence al = pm.getApplicationLabel(pm.getApplicationInfo(appName, 0));
                    if (al != null && al.length() > 0) appName = al.toString();
                } catch (Throwable ignored) { }
                final int sx = Math.max(2, Math.min(5, (int) Math.ceil(info.minWidth / 150.0)));
                final int sy = Math.max(1, Math.min(3, (int) Math.ceil(info.minHeight / 150.0)));
                txt.addView(label(lbl, 20, AppTheme.settingsText, true));
                txt.addView(label(appName + "  ·  " + sx + "×" + sy, 15, AppTheme.settingsMuted, false));
                row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                Button addB = actionButton("Добавить", AppTheme.GEELY_BLUE, Color.WHITE, v -> {
                    dlg.dismiss();
                    startAddSystemWidget(info, sx, sy);
                });
                addB.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                addB.setPadding(dp(18), 0, dp(18), 0);
                row.addView(addB, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
                listCol.addView(row);
            }
        }
        scroll.addView(listCol);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dlg.setContentView(root);
        dlg.show();
    }

    private void startAddSystemWidget(android.appwidget.AppWidgetProviderInfo info, int sx, int sy) {
        try {
            int id = appWidgetHost.allocateAppWidgetId();
            pendingAppWidgetId = id;
            pendingWidgetSpanX = sx;
            pendingWidgetSpanY = sy;
            boolean bound = appWidgetManager.bindAppWidgetIdIfAllowed(id, info.provider);
            if (bound) {
                finishAddSystemWidget(id, sx, sy);
            } else {
                Intent intent = new Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_BIND);
                intent.putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id);
                intent.putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider);
                startActivityForResult(intent, REQ_BIND_APPWIDGET);
            }
        } catch (Throwable t) {
            android.widget.Toast.makeText(this, "Не удалось привязать виджет: " + t.getMessage(),
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void finishAddSystemWidget(int appWidgetId, int sx, int sy) {
        android.appwidget.AppWidgetProviderInfo info = appWidgetManager.getAppWidgetInfo(appWidgetId);
        if (info != null && info.configure != null) {
            try {
                Intent cfg = new Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_CONFIGURE);
                cfg.setComponent(info.configure);
                cfg.putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
                startActivityForResult(cfg, REQ_CFG_APPWIDGET);
                return;
            } catch (Throwable ignored) { }
        }
        commitSystemWidgetToGrid(appWidgetId, sx, sy);
    }

    private void commitSystemWidgetToGrid(int appWidgetId, int sx, int sy) {
        String id = "sysw_" + appWidgetId;
        int[][] tries = { { sx, sy }, { 2, 2 }, { 2, 1 }, { 1, 1 } };
        for (int[] t : tries) {
            List<Spec> cand = DashboardGrid.upsert(currentSpecs, id, t[0], t[1]);
            if (fitsInGrid(cand, id)) {
                saveSpecs(cand);
                if (modalOpen) closeModal();
                return;
            }
        }
        if (appWidgetHost != null) {
            try { appWidgetHost.deleteAppWidgetId(appWidgetId); } catch (Throwable ignored) { }
        }
        android.widget.Toast.makeText(this,
                "Нет места на текущем экране для этого виджета",
                android.widget.Toast.LENGTH_LONG).show();
    }

    private WidgetHolder createSystemWidgetHolder(Placed p) {
        if (appWidgetManager == null || appWidgetHost == null) return null;
        int id;
        try {
            id = Integer.parseInt(p.id.substring(5));
        } catch (Throwable t) {
            return null;
        }
        android.appwidget.AppWidgetProviderInfo info = appWidgetManager.getAppWidgetInfo(id);
        if (info == null) return null;

        final FrameLayout card = new FrameLayout(this);
        card.setBackground(DashboardWidgets.cardBg(this, AppTheme.cardSurface()));
        card.setPadding(dp(6), dp(6), dp(6), dp(6));
        try {
            android.appwidget.AppWidgetHostView hv = appWidgetHost.createView(this, id, info);
            hv.setAppWidget(id, info);
            int wDp = Math.max(120, p.spanX * 165);
            int hDp = Math.max(100, p.spanY * 165);
            hv.updateAppWidgetSize(null, wDp, hDp, wDp, hDp);
            card.addView(hv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } catch (Throwable t) {
            TextView err = label("Системный виджет недоступен", 16, AppTheme.muted, false);
            err.setGravity(Gravity.CENTER);
            card.addView(err, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        return new WidgetHolder() {
            @Override public View root() { return card; }
            @Override public void bind(Bundle status, Bundle seat) { }
        };
    }

    /**
     * AppWidgetHostView subclass that adapts grayscale TextViews inside third-party Android
     * widgets to the active Smart Geely widget text color (white / black), while keeping
     * colored accents intact.
     */
    private static final class ThemedAppWidgetHostView extends android.appwidget.AppWidgetHostView {
        ThemedAppWidgetHostView(Context context) {
            super(context);
        }

        @Override
        public void updateAppWidget(android.widget.RemoteViews remoteViews) {
            super.updateAppWidget(remoteViews);
            post(this::recolorTexts);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            post(this::recolorTexts);
        }

        private void recolorTexts() {
            recolorRecursive(this, AppTheme.text);
        }

        private static void recolorRecursive(View v, int targetRgb) {
            if (v instanceof TextView) {
                TextView tv = (TextView) v;
                int c = tv.getCurrentTextColor();
                int a = Color.alpha(c);
                int r = Color.red(c);
                int g = Color.green(c);
                int b = Color.blue(c);
                int spread = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
                // Only recolor neutral/grayscale text (black, white, gray); leave colored accents alone
                if (spread < 42 && a > 20) {
                    tv.setTextColor((a << 24) | (targetRgb & 0x00FFFFFF));
                }
            } else if (v instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) v;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    recolorRecursive(vg.getChildAt(i), targetRgb);
                }
            }
        }
    }

    // ---------------------------------------------------------------- Cloud Check-in, Access Gate & OTA Updates

    private void registerNetworkCheckinCallback() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            android.net.NetworkRequest req = new android.net.NetworkRequest.Builder()
                    .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            netCallback = new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(android.net.Network network) {
                    ui.postDelayed(() -> runCloudCheckin(true), 1500L);
                }
            };
            cm.registerNetworkCallback(req, netCallback);
        } catch (Throwable ignored) { }
    }

    private FrameLayout buildAccessGateOverlay() {
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0xEB0D121A);
        scrim.setClickable(true);
        scrim.setFocusable(true);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(AppTheme.cardDrawable(this, 0xFF171F2C, 0x33FFFFFF, 22));
        card.setPadding(dp(42), dp(36), dp(42), dp(34));

        gateTitleTv = label("Ожидание активации", 32, Color.WHITE, true);
        gateTitleTv.setGravity(Gravity.CENTER);
        card.addView(gateTitleTv);

        gateMsgTv = label("Подключите автомобиль к интернету и свяжитесь с администратором для активации.",
                20, 0xFFB8C4D4, false);
        gateMsgTv.setGravity(Gravity.CENTER);
        gateMsgTv.setPadding(0, dp(16), 0, dp(18));
        card.addView(gateMsgTv);

        gateVinTv = label("VIN: определение...", 18, AppTheme.GEELY_BLUE, true);
        gateVinTv.setGravity(Gravity.CENTER);
        gateVinTv.setPadding(dp(16), dp(8), dp(16), dp(8));
        gateVinTv.setBackground(rounded(0x221366F5, 10));
        card.addView(gateVinTv);

        TextView trimPrompt = label("Комплектация автомобиля (выбирается один раз):", 16, 0xFF9AA8BC, false);
        trimPrompt.setGravity(Gravity.CENTER);
        trimPrompt.setPadding(0, dp(16), 0, dp(8));
        card.addView(trimPrompt);

        LinearLayout trimRow = new LinearLayout(this);
        trimRow.setOrientation(LinearLayout.HORIZONTAL);
        trimRow.setGravity(Gravity.CENTER);
        gateTrimProBtn = actionButton("PRO", 0xFF253042, Color.WHITE, v -> selectCarTrim("PRO"));
        gateTrimProBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        gateTrimProBtn.setPadding(dp(36), 0, dp(36), 0);
        trimRow.addView(gateTrimProBtn, new LinearLayout.LayoutParams(dp(150), dp(48)));

        gateTrimMaxBtn = actionButton("MAX", 0xFF253042, Color.WHITE, v -> selectCarTrim("MAX"));
        gateTrimMaxBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        gateTrimMaxBtn.setPadding(dp(36), 0, dp(36), 0);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(150), dp(48));
        mlp.leftMargin = dp(14);
        trimRow.addView(gateTrimMaxBtn, mlp);
        card.addView(trimRow);

        gateStatusTv = label("", 16, 0xFF8C9BB0, false);
        gateStatusTv.setGravity(Gravity.CENTER);
        gateStatusTv.setPadding(0, dp(12), 0, dp(18));
        card.addView(gateStatusTv);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);

        Button retryBtn = actionButton("Проверить доступ", AppTheme.GEELY_BLUE, Color.WHITE,
                v -> runCloudCheckin(true));
        retryBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        retryBtn.setPadding(dp(24), 0, dp(24), 0);
        btnRow.addView(retryBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)));

        Button wifiBtn = actionButton("Wi-Fi", 0xFF253042, Color.WHITE, v -> onOpenWifi());
        wifiBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        wifiBtn.setPadding(dp(22), 0, dp(22), 0);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52));
        wlp.leftMargin = dp(12);
        btnRow.addView(wifiBtn, wlp);

        Button homeBtn = actionButton("Экран Geely", 0xFF253042, 0xFFD0DAE8, v -> onOpenStockHome());
        homeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        homeBtn.setPadding(dp(22), 0, dp(22), 0);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52));
        hlp.leftMargin = dp(12);
        btnRow.addView(homeBtn, hlp);

        card.addView(btnRow);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(760), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        scrim.addView(card, clp);
        return scrim;
    }

    private void syncAccessGate() {
        if (accessGateOverlay == null) return;
        String st = prefs.getString(KEY_CLOUD_STATUS, "pending");
        String msg = prefs.getString(KEY_CLOUD_MSG, "");
        String vin = prefs.getString(KEY_CLOUD_VIN, "");
        if ("approved".equals(st)) {
            accessGateOverlay.setVisibility(View.GONE);
            return;
        }
        accessGateOverlay.setVisibility(View.VISIBLE);
        boolean disapproved = "disapproved".equals(st);
        gateTitleTv.setText(Strings.tr(disapproved ? "Доступ ограничен" : "Ожидание активации"));
        if (msg.isEmpty()) {
            msg = disapproved
                    ? "Доступ к приложению ограничен. Пожалуйста, свяжитесь с администратором для разблокировки."
                    : "Автомобиль регистрируется. Подключите машину к Wi-Fi и свяжитесь с администратором для подтверждения.";
        }
        gateMsgTv.setText(msg);
        gateVinTv.setText(vin.isEmpty() ? Strings.tr("VIN: определение...") : ("VIN: " + vin));
        String trim = prefs.getString(KEY_USER_TRIM, "");
        if (gateTrimProBtn != null && gateTrimMaxBtn != null) {
            boolean isPro = "PRO".equals(trim);
            boolean isMax = "MAX".equals(trim);
            gateTrimProBtn.setBackground(rounded(isPro ? AppTheme.GEELY_BLUE : 0xFF253042, 12));
            gateTrimMaxBtn.setBackground(rounded(isMax ? AppTheme.GEELY_BLUE : 0xFF253042, 12));
        }
    }

    private void selectCarTrim(String trim) {
        prefs.edit().putString(KEY_USER_TRIM, trim).apply();
        syncAccessGate();
        if (modalOpen) syncModal();
        runCloudCheckin(true);
    }

    private LinearLayout buildOtaUpdateBanner() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(AppTheme.cardDrawable(this, 0xF2171F2C, AppTheme.GEELY_BLUE, 18));
        bar.setPadding(dp(22), dp(14), dp(16), dp(14));
        bar.setElevation(dp(12));

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        otaBannerTitleTv = label("Доступно обновление", 20, Color.WHITE, true);
        otaBannerSubTv = label("", 15, 0xFFB8C4D4, false);
        otaBannerSubTv.setSingleLine(true);
        otaBannerSubTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        txt.addView(otaBannerTitleTv);
        txt.addView(otaBannerSubTv);
        bar.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button updBtn = actionButton("Обновить", AppTheme.GEELY_BLUE, Color.WHITE, v -> {
            dismissOtaBanner();
            activeSettingsTab = 3; // "Система"
            if (!modalOpen) openModal();
            else syncModal();
            checkOtaUpdates();
        });
        updBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        updBtn.setPadding(dp(18), 0, dp(18), 0);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        ulp.leftMargin = dp(12);
        bar.addView(updBtn, ulp);

        Button closeBtn = actionButton("✕", 0xFF253042, Color.WHITE, v -> dismissOtaBanner());
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        closeBtn.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(44), dp(44));
        clp.leftMargin = dp(8);
        bar.addView(closeBtn, clp);

        return bar;
    }

    private void dismissOtaBanner() {
        ui.removeCallbacks(hideOtaBannerRunnable);
        if (otaBanner != null) otaBanner.setVisibility(View.GONE);
    }

    private void maybeShowOtaBanner(CloudClient.ReleaseInfo rel, int appCode, int helperCode) {
        if (otaBanner == null || rel == null || otaInstalling) return;
        boolean needsApp = rel.appVersionCode > appCode && rel.assistappUrl != null && !rel.assistappUrl.isEmpty();
        boolean needsHelper = rel.helperVersionCode > helperCode && rel.modehelperUrl != null && !rel.modehelperUrl.isEmpty();
        if (!needsApp && !needsHelper) return;

        String relKey = rel.id + ":" + rel.versionName;
        String lastVer = prefs.getString(KEY_OTA_NOTIF_VER, "");
        int cnt = relKey.equals(lastVer) ? prefs.getInt(KEY_OTA_NOTIF_CNT, 0) : 0;
        if (cnt >= 2) return; // Show at most 2 times per release version

        prefs.edit()
                .putString(KEY_OTA_NOTIF_VER, relKey)
                .putInt(KEY_OTA_NOTIF_CNT, cnt + 1)
                .apply();

        otaBannerTitleTv.setText(Strings.tr("Доступно обновление v" + rel.versionName));
        String sub = (rel.changelog != null && !rel.changelog.trim().isEmpty())
                ? rel.changelog.trim()
                : "Нажмите «Обновить», чтобы установить новую версию";
        otaBannerSubTv.setText(sub);
        otaBanner.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideOtaBannerRunnable);
        ui.postDelayed(hideOtaBannerRunnable, 10_000L);
    }

    private Bundle readDeviceSnapshotSync() {
        Bundle b = null;
        try {
            b = getContentResolver().call(HELPER, "device_info", null, null);
        } catch (Throwable ignored) { }
        if (b == null) b = new Bundle();
        if (b.getString("vin", "").isEmpty()) {
            String aid = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
            b.putString("vin", (aid != null && !aid.isEmpty()) ? ("ID-" + aid.toUpperCase(Locale.US)) : "UNKNOWN");
        }
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            b.putString("app_version", pi.versionName != null ? pi.versionName : "");
            b.putInt("app_version_code", pi.versionCode);
        } catch (Throwable ignored) { }
        return b;
    }

    private void runCloudCheckin(boolean force) {
        long now = System.currentTimeMillis();
        if (checkinBusy) return;
        if (!force && (now - lastCheckinMs) < 30_000L) return;
        checkinBusy = true;
        if (gateStatusTv != null && accessGateOverlay != null && accessGateOverlay.getVisibility() == View.VISIBLE) {
            gateStatusTv.setText(Strings.tr("Связь с сервером..."));
        }
        io.execute(() -> {
            try {
                Bundle snap = readDeviceSnapshotSync();
                String vin = snap.getString("vin", "UNKNOWN");
                prefs.edit().putString(KEY_CLOUD_VIN, vin).apply();
                ui.post(this::syncAccessGate);

                final int appCodeNow = snap.getInt("app_version_code", 0);
                final int helperCodeNow = snap.getInt("helper_version_code", 0);
                String chosenTrim = prefs.getString(KEY_USER_TRIM, "");
                CloudClient.CheckinResult res = CloudClient.checkin(
                        vin,
                        snap.getString("hu_version", ""),
                        chosenTrim.isEmpty() ? "unknown" : chosenTrim,
                        snap.getString("app_version", ""),
                        appCodeNow,
                        snap.getString("helper_version", ""),
                        helperCodeNow,
                        snap.getString("fingerprint", "")
                );
                ui.post(() -> {
                    if (res.ok) {
                        lastCheckinMs = System.currentTimeMillis();
                        prefs.edit()
                                .putString(KEY_CLOUD_STATUS, res.status)
                                .putString(KEY_CLOUD_MSG, res.message)
                                .putString(KEY_CLOUD_VIN, res.vin)
                                .apply();
                        if (gateStatusTv != null) gateStatusTv.setText(Strings.tr("Статус обновлён: " + res.status));
                        syncAccessGate();
                        if (modalOpen) syncModal();
                        if (res.serviceMode) {
                            io.execute(() -> {
                                try {
                                    getContentResolver().call(HELPER, "service_mode_enter", null, null);
                                } catch (Throwable ignored) { }
                                ui.post(this::finishAndRemoveTask);
                            });
                            return;
                        }
                        if (res.allowed && res.latestRelease != null) {
                            maybeShowOtaBanner(res.latestRelease, appCodeNow, helperCodeNow);
                        }
                    } else if (gateStatusTv != null) {
                        gateStatusTv.setText(Strings.tr("Нет связи с сервером (" + res.error + ")"));
                    }
                });
            } finally {
                checkinBusy = false;
            }
        });
    }

    private View buildOtaUpdateCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        box.setLayoutParams(lp);

        box.addView(label("Обновления и статус лицензии", 21, AppTheme.settingsText, true));

        final TextView infoTv = label("", 16, AppTheme.settingsMuted, false);
        infoTv.setPadding(0, dp(6), 0, dp(10));
        box.addView(infoTv);

        LinearLayout trimRow = new LinearLayout(this);
        trimRow.setOrientation(LinearLayout.HORIZONTAL);
        trimRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trp.bottomMargin = dp(10);
        trimRow.addView(label("Комплектация:", 17, AppTheme.settingsText, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Button setProBtn = actionButton("PRO", AppTheme.settingsRow, AppTheme.settingsText, v -> selectCarTrim("PRO"));
        setProBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        setProBtn.setPadding(dp(20), 0, dp(20), 0);
        trimRow.addView(setProBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        final Button setMaxBtn = actionButton("MAX", AppTheme.settingsRow, AppTheme.settingsText, v -> selectCarTrim("MAX"));
        setMaxBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        setMaxBtn.setPadding(dp(20), 0, dp(20), 0);
        LinearLayout.LayoutParams sml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        sml.leftMargin = dp(8);
        trimRow.addView(setMaxBtn, sml);
        box.addView(trimRow, trp);

        final TextView otaMsgTv = label("", 16, AppTheme.GEELY_BLUE, false);
        otaMsgTv.setPadding(0, 0, 0, dp(10));
        box.addView(otaMsgTv);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        final Button checkBtn = actionButton("Проверить обновления", AppTheme.settingsRow, AppTheme.settingsText,
                v -> checkOtaUpdates());
        checkBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        btnRow.addView(checkBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));

        final Button installBtn = actionButton("Установить обновление", AppTheme.GEELY_BLUE, Color.WHITE,
                v -> startOtaInstall());
        installBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        ilp.leftMargin = dp(10);
        btnRow.addView(installBtn, ilp);
        box.addView(btnRow);

        modalSyncers.add(() -> {
            String vin = prefs.getString(KEY_CLOUD_VIN, "—");
            String st = prefs.getString(KEY_CLOUD_STATUS, "pending");
            String trim = prefs.getString(KEY_USER_TRIM, "");
            boolean isPro = "PRO".equals(trim);
            boolean isMax = "MAX".equals(trim);
            setProBtn.setBackground(rounded(isPro ? AppTheme.GEELY_BLUE : AppTheme.settingsRow, 8));
            setProBtn.setTextColor(isPro ? Color.WHITE : AppTheme.settingsText);
            setMaxBtn.setBackground(rounded(isMax ? AppTheme.GEELY_BLUE : AppTheme.settingsRow, 8));
            setMaxBtn.setTextColor(isMax ? Color.WHITE : AppTheme.settingsText);
            String appVer = "";
            int appCode = 0;
            int helperCode = 0;
            try {
                android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                appVer = pi.versionName != null ? pi.versionName : "";
                appCode = pi.versionCode;
            } catch (Throwable ignored) { }
            try {
                android.content.pm.PackageInfo hi = getPackageManager().getPackageInfo("com.geely.modehelper", 0);
                helperCode = hi.versionCode;
            } catch (Throwable ignored) { }
            infoTv.setText("VIN: " + vin + "  ·  Доступ: " + st
                    + "\nВерсия: " + appVer + " (app " + appCode + " / helper " + helperCode + ")");
            if (!otaStatusText.isEmpty()) {
                otaMsgTv.setText(otaStatusText);
                otaMsgTv.setVisibility(View.VISIBLE);
            } else {
                otaMsgTv.setVisibility(View.GONE);
            }
            boolean canInstall = !otaInstalling && lastOtaResult != null
                    && lastOtaResult.ok && lastOtaResult.updateAvailable && lastOtaResult.release != null;
            installBtn.setVisibility(canInstall ? View.VISIBLE : View.GONE);
            checkBtn.setEnabled(!otaInstalling);
            checkBtn.setAlpha(otaInstalling ? 0.5f : 1f);
        });
        return box;
    }

    private void checkOtaUpdates() {
        if (otaInstalling) return;
        otaStatusText = "Проверка обновлений...";
        if (modalOpen) syncModal();
        io.execute(() -> {
            Bundle snap = readDeviceSnapshotSync();
            String vin = snap.getString("vin", "UNKNOWN");
            int appCode = snap.getInt("app_version_code", 0);
            int helperCode = snap.getInt("helper_version_code", 0);
            CloudClient.UpdateResult res = CloudClient.checkUpdate(vin, appCode, helperCode);
            ui.post(() -> {
                lastOtaResult = res;
                if (!res.ok) {
                    otaStatusText = "Не удалось проверить обновления: " + res.error;
                } else if (!res.allowed) {
                    prefs.edit()
                            .putString(KEY_CLOUD_STATUS, res.status)
                            .putString(KEY_CLOUD_MSG, res.message)
                            .apply();
                    syncAccessGate();
                    otaStatusText = res.message;
                } else if (!res.updateAvailable || res.release == null) {
                    otaStatusText = "Установлена последняя версия";
                } else {
                    String ch = res.release.changelog != null && !res.release.changelog.isEmpty()
                            ? ("\n" + res.release.changelog) : "";
                    otaStatusText = "Доступна версия v" + res.release.versionName + ch;
                }
                if (modalOpen) syncModal();
            });
        });
    }

    private void startOtaInstall() {
        final CloudClient.UpdateResult upd = lastOtaResult;
        if (otaInstalling || upd == null || !upd.updateAvailable || upd.release == null) return;
        otaInstalling = true;
        otaStatusText = "Подготовка к загрузке...";
        if (modalOpen) syncModal();

        io.execute(() -> {
            try {
                CloudClient.ReleaseInfo rel = upd.release;
                File appFile = null;
                File helperFile = null;

                if (upd.needsApp && rel.assistappUrl != null && !rel.assistappUrl.isEmpty()) {
                    appFile = new File(getCacheDir(), "ota_assistapp.apk");
                    String err = CloudClient.downloadAndVerify(rel.assistappUrl, rel.assistappSha256, appFile, pct ->
                            ui.post(() -> {
                                otaStatusText = "Скачивание assistapp.apk: " + pct + "%";
                                if (modalOpen) syncModal();
                            }));
                    if (!"ok".equals(err)) {
                        postOtaError(err);
                        return;
                    }
                }
                if (upd.needsHelper && rel.modehelperUrl != null && !rel.modehelperUrl.isEmpty()) {
                    helperFile = new File(getCacheDir(), "ota_modehelper.apk");
                    String err = CloudClient.downloadAndVerify(rel.modehelperUrl, rel.modehelperSha256, helperFile, pct ->
                            ui.post(() -> {
                                otaStatusText = "Скачивание modehelper.apk: " + pct + "%";
                                if (modalOpen) syncModal();
                            }));
                    if (!"ok".equals(err)) {
                        postOtaError(err);
                        return;
                    }
                }

                // When BOTH APKs need updating: replacing modehelper causes Android AMS to
                // immediately kill assistapp (because assistapp binds modehelper's ContentProvider).
                // So we FIRST stage assistapp.apk inside modehelper's persistent filesDir, then
                // commit modehelper.apk — as soon as the new modehelper wakes up via
                // MY_PACKAGE_REPLACED, BootReceiver automatically installs the staged assistapp.apk!
                if (helperFile != null && appFile != null) {
                    ui.post(() -> {
                        otaStatusText = "Подготовка пакета обновления (assistapp + modehelper)...";
                        if (modalOpen) syncModal();
                    });
                    String stageErr = sendApkToHelperMethod("ota_stage", appFile, rel.assistappSha256);
                    appFile.delete();
                    if (!"ok".equals(stageErr)) {
                        helperFile.delete();
                        postOtaError("assistapp stage: " + stageErr);
                        return;
                    }
                    ui.post(() -> {
                        otaStatusText = "Установка обновления (приложение перезапустится)...";
                        if (modalOpen) syncModal();
                    });
                    String err = sendApkToHelperMethod("ota_install", helperFile, rel.modehelperSha256);
                    helperFile.delete();
                    if (!"ok".equals(err)) {
                        postOtaError("modehelper: " + err);
                        return;
                    }
                } else if (helperFile != null) {
                    ui.post(() -> {
                        otaStatusText = "Установка modehelper.apk...";
                        if (modalOpen) syncModal();
                    });
                    String err = sendApkToHelperMethod("ota_install", helperFile, rel.modehelperSha256);
                    helperFile.delete();
                    if (!"ok".equals(err)) {
                        postOtaError("modehelper: " + err);
                        return;
                    }
                } else if (appFile != null) {
                    ui.post(() -> {
                        otaStatusText = "Установка assistapp.apk (приложение перезапустится)...";
                        if (modalOpen) syncModal();
                    });
                    String err = sendApkToHelperMethod("ota_install", appFile, rel.assistappSha256);
                    appFile.delete();
                    if (!"ok".equals(err)) {
                        postOtaError("assistapp: " + err);
                        return;
                    }
                }
                ui.post(() -> {
                    otaInstalling = false;
                    lastOtaResult = null;
                    otaStatusText = "Обновление установлено!";
                    if (modalOpen) syncModal();
                });
            } catch (Throwable t) {
                postOtaError("Сбой обновления: " + t.getMessage());
            }
        });
    }

    private String sendApkToHelperMethod(String method, File apk, String sha256) {
        try (android.os.ParcelFileDescriptor pfd = android.os.ParcelFileDescriptor.open(
                apk, android.os.ParcelFileDescriptor.MODE_READ_ONLY)) {
            Bundle ex = new Bundle();
            ex.putParcelable("pfd", pfd);
            ex.putString("sha256", sha256 != null ? sha256 : "");
            Bundle r = getContentResolver().call(HELPER, method, null, ex);
            if (r == null) return "Нет ответа от modehelper";
            return r.getBoolean("ok", false) ? "ok" : r.getString("message", "Ошибка установки");
        } catch (Throwable t) {
            return t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
        }
    }

    private void postOtaError(String msg) {
        ui.post(() -> {
            otaInstalling = false;
            otaStatusText = msg;
            if (modalOpen) syncModal();
        });
    }

    // ---------------------------------------------------------------- UI helpers

    private int dp(int v) { return DashboardWidgets.dp(this, v); }
    private TextView label(String s, int sp, int color, boolean bold) { return DashboardWidgets.label(this, s, sp, color, bold); }
    private Button actionButton(String text, int bg, int fg, View.OnClickListener click) { return DashboardWidgets.actionButton(this, text, bg, fg, click); }
    private GradientDrawable rounded(int color, int radiusDp) { return DashboardWidgets.rounded(this, color, radiusDp); }
}

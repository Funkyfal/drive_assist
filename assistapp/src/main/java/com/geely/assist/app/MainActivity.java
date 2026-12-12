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
    private String lastCpWirelessMsg = "";

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        AppTheme.load(prefs);
        pagesState = ensureSettingsWidgetPresent(
                DashboardPages.decode(prefs.getString(KEY_PAGES, null), prefs.getString(KEY_WIDGETS, null)));
        currentPage = pagesState.homeIndex;
        currentSpecs = new ArrayList<>(pagesState.page(currentPage));
        buildContentTree();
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
        if (pagesState != null && (onVirtualAddPage || currentPage != pagesState.homeIndex)) {
            onVirtualAddPage = false;
            switchToPage(pagesState.homeIndex, 0);
        }
    }

    private void buildContentTree() {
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

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(14), dp(22), dp(10));

        // Floating edit-mode top toolbar (hidden in normal mode — zero header clutter!)
        editTopBar = buildEditTopBar();
        editTopBar.setVisibility(editMode ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams etp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etp.bottomMargin = dp(8);
        root.addView(editTopBar, etp);

        gridArea = new GridCanvas(this);
        gridArea.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if ((r - l) != (or - ol) || (b - t) != (ob - ot)) layoutWidgets();
        });

        emptyHint = label("Пустой экран — нажмите иконку «Настройки», чтобы добавить виджеты", 24, AppTheme.muted, false);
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

        setContentView(rootFrame);
        applyWallpaper(false);
        rebuildGrid();
        if (editMode) setEditMode(true);
        if (modalOpen) syncModal();
    }

    private void rebuildUiForTheme() {
        buildContentTree();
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

    // ---------------------------------------------------------------- edit toolbar, weight slider & virtual page

    private LinearLayout buildEditTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(AppTheme.cardDrawable(this, 0xBB161A20, AppTheme.cardBorder, 14));
        bar.setPadding(dp(16), dp(8), dp(12), dp(8));

        TextView info = label("Редактирование · свайп вправо добавляет экран", 18, Color.WHITE, false);
        bar.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button weightBtn = actionButton("Aa Толщина", weightPanelOpen ? AppTheme.accent : 0x44FFFFFF,
                Color.WHITE, v -> {
                    weightPanelOpen = !weightPanelOpen;
                    if (weightOverlay != null) {
                        weightOverlay.setVisibility(weightPanelOpen ? View.VISIBLE : View.GONE);
                    }
                    v.setBackground(rounded(weightPanelOpen ? AppTheme.accent : 0x44FFFFFF, 10));
                });
        weightBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        weightBtn.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams wbp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        wbp.rightMargin = dp(10);
        bar.addView(weightBtn, wbp);

        Button settingsBtn = actionButton("Настройки", 0x44FFFFFF, Color.WHITE, v -> openModal());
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
        box.setBackground(AppTheme.cardDrawable(this, 0xCC161A20, AppTheme.cardBorder, 18));
        box.setPadding(dp(22), dp(14), dp(22), dp(16));
        box.setClickable(true);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(label("Ширина шрифта и линий иконок", 18, Color.WHITE, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView pctTv = label(AppTheme.weightPct + "%", 18, AppTheme.accent, true);
        hdr.addView(pctTv);
        box.addView(hdr);

        SeekBar sb = new SeekBar(this);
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

    @Override public void onOpenTrunk(String which) {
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
                        android.widget.Toast.makeText(this, "Открытие багажника доступно только в P",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                    render(fSt, lastSeat);
                }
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

    private void render(Bundle status, Bundle seat) {
        if (status != null) {
            lastStatus = status;
            if (AppTheme.updateCarDark(status.getBoolean("dark", true))) {
                rebuildUiForTheme();
                return;
            }
        }
        if (seat != null) lastSeat = seat;

        for (WidgetHolder h : activeWidgets) h.bind(lastStatus, lastSeat);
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
        if (!DashboardPages.canRemovePage(pagesState, currentPage)) return;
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
            boolean canDel = DashboardPages.canRemovePage(pagesState, currentPage);
            Button delBtn = actionButton("Удалить экран", AppTheme.badBg, AppTheme.bad,
                    v -> removeCurrentPage());
            delBtn.setEnabled(canDel);
            delBtn.setAlpha(canDel ? 1f : 0.35f);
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
            WidgetHolder holder = DashboardWidgets.create(this, p, this);
            if (holder == null) continue;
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

        if (DashboardPages.canRemoveWidget(pagesState, currentPage, p.id)) {
            Button delBtn = actionButton("×", AppTheme.bad, Color.WHITE,
                    v -> saveSpecs(DashboardGrid.remove(currentSpecs, p.id)));
            delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
            delBtn.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(36), dp(36));
            dlp.leftMargin = dp(6);
            bar.addView(delBtn, dlp);
        }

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
                    finishDrag(action == MotionEvent.ACTION_UP);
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
                    finishDrag(action == MotionEvent.ACTION_UP);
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
        if (infoPaneTitle != null) infoPaneTitle.setText(title);
        if (infoPaneBody != null) infoPaneBody.setText(body);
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

        body.addView(rightPane, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.72f));

        final View[] pages = new View[] {
                buildWidgetsSettingsPage(),
                buildWallpaperSettingsPage(),
                buildSoundSettingsPage(),
                buildCarplaySettingsPage(),
                buildSystemSettingsPage()
        };
        final String[] titles = new String[] {
                "Виджеты",
                "Отображение",
                "Звуки",
                "CarPlay",
                "Система"
        };
        final String[] defaultDescs = new String[] {
                "Настройка виджетов и страниц рабочего стола (до 10 экранов). Последний виджет «Настройки» и его экран защищены от удаления.",
                "Выбор светлой или тёмной темы, толщины шрифта и линий иконок, а также загрузка своих обоев с телефона по QR-коду.",
                "Оповещение о превышении скорости (порог, кулдаун, свой звук по QR), а также звуки автомобиля.",
                "Экспериментальный беспроводной CarPlay и выбор Bluetooth-устройства.",
                "Перехват кнопки «Главная» (HOME) и отображение системной шторки Geely."
        };
        final Icon[] navIcons = new Icon[] {
                Icon.WIDGETS,
                Icon.PALETTE,
                Icon.SOUND,
                Icon.CARPLAY,
                Icon.SYSTEM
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
                syncModal();
            });
            navCol.addView(item);
        }

        modalSyncers.add(() -> {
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

            boolean canDel = DashboardPages.canRemovePage(pagesState, currentPage);
            delPageBtn.setEnabled(canDel);
            delPageBtn.setAlpha(canDel ? 1f : 0.4f);
        });

        TextView gridTitle = label("Виджеты на выбранном экране", 22, AppTheme.settingsText, false);
        gridTitle.setPadding(0, dp(22), 0, dp(10));
        col.addView(gridTitle);

        // Compact 3xN tile grid: icon + title, tap toggles widget on/off (size is adjusted on home screen)
        int cols = 3;
        int total = DashboardWidgets.CATALOG.length;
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
                    row.addView(buildWidgetGridTile(DashboardWidgets.CATALOG[idx]), clp);
                } else {
                    row.addView(new View(this), clp);
                }
            }
            col.addView(row, rlp);
        }

        Button resetGrid = actionButton("Сбросить текущий экран по умолчанию", AppTheme.settingsPanel, AppTheme.settingsMuted,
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

        // 2. Built-in background presets (frameless segmented bar)
        TextView bgLbl = label("Фон экрана", 22, AppTheme.settingsText, false);
        bgLbl.setPadding(0, dp(26), 0, dp(12));
        col.addView(bgLbl);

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

        final SeekBar weightBar = new SeekBar(this);
        weightBar.setMax(100);
        weightBar.setProgress(AppTheme.weightPct);
        weightBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                wLbl.setText("Ширина шрифта и иконок · " + progress + "%");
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
        final Switch tileLblSw = new Switch(this);
        tileLblSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) {
                AppTheme.setShowTileLabels(prefs, checked);
                rebuildUiForTheme();
            }
        });
        col.addView(buildGeelyToggleRow("Подписи под иконками",
                "Показывает короткое название под векторной иконкой на плитках-кнопках (обдув, A/C, обогревы, CarPlay).",
                tileLblSw));

        final Switch clockSecSw = new Switch(this);
        clockSecSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) {
                AppTheme.setShowClockSeconds(prefs, checked);
                rebuildGrid();
            }
        });
        col.addView(buildGeelyToggleRow("Секунды на часах",
                "Переключает формат виджета часов между ЧЧ:ММ:СС и ЧЧ:ММ. Цифры используют моноширинное начертание и не смещаются.",
                clockSecSw));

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

        boolean prev = AppTheme.wallpaperActive;
        AppTheme.wallpaperActive = hasFancyBg;
        if (rebuildCards && prev != hasFancyBg) {
            rebuildGrid();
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
        col.addView(label("Система и шторка", 24, AppTheme.settingsText, true));
        col.addView(buildHomeToggleCard());
        col.addView(buildOverlayTogglesCard());
        scroll.addView(col);
        return scroll;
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
                saveSpecs(DashboardGrid.upsert(currentSpecs, def.id, def.defaultSpanX, def.defaultSpanY));
            } else if (DashboardPages.canRemoveWidget(pagesState, currentPage, def.id)) {
                saveSpecs(DashboardGrid.remove(currentSpecs, def.id));
            } else {
                showSettingsInfo("Настройки", "Нельзя удалить последний оставшийся виджет «Настройки». Сначала добавьте его на другой экран.");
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

    private View buildHomeToggleCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(AppTheme.rounded(this, AppTheme.settingsPanel, 14));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        box.setLayoutParams(lp);

        final Switch homeSw = new Switch(this);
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

        final Switch cpSw = new Switch(this);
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
        final Switch sw = new Switch(this);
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
        final Switch spdSw = new Switch(this);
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
        Button minusBtn = actionButton("− 5", AppTheme.settingsPanel, AppTheme.settingsText, v -> {
            int cur = lastStatus != null ? lastStatus.getInt("cfg_spd_kmh", 70) : 70;
            setOverlayInt("spd_kmh", Math.max(30, cur - 5));
        });
        minusBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        final TextView curLimTv = label("70 км/ч", 22, AppTheme.GEELY_BLUE, true);
        curLimTv.setGravity(Gravity.CENTER);
        Button plusBtn = actionButton("+ 5", AppTheme.settingsPanel, AppTheme.settingsText, v -> {
            int cur = lastStatus != null ? lastStatus.getInt("cfg_spd_kmh", 70) : 70;
            setOverlayInt("spd_kmh", Math.min(180, cur + 5));
        });
        plusBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        stepRow.addView(minusBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        stepRow.addView(curLimTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.3f));
        stepRow.addView(plusBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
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

        final Switch avasSw = new Switch(this);
        avasSw.setOnCheckedChangeListener((v, checked) -> {
            if (!updatingControls) setOverlayFlag("avas_on", checked);
        });
        col.addView(buildGeelyToggleRow("Свой звук AVAS при движении (1–30 км/ч)",
                "При включении штатный AVAS приглушается, а при движении в D/R на скорости 1–30 км/ч на внешний динамик (bus6_avas_out) циклично выводится загруженный звук. Используйте только безопасный для пешеходов звук.",
                avasSw));

        final TextView avasFileTv = label("Файл AVAS не загружен", 16, AppTheme.settingsMuted, false);
        avasFileTv.setPadding(0, dp(6), 0, dp(8));
        col.addView(avasFileTv);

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

        final Switch lockSw = new Switch(this);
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

        // 7. Unified QR Wi-Fi uploader for all 3 sounds (Speed / AVAS / Lock)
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

            spdSw.setChecked(on);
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

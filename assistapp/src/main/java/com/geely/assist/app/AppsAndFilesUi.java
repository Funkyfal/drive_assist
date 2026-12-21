package com.geely.assist.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

/**
 * Fullscreen App Drawer (all installed apps on the head unit) + built-in safe File Manager
 * with per-folder QR file upload ({@link FileUploadServer}).
 */
final class AppsAndFilesUi {

    interface Host {
        void onRequestStoragePermission();
        void onApplyWallpaperFile(File file);
    }

    private AppsAndFilesUi() { }

    // ---------------------------------------------------------------- App Drawer

    private static final class AppEntry {
        final String label;
        final String pkg;
        final String activity;
        final Drawable icon;

        AppEntry(String label, String pkg, String activity, Drawable icon) {
            this.label = label;
            this.pkg = pkg;
            this.activity = activity;
            this.icon = icon;
        }
    }

    static void showAppDrawer(final Activity act, final Executor io, final Host host) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen);

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(AppTheme.settingsBg);
        root.setPadding(dp(act, 36), dp(act, 28), dp(act, 36), dp(act, 28));

        LinearLayout hdr = new LinearLayout(act);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(label(act, Strings.tr("Приложения"), 28, AppTheme.settingsText, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button tasksBtn = actionBtn(act, Strings.tr("Диспетчер задач"), AppTheme.settingsPanel, AppTheme.settingsText,
                v -> showTaskManager(act, io));
        tasksBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tasksBtn.setPadding(dp(act, 20), 0, dp(act, 20), 0);
        LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 50));
        tbp.rightMargin = dp(act, 12);
        hdr.addView(tasksBtn, tbp);

        Button filesBtn = actionBtn(act, Strings.tr("Файловый менеджер"), AppTheme.GEELY_BLUE, Color.WHITE,
                v -> showFileManager(act, io, host));
        filesBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        filesBtn.setPadding(dp(act, 20), 0, dp(act, 20), 0);
        LinearLayout.LayoutParams fbp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 50));
        fbp.rightMargin = dp(act, 12);
        hdr.addView(filesBtn, fbp);

        Button closeBtn = actionBtn(act, Strings.tr("Закрыть"), AppTheme.settingsPanel, AppTheme.settingsText, v -> dlg.dismiss());
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        closeBtn.setPadding(dp(act, 20), 0, dp(act, 20), 0);
        hdr.addView(closeBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 50)));
        root.addView(hdr);

        final TextView subTv = label(act, "Загрузка установленных приложений...", 17, AppTheme.settingsMuted, false);
        subTv.setPadding(0, dp(act, 6), 0, dp(act, 16));
        root.addView(subTv);

        ScrollView scroll = new ScrollView(act);
        final LinearLayout gridCol = new LinearLayout(act);
        gridCol.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(gridCol);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dlg.setContentView(root);
        dlg.show();

        io.execute(() -> {
            final List<AppEntry> apps = loadInstalledApps(act);
            ui.post(() -> {
                if (!dlg.isShowing()) return;
                subTv.setText(Strings.tr("Установлено приложений: " + apps.size()));
                gridCol.removeAllViews();
                int cols = 6;
                for (int i = 0; i < apps.size(); i += cols) {
                    LinearLayout row = new LinearLayout(act);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 148));
                    if (i > 0) rlp.topMargin = dp(act, 12);
                    for (int c = 0; c < cols; c++) {
                        int idx = i + c;
                        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                        if (c > 0) clp.leftMargin = dp(act, 12);
                        if (idx < apps.size()) {
                            row.addView(buildAppTile(act, apps.get(idx), dlg), clp);
                        } else {
                            row.addView(new View(act), clp);
                        }
                    }
                    gridCol.addView(row, rlp);
                }
            });
        });
    }

    private static List<AppEntry> loadInstalledApps(Activity act) {
        List<AppEntry> out = new ArrayList<>();
        try {
            PackageManager pm = act.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN, null);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = new ArrayList<>();
            List<ResolveInfo> l1 = pm.queryIntentActivities(main, 0);
            if (l1 != null) list.addAll(l1);
            // Also include Android TV / Leanback apps (e.g. SmartTube)
            Intent tv = new Intent(Intent.ACTION_MAIN, null);
            tv.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
            List<ResolveInfo> l2 = pm.queryIntentActivities(tv, 0);
            if (l2 != null) list.addAll(l2);
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (ResolveInfo ri : list) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (act.getPackageName().equals(pkg) || !seen.add(pkg)) continue;
                CharSequence lbl = ri.loadLabel(pm);
                String title = lbl != null ? lbl.toString().trim() : pkg;
                Drawable icon = null;
                try { icon = ri.loadIcon(pm); } catch (Throwable ignored) { }
                out.add(new AppEntry(title, pkg, ri.activityInfo.name, icon));
            }
            Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        } catch (Throwable ignored) { }
        return out;
    }

    private static View buildAppTile(final Activity act, final AppEntry app, final Dialog dlg) {
        LinearLayout tile = new LinearLayout(act);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(AppTheme.rounded(act, AppTheme.settingsPanel, 14));
        tile.setPadding(dp(act, 10), dp(act, 12), dp(act, 10), dp(act, 10));

        ImageView iv = new ImageView(act);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (app.icon != null) iv.setImageDrawable(app.icon);
        tile.addView(iv, new LinearLayout.LayoutParams(dp(act, 68), dp(act, 68)));

        TextView tv = label(act, app.label, 16, AppTheme.settingsText, false);
        tv.setGravity(Gravity.CENTER);
        tv.setMaxLines(2);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(0, dp(act, 8), 0, 0);
        tile.addView(tv);

        tile.setOnClickListener(v -> {
            try {
                Intent intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_LAUNCHER);
                intent.setClassName(app.pkg, app.activity);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                act.startActivity(intent);
                dlg.dismiss();
            } catch (Throwable t) {
                try {
                    Intent fallback = act.getPackageManager().getLaunchIntentForPackage(app.pkg);
                    if (fallback != null) {
                        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        act.startActivity(fallback);
                        dlg.dismiss();
                    }
                } catch (Throwable ignored) {
                    Toast.makeText(act, Strings.tr("Не удалось запустить " + app.label), Toast.LENGTH_SHORT).show();
                }
            }
        });
        return tile;
    }

    // ---------------------------------------------------------------- Task Manager (Third-party running apps)

    private static final android.net.Uri HELPER_URI = android.net.Uri.parse("content://com.geely.modehelper.settings");

    static void showTaskManager(final Activity act, final Executor io) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen);

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(AppTheme.settingsBg);
        root.setPadding(dp(act, 36), dp(act, 28), dp(act, 36), dp(act, 28));

        LinearLayout hdr = new LinearLayout(act);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(label(act, Strings.tr("Диспетчер задач"), 28, AppTheme.settingsText, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Runnable[] refreshRef = new Runnable[1];

        Button killAllBtn = actionBtn(act, Strings.tr("Закрыть все"), AppTheme.badBg, AppTheme.bad, v -> {
            io.execute(() -> {
                try {
                    android.os.Bundle args = new android.os.Bundle();
                    args.putString("pkg", "__all__");
                    act.getContentResolver().call(HELPER_URI, "kill_user_app", null, args);
                } catch (Throwable ignored) { }
                ui.postDelayed(() -> { if (refreshRef[0] != null) refreshRef[0].run(); }, 400);
            });
        });
        killAllBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        killAllBtn.setPadding(dp(act, 20), 0, dp(act, 20), 0);
        LinearLayout.LayoutParams kap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 50));
        kap.rightMargin = dp(act, 12);
        hdr.addView(killAllBtn, kap);

        Button closeBtn = actionBtn(act, Strings.tr("Закрыть"), AppTheme.settingsPanel, AppTheme.settingsText, v -> dlg.dismiss());
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        closeBtn.setPadding(dp(act, 20), 0, dp(act, 20), 0);
        hdr.addView(closeBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 50)));
        root.addView(hdr);

        final TextView memTv = label(act, Strings.tr("Загрузка процессов..."), 17, AppTheme.settingsMuted, false);
        memTv.setPadding(0, dp(act, 6), 0, dp(act, 16));
        root.addView(memTv);

        ScrollView scroll = new ScrollView(act);
        final LinearLayout listCol = new LinearLayout(act);
        listCol.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listCol);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final boolean[] alive = { true };
        refreshRef[0] = () -> {
            if (!alive[0] || !dlg.isShowing()) return;
            io.execute(() -> {
                android.os.Bundle res = null;
                try {
                    res = act.getContentResolver().call(HELPER_URI, "running_user_apps", null, null);
                } catch (Throwable ignored) { }
                final android.os.Bundle snap = res;
                ui.post(() -> {
                    if (!alive[0] || !dlg.isShowing()) return;
                    renderTaskList(act, io, snap, memTv, listCol, killAllBtn, refreshRef[0]);
                });
            });
        };

        final Runnable ticker = new Runnable() {
            @Override public void run() {
                if (!alive[0] || !dlg.isShowing()) return;
                refreshRef[0].run();
                ui.postDelayed(this, 2500L);
            }
        };
        dlg.setOnDismissListener(d -> {
            alive[0] = false;
            ui.removeCallbacks(ticker);
        });

        dlg.setContentView(root);
        dlg.show();
        ui.post(ticker);
    }

    private static void renderTaskList(Activity act, Executor io, android.os.Bundle snap,
                                       TextView memTv, LinearLayout listCol, Button killAllBtn, Runnable onRefresh) {
        listCol.removeAllViews();
        if (snap == null) {
            memTv.setText(Strings.tr("Служба modehelper недоступна"));
            killAllBtn.setEnabled(false);
            killAllBtn.setAlpha(0.4f);
            return;
        }
        long availMb = snap.getLong("avail_ram_mb", 0);
        long totalMb = snap.getLong("total_ram_mb", 0);
        String json = snap.getString("apps_json", "[]");
        org.json.JSONArray arr;
        try { arr = new org.json.JSONArray(json); } catch (Throwable t) { arr = new org.json.JSONArray(); }

        if (totalMb > 0) {
            memTv.setText(String.format(Locale.US, "%s: %.1f / %.1f GB  ·  %s: %d",
                    Strings.tr("Свободно ОЗУ"), availMb / 1024.0, totalMb / 1024.0,
                    Strings.tr("Запущено сторонних приложений"), arr.length()));
        } else {
            memTv.setText(Strings.tr("Запущено сторонних приложений") + ": " + arr.length());
        }

        killAllBtn.setEnabled(arr.length() > 0);
        killAllBtn.setAlpha(arr.length() > 0 ? 1f : 0.4f);

        if (arr.length() == 0) {
            TextView empty = label(act, Strings.tr("Нет запущенных сторонних приложений"), 20, AppTheme.settingsMuted, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(act, 60), 0, dp(act, 60));
            listCol.addView(empty);
            return;
        }

        PackageManager pm = act.getPackageManager();
        for (int i = 0; i < arr.length(); i++) {
            org.json.JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final String pkg = o.optString("pkg", "");
            final String name = o.optString("label", pkg);
            int ramMb = o.optInt("ram_mb", 0);
            int cpuPct = o.optInt("cpu_pct", 0);

            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(AppTheme.rounded(act, AppTheme.settingsPanel, 14));
            row.setPadding(dp(act, 18), dp(act, 14), dp(act, 18), dp(act, 14));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = dp(act, 10);

            ImageView iv = new ImageView(act);
            try { iv.setImageDrawable(pm.getApplicationIcon(pkg)); } catch (Throwable ignored) { }
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(act, 48), dp(act, 48));
            ilp.rightMargin = dp(act, 16);
            row.addView(iv, ilp);

            LinearLayout info = new LinearLayout(act);
            info.setOrientation(LinearLayout.VERTICAL);
            info.addView(label(act, name, 20, AppTheme.settingsText, true));
            info.addView(label(act, pkg, 14, AppTheme.settingsMuted, false));
            row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView statsTv = label(act, String.format(Locale.US, "RAM: %d MB   ·   CPU: %d%%", ramMb, cpuPct),
                    17, ramMb > 350 ? AppTheme.warm : AppTheme.settingsText, true);
            statsTv.setPadding(dp(act, 12), 0, dp(act, 20), 0);
            row.addView(statsTv);

            Button killBtn = actionBtn(act, Strings.tr("Закрыть"), AppTheme.badBg, AppTheme.bad, v -> {
                v.setEnabled(false);
                io.execute(() -> {
                    try {
                        android.os.Bundle args = new android.os.Bundle();
                        args.putString("pkg", pkg);
                        act.getContentResolver().call(HELPER_URI, "kill_user_app", null, args);
                    } catch (Throwable ignored) { }
                    act.runOnUiThread(() -> new Handler(Looper.getMainLooper()).postDelayed(onRefresh, 350));
                });
            });
            killBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            killBtn.setPadding(dp(act, 18), 0, dp(act, 18), 0);
            row.addView(killBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 44)));

            listCol.addView(row, rlp);
        }
    }

    // ---------------------------------------------------------------- File Manager

    static void showFileManager(final Activity act, final Executor io, final Host host) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen);

        final File sdRoot = Environment.getExternalStorageDirectory();
        final File appRoot = new File(act.getFilesDir(), "wallpapers");
        if (!appRoot.exists()) appRoot.mkdirs();

        final File[] currentDir = { sdRoot != null && sdRoot.isDirectory() ? sdRoot : appRoot };

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(AppTheme.settingsBg);
        root.setPadding(dp(act, 36), dp(act, 24), dp(act, 36), dp(act, 24));

        // Header
        LinearLayout hdr = new LinearLayout(act);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(label(act, "Файловый менеджер", 28, AppTheme.settingsText, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Button addFileBtn = actionBtn(act, "+ Добавить файл (QR)", AppTheme.GEELY_BLUE, Color.WHITE, null);
        addFileBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        addFileBtn.setPadding(dp(act, 18), 0, dp(act, 18), 0);
        LinearLayout.LayoutParams afp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 48));
        afp.rightMargin = dp(act, 10);
        hdr.addView(addFileBtn, afp);

        final Button newFolderBtn = actionBtn(act, "+ Папка", AppTheme.settingsPanel, AppTheme.settingsText, null);
        newFolderBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        newFolderBtn.setPadding(dp(act, 16), 0, dp(act, 16), 0);
        LinearLayout.LayoutParams nfp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 48));
        nfp.rightMargin = dp(act, 10);
        hdr.addView(newFolderBtn, nfp);

        Button closeBtn = actionBtn(act, "✕  Закрыть", AppTheme.settingsPanel, AppTheme.settingsText, v -> dlg.dismiss());
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        closeBtn.setPadding(dp(act, 18), 0, dp(act, 18), 0);
        hdr.addView(closeBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 48)));
        root.addView(hdr);

        // Quick-jump bar
        LinearLayout quickBar = new LinearLayout(act);
        quickBar.setOrientation(LinearLayout.HORIZONTAL);
        quickBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams qbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qbp.topMargin = dp(act, 14);
        qbp.bottomMargin = dp(act, 10);

        // Path + Up bar
        LinearLayout pathBar = new LinearLayout(act);
        pathBar.setOrientation(LinearLayout.HORIZONTAL);
        pathBar.setGravity(Gravity.CENTER_VERTICAL);
        pathBar.setBackground(AppTheme.rounded(act, AppTheme.settingsPanel, 10));
        pathBar.setPadding(dp(act, 12), dp(act, 8), dp(act, 12), dp(act, 8));
        LinearLayout.LayoutParams pbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbp.bottomMargin = dp(act, 12);

        final Button upBtn = actionBtn(act, "← Вверх", AppTheme.settingsRow, AppTheme.settingsText, null);
        upBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        upBtn.setPadding(dp(act, 14), 0, dp(act, 14), 0);
        LinearLayout.LayoutParams ubp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 40));
        ubp.rightMargin = dp(act, 12);
        pathBar.addView(upBtn, ubp);

        final TextView pathTv = label(act, "", 18, AppTheme.settingsText, true);
        pathTv.setSingleLine(true);
        pathTv.setEllipsize(TextUtils.TruncateAt.START);
        pathBar.addView(pathTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView safeBadge = label(act, "", 15, AppTheme.settingsGoodText, false);
        safeBadge.setPadding(dp(act, 12), 0, 0, 0);
        pathBar.addView(safeBadge);

        root.addView(quickBar, qbp);
        root.addView(pathBar, pbp);

        ScrollView scroll = new ScrollView(act);
        final LinearLayout listCol = new LinearLayout(act);
        listCol.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listCol);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] refreshHolder = new Runnable[1];
        refreshHolder[0] = () -> {
            File dir = currentDir[0];
            boolean safeWrite = isSafeWritableDir(act, dir);
            pathTv.setText(prettyPath(act, dir));
            safeBadge.setText(Strings.tr(safeWrite ? "Запись разрешена" : "Только чтение"));
            safeBadge.setTextColor(safeWrite ? AppTheme.settingsGoodText : AppTheme.settingsMuted);

            addFileBtn.setEnabled(safeWrite);
            addFileBtn.setAlpha(safeWrite ? 1f : 0.4f);
            newFolderBtn.setEnabled(safeWrite);
            newFolderBtn.setAlpha(safeWrite ? 1f : 0.4f);

            boolean canUp = canNavigateUp(act, dir);
            upBtn.setEnabled(canUp);
            upBtn.setAlpha(canUp ? 1f : 0.35f);

            listCol.removeAllViews();

            boolean hasStorage = act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
            if (!hasStorage && sdRoot != null && isInside(dir, sdRoot)) {
                Button grantBtn = actionBtn(act, "Разрешить доступ к памяти ГУ (/sdcard)", AppTheme.GEELY_BLUE, Color.WHITE, v -> {
                    host.onRequestStoragePermission();
                    ui.postDelayed(() -> {
                        if (dlg.isShowing()) refreshHolder[0].run();
                    }, 1200);
                });
                grantBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 50));
                glp.bottomMargin = dp(act, 10);
                listCol.addView(grantBtn, glp);
            }

            File[] children = dir != null ? dir.listFiles() : null;
            if (children == null || children.length == 0) {
                TextView empty = label(act, "Папка пуста. Нажмите «+ Добавить файл (QR)», чтобы загрузить файлы с телефона.",
                        18, AppTheme.settingsMuted, false);
                empty.setPadding(dp(act, 8), dp(act, 24), dp(act, 8), dp(act, 24));
                listCol.addView(empty);
                return;
            }

            Arrays.sort(children, (a, b) -> {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            });

            for (final File f : children) {
                if (f.getName().startsWith(".")) continue;
                listCol.addView(buildFileRow(act, f, safeWrite, host, () -> {
                    currentDir[0] = f;
                    refreshHolder[0].run();
                }, refreshHolder[0]));
            }
        };

        // Populate quick-jump buttons
        final String[] qLabels = { "Корень", "Download", "Pictures", "Music", "Обои (App)" };
        final File[] qDirs = {
                sdRoot,
                sdRoot != null ? new File(sdRoot, "Download") : appRoot,
                sdRoot != null ? new File(sdRoot, "Pictures") : appRoot,
                sdRoot != null ? new File(sdRoot, "Music") : appRoot,
                appRoot
        };
        for (int i = 0; i < qLabels.length; i++) {
            final File target = qDirs[i];
            if (target == null) continue;
            Button qb = actionBtn(act, qLabels[i], AppTheme.settingsPanel, AppTheme.settingsText, v -> {
                if (!target.exists()) target.mkdirs();
                if (target.isDirectory()) {
                    currentDir[0] = target;
                    refreshHolder[0].run();
                }
            });
            qb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            qb.setPadding(dp(act, 16), 0, dp(act, 16), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 42));
            if (i > 0) lp.leftMargin = dp(act, 8);
            quickBar.addView(qb, lp);
        }

        upBtn.setOnClickListener(v -> {
            File p = currentDir[0] != null ? currentDir[0].getParentFile() : null;
            if (p != null && canNavigateUp(act, currentDir[0])) {
                currentDir[0] = p;
                refreshHolder[0].run();
            }
        });

        newFolderBtn.setOnClickListener(v -> {
            if (!isSafeWritableDir(act, currentDir[0])) return;
            final EditText input = new EditText(act);
            input.setHint(Strings.tr("Название папки"));
            input.setSingleLine(true);
            new AlertDialog.Builder(act)
                    .setTitle(Strings.tr("Новая папка"))
                    .setView(input)
                    .setPositiveButton(Strings.tr("Создать"), (d, w) -> {
                        String name = input.getText() != null ? input.getText().toString().trim() : "";
                        name = name.replace('/', '_').replace('\\', '_');
                        if (!name.isEmpty()) {
                            File nf = new File(currentDir[0], name);
                            if (nf.mkdirs()) {
                                refreshHolder[0].run();
                            } else {
                                Toast.makeText(act, Strings.tr("Не удалось создать папку"), Toast.LENGTH_SHORT).show();
                            }
                        }
                    })
                    .setNegativeButton(Strings.tr("Отмена"), null)
                    .show();
        });

        addFileBtn.setOnClickListener(v -> {
            if (!isSafeWritableDir(act, currentDir[0])) {
                Toast.makeText(act, Strings.tr("В эту папку нельзя безопасно записывать файлы"), Toast.LENGTH_SHORT).show();
                return;
            }
            showQrUploadDialog(act, currentDir[0], prettyPath(act, currentDir[0]), ui, refreshHolder[0]);
        });

        dlg.setContentView(root);
        dlg.show();
        refreshHolder[0].run();
    }

    private static View buildFileRow(final Activity act, final File f, final boolean safeWrite,
                                     final Host host, final Runnable onOpenDir, final Runnable onRefresh) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(AppTheme.rounded(act, AppTheme.settingsPanel, 10));
        row.setPadding(dp(act, 16), dp(act, 12), dp(act, 16), dp(act, 12));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = dp(act, 8);
        row.setLayoutParams(rlp);

        String badge = f.isDirectory() ? "📁" : fileIconEmoji(f.getName());
        TextView iconTv = label(act, badge, 24, AppTheme.settingsText, false);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(act, 42), ViewGroup.LayoutParams.WRAP_CONTENT);
        row.addView(iconTv, ilp);

        LinearLayout info = new LinearLayout(act);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView nameTv = label(act, f.getName(), 19, AppTheme.settingsText, f.isDirectory());
        nameTv.setSingleLine(true);
        nameTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        info.addView(nameTv);

        String sub;
        if (f.isDirectory()) {
            File[] c = f.listFiles();
            sub = "Папка · элементов: " + (c != null ? c.length : 0);
        } else {
            sub = formatSize(f.length());
        }
        info.addView(label(act, sub, 15, AppTheme.settingsMuted, false));
        row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (f.isDirectory()) {
            row.addView(label(act, "›", 24, AppTheme.settingsMuted, false));
            row.setOnClickListener(v -> onOpenDir.run());
        } else {
            row.setOnClickListener(v -> showFileActionsDialog(act, f, safeWrite, host, onRefresh));
        }
        return row;
    }

    private static void showFileActionsDialog(final Activity act, final File f, boolean safeWrite,
                                              final Host host, final Runnable onRefresh) {
        String lo = f.getName().toLowerCase(Locale.US);
        boolean isImage = lo.endsWith(".jpg") || lo.endsWith(".jpeg") || lo.endsWith(".png") || lo.endsWith(".webp");

        AlertDialog.Builder b = new AlertDialog.Builder(act)
                .setTitle(f.getName())
                .setMessage(Strings.tr("Размер: " + formatSize(f.length()) + "\nПуть: " + f.getAbsolutePath()));

        if (isImage) {
            b.setPositiveButton(Strings.tr("Установить как обои"), (d, w) -> {
                host.onApplyWallpaperFile(f);
                Toast.makeText(act, Strings.tr("Применяю обои: " + f.getName()), Toast.LENGTH_SHORT).show();
            });
        }
        if (safeWrite) {
            b.setNegativeButton(Strings.tr("Удалить"), (d, w) -> {
                if (f.delete()) {
                    Toast.makeText(act, Strings.tr("Удалено: " + f.getName()), Toast.LENGTH_SHORT).show();
                    onRefresh.run();
                } else {
                    Toast.makeText(act, Strings.tr("Не удалось удалить файл"), Toast.LENGTH_SHORT).show();
                }
            });
        }
        b.setNeutralButton(Strings.tr("Закрыть"), null);
        b.show();
    }

    private static void showQrUploadDialog(final Activity act, final File targetDir, final String displayPath,
                                           final Handler ui, final Runnable onFileAdded) {
        final Dialog qrDlg = new Dialog(act, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(AppTheme.rounded(act, AppTheme.settingsPanel, 16));
        box.setPadding(dp(act, 28), dp(act, 24), dp(act, 28), dp(act, 24));

        box.addView(label(act, "Добавить файл по QR-коду", 24, AppTheme.settingsText, true));
        TextView dirTv = label(act, "Папка: " + displayPath, 16, AppTheme.GEELY_BLUE, false);
        dirTv.setPadding(0, dp(act, 6), 0, dp(act, 14));
        box.addView(dirTv);

        final ImageView qrImg = new ImageView(act);
        qrImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImg.setBackground(AppTheme.rounded(act, Color.WHITE, 12));
        qrImg.setPadding(dp(act, 10), dp(act, 10), dp(act, 10), dp(act, 10));
        box.addView(qrImg, new LinearLayout.LayoutParams(dp(act, 240), dp(act, 240)));

        final TextView urlTv = label(act, "Запуск сервера...", 18, AppTheme.settingsText, true);
        urlTv.setPadding(0, dp(act, 14), 0, dp(act, 4));
        box.addView(urlTv);

        final TextView statusTv = label(act, "Отсканируйте QR с телефона в той же Wi-Fi сети", 16, AppTheme.settingsMuted, false);
        statusTv.setGravity(Gravity.CENTER);
        statusTv.setPadding(0, 0, 0, dp(act, 18));
        box.addView(statusTv);

        Button closeBtn = actionBtn(act, "Готово", AppTheme.GEELY_BLUE, Color.WHITE, v -> qrDlg.dismiss());
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        closeBtn.setPadding(dp(act, 32), 0, dp(act, 32), 0);
        box.addView(closeBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 48)));

        final FileUploadServer server = new FileUploadServer(targetDir, displayPath, saved -> ui.post(() -> {
            statusTv.setText(Strings.tr("Загружено: " + saved.getName()));
            statusTv.setTextColor(AppTheme.settingsGoodText);
            onFileAdded.run();
        }));
        final Bitmap[] qrBmp = { null };

        if (server.start()) {
            String url = FileUploadServer.findLocalUrl();
            if (url != null) {
                urlTv.setText(url);
                qrBmp[0] = QrCode.render(url, dp(act, 220));
                qrImg.setImageBitmap(qrBmp[0]);
            } else {
                urlTv.setText(Strings.tr("Нет Wi-Fi подключения"));
                urlTv.setTextColor(AppTheme.bad);
                qrImg.setVisibility(View.GONE);
            }
        } else {
            urlTv.setText(Strings.tr("Не удалось запустить локальный сервер"));
            urlTv.setTextColor(AppTheme.bad);
            qrImg.setVisibility(View.GONE);
        }

        qrDlg.setOnDismissListener(d -> {
            server.stop();
            if (qrBmp[0] != null && !qrBmp[0].isRecycled()) qrBmp[0].recycle();
        });

        qrDlg.setContentView(box);
        qrDlg.show();
    }

    // ---------------------------------------------------------------- safety & formatting helpers

    private static boolean isSafeWritableDir(Activity act, File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        File sd = Environment.getExternalStorageDirectory();
        File appDir = act.getFilesDir();
        boolean inSafeRoot = (sd != null && isInside(dir, sd)) || (appDir != null && isInside(dir, appDir));
        if (!inSafeRoot) return false;
        if (sd != null && isInside(dir, sd)) {
            boolean perm = act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
            if (!perm) return false;
        }
        return dir.canWrite();
    }

    private static boolean canNavigateUp(Activity act, File dir) {
        if (dir == null) return false;
        File sd = Environment.getExternalStorageDirectory();
        File appRoot = new File(act.getFilesDir(), "wallpapers");
        if (sd != null && dir.equals(sd)) return false;
        if (dir.equals(appRoot)) return false;
        File parent = dir.getParentFile();
        if (parent == null) return false;
        return (sd != null && isInside(parent, sd)) || isInside(parent, act.getFilesDir());
    }

    private static boolean isInside(File child, File root) {
        try {
            String c = child.getCanonicalPath();
            String r = root.getCanonicalPath();
            return c.equals(r) || c.startsWith(r + File.separator);
        } catch (Throwable t) {
            return false;
        }
    }

    private static String prettyPath(Activity act, File dir) {
        if (dir == null) return "";
        File sd = Environment.getExternalStorageDirectory();
        if (sd != null && isInside(dir, sd)) {
            String rel = dir.getAbsolutePath().substring(sd.getAbsolutePath().length());
            return "/sdcard" + (rel.isEmpty() ? "" : rel);
        }
        File appWp = new File(act.getFilesDir(), "wallpapers");
        if (isInside(dir, appWp)) {
            return "Обои приложения";
        }
        return dir.getAbsolutePath();
    }

    private static String fileIconEmoji(String name) {
        String lo = name.toLowerCase(Locale.US);
        if (lo.endsWith(".jpg") || lo.endsWith(".jpeg") || lo.endsWith(".png") || lo.endsWith(".webp")) return "🖼";
        if (lo.endsWith(".mp3") || lo.endsWith(".wav") || lo.endsWith(".ogg") || lo.endsWith(".m4a")) return "🎵";
        if (lo.endsWith(".mp4") || lo.endsWith(".mkv") || lo.endsWith(".mov")) return "🎬";
        if (lo.endsWith(".apk")) return "📦";
        if (lo.endsWith(".zip") || lo.endsWith(".tar") || lo.endsWith(".gz")) return "🗜";
        return "📄";
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " Б";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f КБ", bytes / 1024f);
        return String.format(Locale.US, "%.1f МБ", bytes / (1024f * 1024f));
    }

    private static int dp(Activity act, int v) { return AppTheme.dp(act, v); }
    private static TextView label(Activity act, String s, int sp, int color, boolean bold) { return DashboardWidgets.label(act, s, sp, color, bold); }
    private static Button actionBtn(Activity act, String t, int bg, int fg, View.OnClickListener c) { return DashboardWidgets.actionButton(act, t, bg, fg, c); }
}

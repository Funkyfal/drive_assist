package com.geely.assist.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Curated 3xN App Store view inside Settings -> "Витрина".
 * Fetches catalog from Car-Admin-App (/api/v1/store/apps), downloads APKs with progress + SHA-256,
 * and silently installs / uninstalls via modehelper (INSTALL_PACKAGES / DELETE_PACKAGES).
 */
final class AppStoreUi {
    private static final Uri HELPER = Uri.parse("content://com.geely.modehelper.settings");
    private static final ExecutorService NET = Executors.newCachedThreadPool();
    private static final Handler UI = new Handler(Looper.getMainLooper());

    private static volatile List<CloudClient.StoreAppInfo> cachedApps = null;
    private static volatile boolean loading = false;
    private static volatile String lastError = "";
    private static volatile int busyAppId = -1;
    private static volatile String busyStatus = "";

    private AppStoreUi() { }

    static View buildPage(Context ctx, Runnable onRefreshUi) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);

        // Header bar with Refresh button
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(ctx, 16);

        TextView title = makeText(ctx, Strings.tr("Витрина приложений"), 24, AppTheme.settingsText, true);
        hdr.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button refreshBtn = makeBtn(ctx, Strings.tr("Обновить список"), AppTheme.settingsPanel, AppTheme.settingsText, v -> {
            cachedApps = null;
            fetchAndNotify(ctx, onRefreshUi);
        });
        hdr.addView(refreshBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 42)));
        root.addView(hdr, hlp);

        if (cachedApps == null && !loading) {
            fetchAndNotify(ctx, onRefreshUi);
        }

        if (loading && cachedApps == null) {
            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER);
            box.setPadding(0, dp(ctx, 48), 0, dp(ctx, 48));
            ProgressBar pb = new ProgressBar(ctx);
            box.addView(pb, new LinearLayout.LayoutParams(dp(ctx, 32), dp(ctx, 32)));
            TextView tv = makeText(ctx, Strings.tr("Загрузка каталога..."), 18, AppTheme.settingsMuted, false);
            tv.setPadding(dp(ctx, 14), 0, 0, 0);
            box.addView(tv);
            root.addView(box);
            return root;
        }

        if (cachedApps == null || cachedApps.isEmpty()) {
            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setBackground(AppTheme.rounded(ctx, AppTheme.settingsPanel, 14));
            box.setPadding(dp(ctx, 24), dp(ctx, 32), dp(ctx, 24), dp(ctx, 32));
            String msg = (lastError != null && !lastError.isEmpty())
                    ? Strings.tr("Нет связи с сервером витрины") + " (" + lastError + ")"
                    : Strings.tr("Каталог пуст");
            box.addView(makeText(ctx, msg, 18, AppTheme.settingsMuted, false));
            Button retry = makeBtn(ctx, Strings.tr("Повторить"), AppTheme.GEELY_BLUE, Color.WHITE, v -> {
                cachedApps = null;
                fetchAndNotify(ctx, onRefreshUi);
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 44));
            rlp.topMargin = dp(ctx, 16);
            box.addView(retry, rlp);
            root.addView(box);
            return root;
        }

        // 3-column grid of app tiles
        List<CloudClient.StoreAppInfo> list = new ArrayList<>(cachedApps);
        int cols = 3;
        for (int i = 0; i < list.size(); i += cols) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(ctx, 14);
            for (int c = 0; c < cols; c++) {
                int idx = i + c;
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (c > 0) clp.leftMargin = dp(ctx, 14);
                if (idx < list.size()) {
                    row.addView(buildAppCard(ctx, list.get(idx), onRefreshUi), clp);
                } else {
                    row.addView(new View(ctx), clp);
                }
            }
            root.addView(row, rlp);
        }

        return root;
    }

    private static View buildAppCard(Context ctx, CloudClient.StoreAppInfo app, Runnable onRefreshUi) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(AppTheme.rounded(ctx, AppTheme.settingsPanel, 16));
        card.setPadding(dp(ctx, 18), dp(ctx, 18), dp(ctx, 18), dp(ctx, 16));

        boolean installed = isInstalled(ctx, app.packageName);
        int accent = parseAccent(app.accentColor);

        // Top row: App badge / real icon + title + category/version
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        View badge = buildAppBadge(ctx, app, installed, accent);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(ctx, 56), dp(ctx, 56));
        blp.rightMargin = dp(ctx, 14);
        top.addView(badge, blp);

        LinearLayout meta = new LinearLayout(ctx);
        meta.setOrientation(LinearLayout.VERTICAL);
        TextView nameTv = makeText(ctx, app.name, 20, AppTheme.settingsText, true);
        nameTv.setMaxLines(1);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(nameTv);

        String sub = Strings.tr(app.category);
        if (app.versionName != null && !app.versionName.isEmpty()) {
            sub = (sub.isEmpty() ? "" : sub + " · ") + "v" + app.versionName;
        }
        if (app.hasApk && app.apkSize > 0) {
            sub = (sub.isEmpty() ? "" : sub + " · ") + formatSize(app.apkSize);
        }
        TextView subTv = makeText(ctx, sub, 14, AppTheme.settingsMuted, false);
        subTv.setMaxLines(1);
        subTv.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(subTv);
        top.addView(meta, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(top);

        // Description
        TextView descTv = makeText(ctx, app.description, 15, AppTheme.settingsMuted, false);
        descTv.setMaxLines(2);
        descTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(ctx, 12);
        dlp.bottomMargin = dp(ctx, 14);
        card.addView(descTv, dlp);

        // Action row
        LinearLayout acts = new LinearLayout(ctx);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        acts.setGravity(Gravity.CENTER_VERTICAL);

        boolean thisBusy = (busyAppId == app.id);
        if (thisBusy) {
            TextView st = makeText(ctx, busyStatus, 15, AppTheme.GEELY_BLUE, true);
            acts.addView(st, new LinearLayout.LayoutParams(0, dp(ctx, 42), 1f));
            st.setGravity(Gravity.CENTER_VERTICAL);
        } else if (installed) {
            Button openBtn = makeBtn(ctx, Strings.tr("Открыть"), AppTheme.GEELY_BLUE, Color.WHITE, v -> {
                launchPackage(ctx, app.packageName);
            });
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(0, dp(ctx, 42), 1f);
            olp.rightMargin = dp(ctx, 8);
            acts.addView(openBtn, olp);

            Button delBtn = makeBtn(ctx, Strings.tr("Удалить"), AppTheme.badBg, AppTheme.bad, v -> {
                new AlertDialog.Builder(ctx)
                        .setTitle(Strings.tr("Удалить приложение?"))
                        .setMessage(app.name + " (" + app.packageName + ")")
                        .setPositiveButton(Strings.tr("Удалить"), (d, w) -> uninstallApp(ctx, app, onRefreshUi))
                        .setNegativeButton(Strings.tr("Отмена"), null)
                        .show();
            });
            acts.addView(delBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 42)));
        } else if (!app.hasApk) {
            TextView noApk = makeText(ctx, Strings.tr("APK ещё не загружен в админке"), 14, AppTheme.settingsMuted, false);
            acts.addView(noApk);
        } else {
            Button dlBtn = makeBtn(ctx, Strings.tr("Скачать"), AppTheme.GEELY_BLUE, Color.WHITE, v -> {
                downloadAndInstall(ctx, app, onRefreshUi);
            });
            dlBtn.setEnabled(busyAppId < 0);
            dlBtn.setAlpha(busyAppId < 0 ? 1f : 0.45f);
            acts.addView(dlBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)));
        }
        card.addView(acts);

        return card;
    }

    private static View buildAppBadge(Context ctx, CloudClient.StoreAppInfo app, boolean installed, int accent) {
        if (installed) {
            try {
                Drawable icon = ctx.getPackageManager().getApplicationIcon(app.packageName);
                ImageView iv = new ImageView(ctx);
                iv.setImageDrawable(icon);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                return iv;
            } catch (Throwable ignored) { }
        }
        TextView tv = new TextView(ctx);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(AppTheme.rounded(ctx, accent, 14));
        String glyph = "?";
        String pkg = app.packageName.toLowerCase(Locale.US);
        if (pkg.contains("smarttube") || pkg.contains("videomanager") || pkg.contains("youtube")) glyph = "▶";
        else if (pkg.contains("yandex.music")) glyph = "Я♪";
        else if (pkg.contains("spotify")) glyph = "♫";
        else if (!app.name.isEmpty()) glyph = app.name.substring(0, 1).toUpperCase(Locale.US);
        tv.setText(glyph);
        // Dark text on bright yellow (Yandex Music), white on dark accents
        int lum = (Color.red(accent) * 299 + Color.green(accent) * 587 + Color.blue(accent) * 114) / 1000;
        tv.setTextColor(lum > 180 ? 0xFF141922 : Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, glyph.length() > 1 ? 20 : 24);
        tv.setTypeface(AppTheme.font(true));
        return tv;
    }

    private static void fetchAndNotify(Context ctx, Runnable onRefreshUi) {
        loading = true;
        lastError = "";
        NET.execute(() -> {
            CloudClient.StoreListResult res = CloudClient.fetchStoreApps();
            loading = false;
            if (res.ok) {
                cachedApps = res.apps;
                lastError = "";
            } else {
                lastError = res.error;
            }
            UI.post(onRefreshUi);
        });
    }

    private static void downloadAndInstall(Context ctx, CloudClient.StoreAppInfo app, Runnable onRefreshUi) {
        if (busyAppId >= 0) return;
        busyAppId = app.id;
        busyStatus = Strings.tr("Скачивание...") + " 0%";
        onRefreshUi.run();

        final Context appCtx = ctx.getApplicationContext();
        NET.execute(() -> {
            File tmp = new File(appCtx.getCacheDir(), "store_" + app.id + ".apk");
            try {
                String dl = CloudClient.downloadAndVerify(app.downloadUrl, app.apkSha256, tmp, pct -> {
                    busyStatus = Strings.tr("Скачивание...") + " " + pct + "%";
                    UI.post(onRefreshUi);
                });
                if (!"ok".equals(dl)) {
                    UI.post(() -> Toast.makeText(appCtx, dl, Toast.LENGTH_LONG).show());
                    return;
                }
                busyStatus = Strings.tr("Установка...");
                UI.post(onRefreshUi);

                ParcelFileDescriptor pfd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY);
                Bundle args = new Bundle();
                args.putParcelable("pfd", pfd);
                args.putString("sha256", app.apkSha256);
                args.putString("pkg", app.packageName);
                Bundle res = appCtx.getContentResolver().call(HELPER, "store_install", null, args);
                try { pfd.close(); } catch (Throwable ignored) { }

                boolean ok = res != null && res.getBoolean("ok", false);
                String msg = res != null ? res.getString("message", "") : "modehelper unavailable";
                if (!ok) {
                    UI.post(() -> Toast.makeText(appCtx, msg, Toast.LENGTH_LONG).show());
                    return;
                }
                // Poll up to 25s until PackageManager sees the newly installed package
                for (int i = 0; i < 25; i++) {
                    Thread.sleep(1000L);
                    if (isInstalled(appCtx, app.packageName)) {
                        UI.post(() -> Toast.makeText(appCtx, Strings.tr("Приложение установлено!"), Toast.LENGTH_SHORT).show());
                        return;
                    }
                }
                UI.post(() -> Toast.makeText(appCtx, Strings.tr("Установка..."), Toast.LENGTH_SHORT).show());
            } catch (Throwable t) {
                UI.post(() -> Toast.makeText(appCtx, "Error: " + t.getMessage(), Toast.LENGTH_LONG).show());
            } finally {
                if (tmp.exists()) tmp.delete();
                busyAppId = -1;
                busyStatus = "";
                UI.post(onRefreshUi);
            }
        });
    }

    private static void uninstallApp(Context ctx, CloudClient.StoreAppInfo app, Runnable onRefreshUi) {
        if (busyAppId >= 0) return;
        busyAppId = app.id;
        busyStatus = Strings.tr("Удаление...");
        onRefreshUi.run();

        final Context appCtx = ctx.getApplicationContext();
        NET.execute(() -> {
            try {
                Bundle args = new Bundle();
                args.putString("pkg", app.packageName);
                Bundle res = appCtx.getContentResolver().call(HELPER, "store_uninstall", null, args);
                boolean ok = res != null && res.getBoolean("ok", false);
                if (!ok) {
                    String msg = res != null ? res.getString("message", "Error") : "modehelper unavailable";
                    UI.post(() -> Toast.makeText(appCtx, msg, Toast.LENGTH_LONG).show());
                    return;
                }
                for (int i = 0; i < 12; i++) {
                    Thread.sleep(500L);
                    if (!isInstalled(appCtx, app.packageName)) break;
                }
                UI.post(() -> Toast.makeText(appCtx, Strings.tr("Приложение удалено"), Toast.LENGTH_SHORT).show());
            } catch (Throwable t) {
                UI.post(() -> Toast.makeText(appCtx, "Error: " + t.getMessage(), Toast.LENGTH_LONG).show());
            } finally {
                busyAppId = -1;
                busyStatus = "";
                UI.post(onRefreshUi);
            }
        });
    }

    private static boolean isInstalled(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, 0);
            return pi != null;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void launchPackage(Context ctx, String pkg) {
        try {
            Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch == null) {
                launch = ctx.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
            }
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(launch);
            } else {
                Toast.makeText(ctx, "No launcher activity: " + pkg, Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable t) {
            Toast.makeText(ctx, "Launch error: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private static int parseAccent(String hex) {
        try {
            if (hex != null && !hex.isEmpty()) return Color.parseColor(hex);
        } catch (Throwable ignored) { }
        return AppTheme.GEELY_BLUE;
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static TextView makeText(Context ctx, String txt, int sp, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(txt);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(AppTheme.font(bold));
        return tv;
    }

    private static Button makeBtn(Context ctx, String txt, int bg, int fg, View.OnClickListener click) {
        Button b = new Button(ctx);
        b.setText(txt);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(fg);
        b.setTypeface(AppTheme.font(true));
        b.setBackground(AppTheme.rounded(ctx, bg, 10));
        b.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0);
        b.setOnClickListener(click);
        return b;
    }

    private static int dp(Context ctx, int v) {
        return AppTheme.dp(ctx, v);
    }
}

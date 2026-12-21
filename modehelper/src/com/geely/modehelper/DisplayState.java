package com.geely.modehelper;

import android.app.ActivityManager;
import android.app.UiModeManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.util.Log;

import com.geely.assist.core.StatusFormat;

import java.util.List;

/**
 * Detects the active day/night theme, whether Apple CarPlay is currently
 * on screen (including when a small Settings/Wi-Fi dialog is open over it),
 * and whether active media playback may show the StatusBar media pill.
 */
final class DisplayState {
    private static final String TAG = CarMode.TAG;
    private static String lastLog = "";

    private DisplayState() { }

    static final class Snapshot {
        final boolean dark;
        final boolean carPlay;
        final boolean mediaPill;
        final String fgPkg;
        final int uiMode;
        final int nightMode;

        Snapshot(boolean dark, boolean carPlay, boolean mediaPill,
                 String fgPkg, int uiMode, int nightMode) {
            this.dark = dark;
            this.carPlay = carPlay;
            this.mediaPill = mediaPill;
            this.fgPkg = fgPkg;
            this.uiMode = uiMode;
            this.nightMode = nightMode;
        }
    }

    static Snapshot read(Context ctx) {
        Configuration cfg = ctx.getResources().getConfiguration();
        int uiMode = cfg.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        int nightMode = -1;
        try {
            UiModeManager um = (UiModeManager) ctx.getSystemService(Context.UI_MODE_SERVICE);
            if (um != null) nightMode = um.getNightMode();
        } catch (Throwable ignored) { }

        boolean dark = (uiMode == Configuration.UI_MODE_NIGHT_YES)
                || (nightMode == UiModeManager.MODE_NIGHT_YES);

        TaskProbe probe = probeTasks(ctx);
        String fgPkg = probe.fgPkg;
        boolean carPlay = probe.carPlay;

        boolean musicActive = false;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) musicActive = am.isMusicActive();
        } catch (Throwable ignored) { }
        boolean onLauncher = "com.flyme.auto.launcher".equals(fgPkg);
        boolean mediaPill = musicActive && !onLauncher && !carPlay;

        String summary = "dark=" + dark + " uiMode=" + uiMode + " night=" + nightMode
                + " cp=" + carPlay + " media=" + mediaPill + " fg=" + fgPkg;
        if (!summary.equals(lastLog)) {
            lastLog = summary;
            Log.i(TAG, "display: " + summary);
        }
        return new Snapshot(dark, carPlay, mediaPill, fgPkg, uiMode, nightMode);
    }

    private static final class TaskProbe {
        final String fgPkg;
        final boolean carPlay;

        TaskProbe(String fgPkg, boolean carPlay) {
            this.fgPkg = fgPkg;
            this.carPlay = carPlay;
        }
    }

    private static boolean isOverlayDialogActivity(ComponentName top) {
        if (top == null) return false;
        String pkg = top.getPackageName();
        String cls = top.getClassName();
        if ("com.android.settings".equals(pkg)) return true;
        return "com.geely.assist.app".equals(pkg) && cls != null && cls.endsWith(".WifiActivity");
    }

    @SuppressWarnings("deprecation")
    private static TaskProbe probeTasks(Context ctx) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(3);
                if (tasks != null && !tasks.isEmpty()) {
                    ComponentName top = tasks.get(0).topActivity;
                    String pkg0 = top != null && top.getPackageName() != null ? top.getPackageName() : "";
                    if (StatusFormat.isCarPlayPackage(pkg0)) {
                        return new TaskProbe(pkg0, true);
                    }
                    // Keep CarPlay layout only when a floating settings/Wi-Fi dialog opens over CarPlay
                    // (NOT when returning home to MainActivity!).
                    if (isOverlayDialogActivity(top)) {
                        for (int i = 1; i < tasks.size(); i++) {
                            ComponentName under = tasks.get(i).topActivity;
                            String pkg = under != null ? under.getPackageName() : null;
                            if (StatusFormat.isCarPlayPackage(pkg)) {
                                return new TaskProbe(pkg0, true);
                            }
                            if ("com.flyme.auto.launcher".equals(pkg)) break;
                        }
                    }
                    if (!pkg0.isEmpty()) return new TaskProbe(pkg0, false);
                }
            }
        } catch (Throwable ignored) { }

        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm != null) {
                long now = System.currentTimeMillis();
                UsageEvents events = usm.queryEvents(now - 60_000L, now);
                UsageEvents.Event ev = new UsageEvents.Event();
                String latest = "";
                while (events != null && events.hasNextEvent()) {
                    events.getNextEvent(ev);
                    if (ev.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND
                            && ev.getPackageName() != null) {
                        latest = ev.getPackageName();
                    }
                }
                if (!latest.isEmpty()) {
                    return new TaskProbe(latest, StatusFormat.isCarPlayPackage(latest));
                }
            }
        } catch (Throwable ignored) { }

        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
                if (procs != null) {
                    for (ActivityManager.RunningAppProcessInfo p : procs) {
                        if (p.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                                && p.pkgList != null && p.pkgList.length > 0) {
                            String pkg = p.pkgList[0];
                            return new TaskProbe(pkg, StatusFormat.isCarPlayPackage(pkg));
                        }
                    }
                }
            }
        } catch (Throwable ignored) { }
        return new TaskProbe("", false);
    }
}

package com.geely.modehelper;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Debug;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Monitors running third-party (user-installed) apps with real PSS RAM (MB) and CPU %
 * using system-uid privileges, and allows cleanly force-stopping & scrubbing them from Recents.
 */
final class TaskMonitor {
    private static final String TAG = CarMode.TAG;
    private static final Map<String, Long> prevCpuTicks = new HashMap<>();
    private static long prevSampleMs = 0L;

    private TaskMonitor() { }

    static Bundle snapshot(Context ctx) {
        Bundle out = new Bundle();
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            PackageManager pm = ctx.getPackageManager();
            if (am == null || pm == null) return out;

            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            out.putLong("avail_ram_mb", mi.availMem / (1024L * 1024L));
            out.putLong("total_ram_mb", mi.totalMem / (1024L * 1024L));

            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs == null) procs = Collections.emptyList();

            // Group running PIDs by third-party package name
            Map<String, List<Integer>> byPkg = new LinkedHashMap<>();
            Map<String, ApplicationInfo> aiByPkg = new HashMap<>();
            for (ActivityManager.RunningAppProcessInfo p : procs) {
                if (p.pkgList == null || p.pkgList.length == 0) continue;
                String pkg = p.pkgList[0];
                ApplicationInfo ai = aiByPkg.get(pkg);
                if (ai == null && !aiByPkg.containsKey(pkg)) {
                    try {
                        ai = pm.getApplicationInfo(pkg, 0);
                    } catch (Throwable ignored) { }
                    aiByPkg.put(pkg, ai);
                }
                if (!StealthMode.isThirdPartyUserApp(ai)) continue;
                List<Integer> list = byPkg.get(pkg);
                if (list == null) {
                    list = new ArrayList<>();
                    byPkg.put(pkg, list);
                }
                list.add(p.pid);
            }

            long nowMs = SystemClock.elapsedRealtime();
            long dtMs = prevSampleMs > 0 ? Math.max(200L, nowMs - prevSampleMs) : 0L;
            int cpus = Math.max(1, Runtime.getRuntime().availableProcessors());
            Map<String, Long> curCpuTicks = new HashMap<>();

            List<JSONObject> rows = new ArrayList<>();
            for (Map.Entry<String, List<Integer>> e : byPkg.entrySet()) {
                String pkg = e.getKey();
                List<Integer> pidsList = e.getValue();
                int[] pids = new int[pidsList.size()];
                long ticks = 0L;
                for (int i = 0; i < pidsList.size(); i++) {
                    pids[i] = pidsList.get(i);
                    ticks += readProcCpuTicks(pids[i]);
                }
                curCpuTicks.put(pkg, ticks);

                long pssKb = 0L;
                try {
                    Debug.MemoryInfo[] mems = am.getProcessMemoryInfo(pids);
                    if (mems != null) {
                        for (Debug.MemoryInfo m : mems) {
                            if (m != null) pssKb += Math.max(0, m.getTotalPss());
                        }
                    }
                } catch (Throwable ignored) { }

                int cpuPct = 0;
                Long prev = prevCpuTicks.get(pkg);
                if (prev != null && dtMs > 0 && ticks >= prev) {
                    // Linux USER_HZ is typically 100 ticks/sec (10ms per tick)
                    long dTicks = ticks - prev;
                    double pct = (dTicks * 10.0 * 100.0) / (dtMs * (double) cpus);
                    cpuPct = (int) Math.max(0, Math.min(100, Math.round(pct)));
                }

                ApplicationInfo ai = aiByPkg.get(pkg);
                CharSequence lbl = ai != null ? pm.getApplicationLabel(ai) : pkg;
                JSONObject o = new JSONObject();
                o.put("pkg", pkg);
                o.put("label", lbl != null ? lbl.toString() : pkg);
                o.put("ram_mb", Math.max(1, Math.round(pssKb / 1024f)));
                o.put("cpu_pct", cpuPct);
                rows.add(o);
            }

            prevCpuTicks.clear();
            prevCpuTicks.putAll(curCpuTicks);
            prevSampleMs = nowMs;

            // Sort by RAM descending
            Collections.sort(rows, (a, b) -> Integer.compare(b.optInt("ram_mb"), a.optInt("ram_mb")));
            JSONArray arr = new JSONArray();
            for (JSONObject r : rows) arr.put(r);
            out.putString("apps_json", arr.toString());
        } catch (Throwable t) {
            Log.w(TAG, "taskmon: snapshot failed: " + t);
        }
        return out;
    }

    static int kill(Context ctx, String targetPkg) {
        int killed = 0;
        try {
            PackageManager pm = ctx.getPackageManager();
            if ("__all__".equals(targetPkg)) {
                ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
                List<ActivityManager.RunningAppProcessInfo> procs = am != null ? am.getRunningAppProcesses() : null;
                if (procs != null) {
                    java.util.Set<String> pkgs = new java.util.HashSet<>();
                    for (ActivityManager.RunningAppProcessInfo p : procs) {
                        if (p.pkgList == null || p.pkgList.length == 0) continue;
                        String pkg = p.pkgList[0];
                        try {
                            if (StealthMode.isThirdPartyUserApp(pm.getApplicationInfo(pkg, 0))) {
                                pkgs.add(pkg);
                            }
                        } catch (Throwable ignored) { }
                    }
                    for (String pkg : pkgs) {
                        StealthMode.removePackageFromRecentsAndStop(ctx, pkg);
                        killed++;
                    }
                }
            } else if (targetPkg != null && !targetPkg.isEmpty()) {
                ApplicationInfo ai = pm.getApplicationInfo(targetPkg, 0);
                if (StealthMode.isThirdPartyUserApp(ai)) {
                    StealthMode.removePackageFromRecentsAndStop(ctx, targetPkg);
                    killed = 1;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "taskmon: kill(" + targetPkg + ") failed: " + t);
        }
        return killed;
    }

    private static long readProcCpuTicks(int pid) {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/" + pid + "/stat"))) {
            String line = br.readLine();
            if (line == null) return 0L;
            int rp = line.lastIndexOf(')');
            if (rp < 0 || rp + 2 >= line.length()) return 0L;
            String[] fields = line.substring(rp + 2).split(" ");
            // After ") ": field[11] = utime (14th overall), field[12] = stime (15th overall)
            if (fields.length > 13) {
                return Long.parseLong(fields[11]) + Long.parseLong(fields[12]);
            }
        } catch (Throwable ignored) { }
        return 0L;
    }
}

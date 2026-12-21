package com.geely.assist.app;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Lightweight HTTPS client for Car-Admin-App (https://smart-geely.duckdns.org):
 *  - POST /api/v1/device/checkin (VIN, HU version, trim, APK versions -> approved/pending/disapproved)
 *  - GET  /api/v1/update/check   (checks if newer assistapp / modehelper APK is published)
 *  - GET  /api/v1/releases/{id}/download/{file} (downloads APK + verifies SHA-256)
 */
final class CloudClient {
    private static final String TAG = "DriveAssistCloud";
    static final String BASE_URL = "https://smart-geely.duckdns.org";

    static final class ReleaseInfo {
        final int id;
        final String versionName;
        final int appVersionCode;
        final int helperVersionCode;
        final String changelog;
        final String assistappUrl;
        final String assistappSha256;
        final long assistappSize;
        final String modehelperUrl;
        final String modehelperSha256;
        final long modehelperSize;

        ReleaseInfo(JSONObject j) {
            this.id = j.optInt("id", 0);
            this.versionName = j.optString("version_name", "");
            this.appVersionCode = j.optInt("app_version_code", 0);
            this.helperVersionCode = j.optInt("helper_version_code", 0);
            this.changelog = j.optString("changelog", "");
            this.assistappUrl = j.optString("assistapp_url", "");
            this.assistappSha256 = j.optString("assistapp_sha256", "");
            this.assistappSize = j.optLong("assistapp_size", 0L);
            this.modehelperUrl = j.optString("modehelper_url", "");
            this.modehelperSha256 = j.optString("modehelper_sha256", "");
            this.modehelperSize = j.optLong("modehelper_size", 0L);
        }
    }

    static final class CheckinResult {
        final boolean ok;
        final String error;
        final String vin;
        final String status; // "approved" | "pending" | "disapproved"
        final boolean allowed;
        final boolean serviceMode;
        final String message;
        final ReleaseInfo latestRelease;

        CheckinResult(boolean ok, String error, String vin, String status, boolean allowed,
                      boolean serviceMode, String message, ReleaseInfo latestRelease) {
            this.ok = ok;
            this.error = error;
            this.vin = vin;
            this.status = status;
            this.allowed = allowed;
            this.serviceMode = serviceMode;
            this.message = message;
            this.latestRelease = latestRelease;
        }
    }

    static final class UpdateResult {
        final boolean ok;
        final String error;
        final boolean allowed;
        final String status;
        final String message;
        final boolean updateAvailable;
        final boolean needsApp;
        final boolean needsHelper;
        final ReleaseInfo release;

        UpdateResult(boolean ok, String error, boolean allowed, String status, String message,
                     boolean updateAvailable, boolean needsApp, boolean needsHelper, ReleaseInfo release) {
            this.ok = ok;
            this.error = error;
            this.allowed = allowed;
            this.status = status;
            this.message = message;
            this.updateAvailable = updateAvailable;
            this.needsApp = needsApp;
            this.needsHelper = needsHelper;
            this.release = release;
        }
    }

    interface ProgressListener {
        void onProgress(int pct);
    }

    private CloudClient() { }

    static CheckinResult checkin(String vin, String huVersion, String trim,
                                 String appVer, int appCode,
                                 String helperVer, int helperCode,
                                 String fingerprint) {
        HttpURLConnection conn = null;
        try {
            JSONObject req = new JSONObject();
            req.put("vin", vin);
            req.put("hu_version", huVersion != null ? huVersion : "");
            req.put("trim", trim != null ? trim : "unknown");
            req.put("app_version", appVer != null ? appVer : "");
            req.put("app_version_code", appCode);
            req.put("helper_version", helperVer != null ? helperVer : "");
            req.put("helper_version_code", helperCode);
            req.put("fingerprint", fingerprint != null ? fingerprint : "");

            byte[] body = req.toString().getBytes(StandardCharsets.UTF_8);
            conn = (HttpURLConnection) new URL(BASE_URL + "/api/v1/device/checkin").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(12_000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("User-Agent", "DriveAssist/" + appCode);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body);
                os.flush();
            }

            int code = conn.getResponseCode();
            String respStr = readAll(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            if (code < 200 || code >= 300) {
                return new CheckinResult(false, "HTTP " + code, vin, "", false, false, "", null);
            }
            JSONObject j = new JSONObject(respStr);
            JSONObject relObj = j.optJSONObject("latest_release");
            return new CheckinResult(
                    true, "",
                    j.optString("vin", vin),
                    j.optString("status", "pending"),
                    j.optBoolean("allowed", false),
                    j.optBoolean("service_mode", false),
                    j.optString("message", ""),
                    relObj != null ? new ReleaseInfo(relObj) : null);
        } catch (Throwable t) {
            Log.w(TAG, "checkin failed: " + t);
            return new CheckinResult(false, t.getClass().getSimpleName() + ": " + t.getMessage(),
                    vin, "", false, false, "", null);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static UpdateResult checkUpdate(String vin, int appCode, int helperCode) {
        HttpURLConnection conn = null;
        try {
            String qs = "vin=" + URLEncoder.encode(vin != null ? vin : "", "UTF-8")
                    + "&app_version_code=" + appCode
                    + "&helper_version_code=" + helperCode;
            conn = (HttpURLConnection) new URL(BASE_URL + "/api/v1/update/check?" + qs).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(12_000);
            conn.setRequestProperty("User-Agent", "DriveAssist/" + appCode);

            int code = conn.getResponseCode();
            String respStr = readAll(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            if (code < 200 || code >= 300) {
                return new UpdateResult(false, "HTTP " + code, true, "", "", false, false, false, null);
            }
            JSONObject j = new JSONObject(respStr);
            JSONObject relObj = j.optJSONObject("release");
            return new UpdateResult(
                    true, "",
                    j.optBoolean("allowed", true),
                    j.optString("status", "approved"),
                    j.optString("message", ""),
                    j.optBoolean("update_available", false),
                    j.optBoolean("needs_app", false),
                    j.optBoolean("needs_helper", false),
                    relObj != null ? new ReleaseInfo(relObj) : null);
        } catch (Throwable t) {
            Log.w(TAG, "checkUpdate failed: " + t);
            return new UpdateResult(false, t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName(),
                    true, "", "", false, false, false, null);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static String downloadAndVerify(String urlPath, String expectedSha256, File dst, ProgressListener cb) {
        HttpURLConnection conn = null;
        try {
            String fullUrl = urlPath.startsWith("http") ? urlPath : (BASE_URL + urlPath);
            conn = (HttpURLConnection) new URL(fullUrl).openConnection();
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(60_000);
            int code = conn.getResponseCode();
            if (code != 200) return "Ошибка загрузки: HTTP " + code;

            long contentLen = conn.getContentLengthLong();
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long done = 0;
            int lastPct = -1;
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    md.update(buf, 0, n);
                    done += n;
                    if (cb != null && contentLen > 0) {
                        int pct = (int) Math.min(100, (done * 100L) / contentLen);
                        if (pct != lastPct) {
                            lastPct = pct;
                            cb.onProgress(pct);
                        }
                    }
                }
                out.flush();
            }
            if (expectedSha256 != null && !expectedSha256.trim().isEmpty()) {
                StringBuilder hex = new StringBuilder(64);
                for (byte b : md.digest()) hex.append(String.format(Locale.US, "%02x", b & 0xff));
                if (!hex.toString().equalsIgnoreCase(expectedSha256.trim())) {
                    dst.delete();
                    return "Контрольная сумма SHA-256 не совпала";
                }
            }
            return "ok";
        } catch (Throwable t) {
            if (dst.exists()) dst.delete();
            return "Ошибка скачивания: " + (t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static final class StoreAppInfo {
        final int id;
        final String name;
        final String packageName;
        final String category;
        final String description;
        final String accentColor;
        final String versionName;
        final boolean hasApk;
        final long apkSize;
        final String apkSha256;
        final String downloadUrl;

        StoreAppInfo(JSONObject j) {
            this.id = j.optInt("id", 0);
            this.name = j.optString("name", "");
            this.packageName = j.optString("package_name", "");
            this.category = j.optString("category", "");
            this.description = j.optString("description", "");
            this.accentColor = j.optString("accent_color", "#1366F5");
            this.versionName = j.optString("version_name", "");
            this.hasApk = j.optBoolean("has_apk", false);
            this.apkSize = j.optLong("apk_size", 0L);
            this.apkSha256 = j.optString("apk_sha256", "");
            this.downloadUrl = j.optString("download_url", "");
        }
    }

    static final class StoreListResult {
        final boolean ok;
        final String error;
        final List<StoreAppInfo> apps;

        StoreListResult(boolean ok, String error, List<StoreAppInfo> apps) {
            this.ok = ok;
            this.error = error;
            this.apps = apps;
        }
    }

    static StoreListResult fetchStoreApps() {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(BASE_URL + "/api/v1/store/apps").openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(12_000);
            int code = conn.getResponseCode();
            if (code != 200) {
                return new StoreListResult(false, "HTTP " + code, new ArrayList<>());
            }
            JSONObject resp = new JSONObject(readAll(conn.getInputStream()));
            JSONArray arr = resp.optJSONArray("apps");
            List<StoreAppInfo> list = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) list.add(new StoreAppInfo(o));
                }
            }
            return new StoreListResult(true, "", list);
        } catch (Throwable t) {
            Log.w(TAG, "fetchStoreApps failed: " + t);
            return new StoreListResult(false, t.getMessage() != null ? t.getMessage() : "network error",
                    new ArrayList<>());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        ByteArrayOutputStream baos = new ByteArrayOutputStream(1024);
        byte[] buf = new byte[4096];
        int n;
        try (InputStream in = is) {
            while ((n = in.read(buf)) > 0) baos.write(buf, 0, n);
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }
}

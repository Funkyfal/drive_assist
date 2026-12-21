package com.geely.modehelper;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import java.io.ByteArrayOutputStream;
import java.net.NetworkInterface;
import java.util.HashMap;
import java.util.List;

/**
 * Reads live media metadata (title, artist, playing state, scaled cover art) and dispatches
 * transport commands (prev, play_pause, next, seek +-10s) using system-privileged MediaSessionManager.
 */
final class MediaBridge {
    private static final String TAG = CarMode.TAG;
    private static String cachedArtKey = "";
    private static byte[] cachedArtBytes = null;
    private static final HashMap<String, String> pkgLastSig = new HashMap<>();
    private static final HashMap<String, Long> pkgLastChangeAt = new HashMap<>();
    private static String lastPickLog = "";

    private MediaBridge() { }

    static void putStatus(Context ctx, Bundle out) {
        try {
            MediaController ctrl = findActiveController(ctx);
            if (ctrl == null) {
                out.putBoolean("media_has_session", false);
                return;
            }
            out.putBoolean("media_has_session", true);
            out.putString("media_pkg", ctrl.getPackageName() != null ? ctrl.getPackageName() : "");
            PlaybackState ps = ctrl.getPlaybackState();
            boolean playing = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
            out.putBoolean("media_playing", playing);
            out.putLong("media_pos_ms", ps != null ? ps.getPosition() : -1L);

            MediaMetadata md = ctrl.getMetadata();
            if (md != null) {
                String title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                if (title == null || title.trim().isEmpty()) {
                    title = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                }
                String artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (artist == null || artist.trim().isEmpty()) {
                    artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                }
                if (artist == null || artist.trim().isEmpty()) {
                    artist = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
                }
                out.putString("media_title", title != null ? title.trim() : "");
                out.putString("media_artist", artist != null ? artist.trim() : "");

                String artKey = (title == null ? "" : title) + "|" + (artist == null ? "" : artist);
                if (!artKey.equals(cachedArtKey)) {
                    Bitmap bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                    if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
                    if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                    cachedArtBytes = encodeThumb(bmp);
                    cachedArtKey = artKey;
                }
                if (cachedArtBytes != null && cachedArtBytes.length > 0) {
                    out.putByteArray("media_art", cachedArtBytes);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "media: putStatus: " + t);
        }
    }

    static boolean execute(Context ctx, String cmd) {
        if (cmd == null || cmd.isEmpty()) return false;
        boolean playingNow = isMusicPlaying(ctx);
        try {
            MediaController ctrl = findActiveController(ctx);
            if (ctrl != null) {
                rememberController(ctrl);
                MediaController.TransportControls tc = ctrl.getTransportControls();
                PlaybackState ps = ctrl.getPlaybackState();
                int st = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
                boolean ctrlPlaying = (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING);
                Log.i(TAG, "media: cmd=" + cmd + " pkg=" + ctrl.getPackageName() + " state=" + st);
                if ("prev".equals(cmd)) {
                    tc.skipToPrevious();
                    return true;
                }
                if ("next".equals(cmd)) {
                    tc.skipToNext();
                    return true;
                }
                if ("play".equals(cmd)) {
                    tc.play();
                    return true;
                }
                if ("pause".equals(cmd)) {
                    tc.pause();
                    return true;
                }
                if ("play_pause".equals(cmd)) {
                    if (ctrlPlaying) {
                        tc.pause();
                    } else {
                        tc.play();
                    }
                    return true;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "media: controller cmd(" + cmd + ") failed: " + t);
        }

        // Fallback via AudioManager hardware media key dispatch only when no MediaSession exists
        int keyCode = -1;
        if ("prev".equals(cmd)) keyCode = KeyEvent.KEYCODE_MEDIA_PREVIOUS;
        else if ("next".equals(cmd)) keyCode = KeyEvent.KEYCODE_MEDIA_NEXT;
        else if ("play".equals(cmd)) keyCode = KeyEvent.KEYCODE_MEDIA_PLAY;
        else if ("pause".equals(cmd)) keyCode = KeyEvent.KEYCODE_MEDIA_PAUSE;
        else if ("play_pause".equals(cmd)) keyCode = playingNow ? KeyEvent.KEYCODE_MEDIA_PAUSE : KeyEvent.KEYCODE_MEDIA_PLAY;
        if (keyCode < 0) return false;
        return dispatchMediaKey(ctx, keyCode);
    }

    private static void rememberController(MediaController c) {
        if (c == null) return;
        String pkg = c.getPackageName();
        if (pkg != null) {
            pkgLastChangeAt.put(pkg, SystemClock.elapsedRealtime());
        }
    }

    static boolean isMusicPlaying(Context ctx) {
        try {
            MediaController ctrl = findActiveController(ctx);
            if (ctrl != null) {
                PlaybackState ps = ctrl.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) return true;
            }
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.isMusicActive()) return true;
        } catch (Throwable ignored) { }
        return false;
    }

    /**
     * Pauses ONLY the MediaSession that is genuinely PLAYING right now and returns its package name,
     * or "" if nothing is playing. Used by door-open auto-pause so we never resume a different app.
     */
    static String pauseActiveAndReturnPkg(Context ctx) {
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return "";
            List<MediaController> list = msm.getActiveSessions(null);
            if (list == null || list.isEmpty()) return "";
            boolean cpUp = isCarplayOrAutoLinkUp();
            for (MediaController c : list) {
                if (c == null) continue;
                String pkg = c.getPackageName();
                if (pkg == null || pkg.isEmpty()) continue;
                if (("com.njda.carplay".equals(pkg) || "com.njda.aauto".equals(pkg)) && !cpUp) continue;
                PlaybackState ps = c.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                    c.getTransportControls().pause();
                    rememberController(c);
                    Log.i(TAG, "door_pause: paused exact pkg=" + pkg);
                    return pkg;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "door_pause: pauseActive failed: " + t);
        }
        return "";
    }

    /**
     * Resumes ONLY the exact package previously paused by door-open, and only if that package
     * is still connected/alive (e.g. refuses CarPlay if cable was unplugged, never falls back to Spotify).
     */
    static boolean resumeExactPackage(Context ctx, String targetPkg) {
        if (targetPkg == null || targetPkg.isEmpty()) return false;
        try {
            if (("com.njda.carplay".equals(targetPkg) || "com.njda.aauto".equals(targetPkg))
                    && !isCarplayOrAutoLinkUp()) {
                Log.i(TAG, "door_pause: skip resume " + targetPkg + " (link is down)");
                return false;
            }
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return false;
            List<MediaController> list = msm.getActiveSessions(null);
            if (list == null) return false;
            for (MediaController c : list) {
                if (c != null && targetPkg.equals(c.getPackageName())) {
                    PlaybackState ps = c.getPlaybackState();
                    int st = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
                    if (st == PlaybackState.STATE_PAUSED || st == PlaybackState.STATE_STOPPED) {
                        c.getTransportControls().play();
                        rememberController(c);
                        Log.i(TAG, "door_pause: resumed exact pkg=" + targetPkg);
                        return true;
                    }
                    return false;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "door_pause: resumeExact(" + targetPkg + ") failed: " + t);
        }
        return false;
    }

    /**
     * Handles steering-wheel Next/Previous hardware keys for third-party media apps
     * (Spotify, Yandex Music, SmartTube, etc.).
     * Only dispatches to the third-party app that is currently PLAYING (or most recently active
     * when no stock player is playing), so stock Bluetooth/CarPlay/Radio are never double-triggered.
     */
    static boolean handleSteeringTrackKey(Context ctx, String action) {
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return false;
            List<MediaController> list = msm.getActiveSessions(null);
            if (list == null || list.isEmpty()) {
                Log.i(TAG, "media: steering " + action + " -> no active sessions");
                return false;
            }

            android.content.pm.PackageManager pm = ctx.getPackageManager();
            MediaController playingThirdParty = null;
            MediaController recentThirdParty = null;
            long recentThirdPartyAt = -1L;
            boolean stockPlaying = false;

            boolean cpUp = isCarplayOrAutoLinkUp();
            for (MediaController c : list) {
                if (c == null) continue;
                String pkg = c.getPackageName();
                if (pkg == null || pkg.isEmpty()) continue;
                // Ignore zombie CarPlay / Android Auto sessions when USB/AP is down
                if (("com.njda.carplay".equals(pkg) || "com.njda.aauto".equals(pkg)) && !cpUp) continue;
                PlaybackState ps = c.getPlaybackState();
                int st = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
                boolean playing = (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING);

                boolean isThirdParty = false;
                try {
                    isThirdParty = StealthMode.isThirdPartyUserApp(pm.getApplicationInfo(pkg, 0));
                } catch (Throwable ignored) { }

                if (isThirdParty) {
                    if (playing) {
                        playingThirdParty = c;
                        break;
                    }
                    Long t = pkgLastChangeAt.get(pkg);
                    long score = t != null ? t : 0L;
                    if (recentThirdParty == null || score > recentThirdPartyAt) {
                        recentThirdParty = c;
                        recentThirdPartyAt = score;
                    }
                } else if (playing) {
                    stockPlaying = true;
                }
            }

            MediaController target = playingThirdParty != null
                    ? playingThirdParty
                    : (!stockPlaying ? recentThirdParty : null);
            if (target == null) {
                Log.i(TAG, "media: steering " + action + " -> skipped (stockPlaying=" + stockPlaying + ")");
                return false;
            }

            rememberController(target);
            PlaybackState ps = target.getPlaybackState();
            int st = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
            Log.i(TAG, "media: steering " + action + " -> " + target.getPackageName() + " (state=" + st + ")");
            MediaController.TransportControls tc = target.getTransportControls();
            if ("next".equals(action)) tc.skipToNext();
            else if ("prev".equals(action)) tc.skipToPrevious();
            else if ("play_pause".equals(action)) {
                if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING) tc.pause();
                else tc.play();
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "media: handleSteeringTrackKey failed: " + t);
            return false;
        }
    }

    static boolean dispatchMediaKey(Context ctx, int keyCode) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            long now = SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "media: dispatchMediaKey(" + keyCode + "): " + t);
            return false;
        }
    }

    private static String keptAlivePkg = "";
    private static final String KEEP_ALIVE_TAG = "smart_geely_keepalive";
    private static final int KEEP_ALIVE_ID = 77421;

    /**
     * Prevents GeelyAutoLauncher's RecentAppMonitor from calling removeTask() on a playing
     * third-party music app (like Spotify) 30s after backgrounding.
     *
     * RecentAppMonitor skips removeTask() whenever NotificationDataManager.isNotificationExist(pkg)
     * returns true (which requires a notification for pkg WITHOUT FLAG_FOREGROUND_SERVICE).
     * Spotify's own playback notification has FLAG_FOREGROUND_SERVICE (0x40), so RecentAppMonitor
     * ignores it and kills the task at 30s. As android.uid.system (uid=1000), modehelper can post
     * a silent IMPORTANCE_MIN notification under the playing app's package without FLAG_FOREGROUND_SERVICE
     * while it plays, and cancel it when paused/stopped.
     */
    static void maintainPlayingAppForeground(Context ctx) {
        try {
            String targetPkg = "";

            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                List<MediaController> list = msm.getActiveSessions(null);
                if (list != null) {
                    android.content.pm.PackageManager pm = ctx.getPackageManager();
                    boolean cpUp = isCarplayOrAutoLinkUp();
                    for (MediaController c : list) {
                        if (c == null) continue;
                        String pkg = c.getPackageName();
                        if (pkg == null || pkg.isEmpty()) continue;
                        if (("com.njda.carplay".equals(pkg) || "com.njda.aauto".equals(pkg)) && !cpUp) continue;
                        PlaybackState ps = c.getPlaybackState();
                        int st = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
                        if (st != PlaybackState.STATE_PLAYING && st != PlaybackState.STATE_BUFFERING) continue;
                        try {
                            if (StealthMode.isThirdPartyUserApp(pm.getApplicationInfo(pkg, 0))) {
                                targetPkg = pkg;
                                break;
                            }
                        } catch (Throwable ignored) { }
                    }
                }
            }

            if (targetPkg.equals(keptAlivePkg)) return;

            Object inm = android.app.NotificationManager.class.getMethod("getService").invoke(null);
            if (!keptAlivePkg.isEmpty()) {
                try {
                    inm.getClass().getMethod("cancelNotificationWithTag",
                            String.class, String.class, int.class, int.class)
                            .invoke(inm, keptAlivePkg, KEEP_ALIVE_TAG, KEEP_ALIVE_ID, 0);
                    Log.i(TAG, "media_keepalive: cleared shield for " + keptAlivePkg);
                } catch (Throwable ignored) { }
                keptAlivePkg = "";
            }
            if (!targetPkg.isEmpty()) {
                // Ensure a silent IMPORTANCE_LOW channel exists for targetPkg
                String chId = "com.spotify.music".equals(targetPkg) ? "playback_channel" : "smart_geely_bg";
                if (!"playback_channel".equals(chId)) {
                    try {
                        android.app.NotificationChannel ch = new android.app.NotificationChannel(
                                chId, "Playback keep-alive", android.app.NotificationManager.IMPORTANCE_LOW);
                        ch.setSound(null, null);
                        ch.enableLights(false);
                        ch.enableVibration(false);
                        Object slice = Class.forName("android.content.pm.ParceledListSlice")
                                .getConstructor(java.util.List.class)
                                .newInstance(java.util.Collections.singletonList(ch));
                        int targetUid = ctx.getPackageManager().getApplicationInfo(targetPkg, 0).uid;
                        inm.getClass().getMethod("createNotificationChannelsForPackage",
                                String.class, int.class, Class.forName("android.content.pm.ParceledListSlice"))
                                .invoke(inm, targetPkg, targetUid, slice);
                    } catch (Throwable t) {
                        Log.w(TAG, "media_keepalive: createChannel(" + targetPkg + "): " + t);
                    }
                }

                android.app.Notification n = new android.app.Notification.Builder(ctx, chId)
                        .setSmallIcon(android.R.drawable.ic_media_play)
                        .setContentTitle("Playing")
                        .build();
                // Make sure FLAG_FOREGROUND_SERVICE (0x40) is NOT set so RecentAppMonitor sees it!
                n.flags &= ~64;

                inm.getClass().getMethod("enqueueNotificationWithTag",
                        String.class, String.class, String.class, int.class,
                        android.app.Notification.class, int.class)
                        .invoke(inm, targetPkg, targetPkg, KEEP_ALIVE_TAG, KEEP_ALIVE_ID, n, 0);
                keptAlivePkg = targetPkg;
                Log.i(TAG, "media_keepalive: posted shield notification for " + targetPkg + " ch=" + chId);
            }
        } catch (Throwable t) {
            Log.w(TAG, "media_keepalive failed: " + t);
        }
    }

    private static final int PROP_CLUSTER_TITLE = 0x21103015;  // AP_MEDIA_PLAYING_SOURCE_MESSAGE (String)
    private static final int PROP_CLUSTER_ARTIST = 0x21103016; // AP_MEDIA_SINGER_NAME (String)
    private static String lastClusterSig = "";
    private static Object cachedMediaInteraction = null;
    private static boolean dimInitAttempted = false;

    private static Object getDimMediaInteraction(Context ctx) {
        if (cachedMediaInteraction != null) return cachedMediaInteraction;
        if (dimInitAttempted) return null;
        dimInitAttempted = true;
        try {
            Class<?> dimCls = Class.forName("com.ecarx.xui.adaptapi.diminteraction.DimInteraction");
            Object dim = dimCls.getMethod("create", Context.class).invoke(null, ctx.getApplicationContext());
            if (dim != null) {
                cachedMediaInteraction = dimCls.getMethod("getMediaInteraction").invoke(dim);
                Log.i(TAG, "cluster_media: DimInteraction.getMediaInteraction() -> " + cachedMediaInteraction);
            }
        } catch (Throwable t) {
            Log.w(TAG, "cluster_media: DimInteraction init failed: " + t);
        }
        return cachedMediaInteraction;
    }

    /**
     * Pushes current track title & artist from a playing third-party music app
     * (Spotify, Yandex Music, SmartTube) to the instrument cluster behind the steering wheel
     * via ECarX DimInteraction.IMediaInteraction.updatePlaybackInfo() + VHAL fallback.
     */
    static void syncClusterMedia(Context ctx, android.car.hardware.property.CarPropertyManager cpm) {
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return;
            List<MediaController> list = msm.getActiveSessions(null);
            if (list == null) return;

            android.content.pm.PackageManager pm = ctx.getPackageManager();
            boolean cpUp = isCarplayOrAutoLinkUp();
            MediaController playingThirdParty = null;
            for (MediaController c : list) {
                if (c == null) continue;
                String pkg = c.getPackageName();
                if (pkg == null || pkg.isEmpty()) continue;
                if (("com.njda.carplay".equals(pkg) || "com.njda.aauto".equals(pkg)) && !cpUp) continue;
                PlaybackState ps = c.getPlaybackState();
                int st = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
                if (st != PlaybackState.STATE_PLAYING) continue;
                try {
                    if (StealthMode.isThirdPartyUserApp(pm.getApplicationInfo(pkg, 0))) {
                        playingThirdParty = c;
                        break;
                    }
                } catch (Throwable ignored) { }
            }
            if (playingThirdParty == null) return;

            MediaMetadata md = playingThirdParty.getMetadata();
            if (md == null) return;
            String rawTitle = md.getString(MediaMetadata.METADATA_KEY_TITLE);
            if (rawTitle == null || rawTitle.trim().isEmpty()) {
                rawTitle = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            }
            String rawArtist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (rawArtist == null || rawArtist.trim().isEmpty()) {
                rawArtist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            }
            String rawAlbum = md.getString(MediaMetadata.METADATA_KEY_ALBUM);
            final String title = rawTitle != null ? rawTitle.trim() : "";
            final String artist = rawArtist != null ? rawArtist.trim() : "";
            final String album = rawAlbum != null ? rawAlbum.trim() : "";
            final long duration = Math.max(0L, md.getLong(MediaMetadata.METADATA_KEY_DURATION));
            if (title.isEmpty()) return;

            String sig = playingThirdParty.getPackageName() + "|" + title + "|" + artist;
            if (sig.equals(lastClusterSig)) return;
            lastClusterSig = sig;

            // 1. Primary: ECarX DimInteraction.IMediaInteraction.updatePlaybackInfo(IPlaybackInfo)
            Object mi = getDimMediaInteraction(ctx);
            if (mi != null) {
                try {
                    Class<?> infoIf = Class.forName("com.ecarx.xui.adaptapi.diminteraction.IMediaInteraction$IPlaybackInfo");
                    Object proxy = java.lang.reflect.Proxy.newProxyInstance(
                            infoIf.getClassLoader(),
                            new Class<?>[]{ infoIf },
                            (p, m, args) -> {
                                String n = m.getName();
                                if ("getTitle".equals(n)) return title;
                                if ("getArtist".equals(n)) return artist;
                                if ("getAlbum".equals(n)) return album;
                                if ("getUUID".equals(n)) return sig;
                                if ("getDuration".equals(n)) return duration;
                                if ("getPlaybackStatus".equals(n)) return 1; // PLAYING
                                if ("getSourceType".equals(n)) return 2;     // BT/Music card on Global EX2 DIM
                                if ("getPlayingItemPositionInQueue".equals(n)) return 0;
                                if ("getFavoriteState".equals(n)) return 0;
                                if ("getLoopMode".equals(n)) return 0;
                                if ("getRadioMode".equals(n)) return -1;
                                if (m.getReturnType() == String.class) return "";
                                if (m.getReturnType() == int.class) return 0;
                                if (m.getReturnType() == long.class) return 0L;
                                if (m.getReturnType() == boolean.class) return false;
                                return null;
                            });
                    mi.getClass().getMethod("updatePlaybackInfo", infoIf).invoke(mi, proxy);
                    Log.i(TAG, "cluster_media: DimInteraction OK '" + title + "' / '" + artist + "'");
                } catch (Throwable t) {
                    Log.w(TAG, "cluster_media: DimInteraction call failed: " + t);
                }
            }

            // 2. Secondary: VHAL string properties
            if (cpm != null) {
                try {
                    java.lang.reflect.Method setProp = cpm.getClass().getMethod(
                            "setProperty", Class.class, int.class, int.class, Object.class);
                    setProp.invoke(cpm, String.class, PROP_CLUSTER_TITLE, 0,
                            title.length() > 60 ? title.substring(0, 60) : title);
                    setProp.invoke(cpm, String.class, PROP_CLUSTER_ARTIST, 0,
                            artist.length() > 60 ? artist.substring(0, 60) : artist);
                } catch (Throwable ignored) { }
            }
        } catch (Throwable t) {
            Log.w(TAG, "cluster_media failed: " + t);
        }
    }

    private static boolean isCarplayOrAutoLinkUp() {
        try {
            NetworkInterface usb = NetworkInterface.getByName("usb0");
            if (usb != null && usb.isUp()) return true;
        } catch (Throwable ignored) { }
        try {
            NetworkInterface ap = NetworkInterface.getByName("ap0");
            if (ap != null && ap.isUp()) return true;
        } catch (Throwable ignored) { }
        return false;
    }

    private static MediaController findActiveController(Context ctx) {
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return null;
            List<MediaController> list = msm.getActiveSessions(null);
            if (list == null || list.isEmpty()) return null;

            boolean carLinkUp = isCarplayOrAutoLinkUp();
            long now = SystemClock.elapsedRealtime();

            // NOTE: On Android 9, MediaController.getPlaybackState() synthesizes
            // lastPositionUpdateTime = elapsedRealtime() on every call for STATE_PLAYING,
            // so we NEVER trust getLastPositionUpdateTime(). Instead:
            //  1. Skip zombie com.njda.carplay / com.njda.aauto sessions when usb0/ap0 are down.
            //  2. Track our own lastChangeAt whenever a session's (state, title, artist) changes.
            MediaController best = null;
            long bestScore = Long.MIN_VALUE;

            for (MediaController c : list) {
                String pkg = c.getPackageName();
                if (pkg == null) continue;
                if (!carLinkUp && ("com.njda.carplay".equals(pkg) || "com.njda.aauto".equals(pkg))) {
                    continue;
                }
                PlaybackState ps = c.getPlaybackState();
                MediaMetadata md = c.getMetadata();
                if (md == null && ps == null) continue;

                int st = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
                String title = md != null ? md.getString(MediaMetadata.METADATA_KEY_TITLE) : "";
                String artist = md != null ? md.getString(MediaMetadata.METADATA_KEY_ARTIST) : "";
                String sig = st + "|" + (title != null ? title : "") + "|" + (artist != null ? artist : "");

                String prevSig = pkgLastSig.get(pkg);
                if (prevSig == null) {
                    pkgLastSig.put(pkg, sig);
                    if (!pkgLastChangeAt.containsKey(pkg)) {
                        // First time seen: give playing sessions a slight head start over idle ones
                        pkgLastChangeAt.put(pkg, (st == PlaybackState.STATE_PLAYING) ? 1000L : 1L);
                    }
                } else if (!prevSig.equals(sig)) {
                    pkgLastSig.put(pkg, sig);
                    pkgLastChangeAt.put(pkg, now);
                }

                Long ch = pkgLastChangeAt.get(pkg);
                long score = ch != null ? ch : 0L;
                if (best == null || score > bestScore) {
                    best = c;
                    bestScore = score;
                }
            }

            if (best == null) return null;
            PlaybackState bps = best.getPlaybackState();
            int bst = bps != null ? bps.getState() : -1;
            String logSig = best.getPackageName() + ":" + bst;
            if (!logSig.equals(lastPickLog)) {
                lastPickLog = logSig;
                Log.i(TAG, "media: pick=" + best.getPackageName() + " state=" + bst + " carLink=" + carLinkUp);
            }
            return best;
        } catch (Throwable t) {
            Log.w(TAG, "media: getActiveSessions: " + t);
            return null;
        }
    }

    private static byte[] encodeThumb(Bitmap bmp) {
        if (bmp == null || bmp.isRecycled()) return null;
        try {
            int maxDim = 160;
            int w = bmp.getWidth(), h = bmp.getHeight();
            Bitmap scaled = bmp;
            if (w > maxDim || h > maxDim) {
                float s = Math.min((float) maxDim / w, (float) maxDim / h);
                scaled = Bitmap.createScaledBitmap(bmp, Math.max(1, Math.round(w * s)),
                        Math.max(1, Math.round(h * s)), true);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
            scaled.compress(Bitmap.CompressFormat.JPEG, 78, out);
            if (scaled != bmp) scaled.recycle();
            return out.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }
}

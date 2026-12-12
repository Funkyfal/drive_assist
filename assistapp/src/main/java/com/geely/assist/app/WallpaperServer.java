package com.geely.assist.app;

import android.content.Context;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.Locale;

/**
 * Lightweight local HTTP server for uploading wallpaper images from a phone browser
 * over Wi-Fi (scanned via QR code in MainActivity settings).
 */
final class WallpaperServer {
    private static final String TAG = "DriveAssist";
    static final int PORT = 8787;
    private static final int MAX_UPLOAD_BYTES = 16 * 1024 * 1024;

    interface Listener {
        void onWallpaperUploaded(File savedFile);
    }

    private final Context app;
    private final Listener listener;
    private volatile boolean running;
    private volatile ServerSocket serverSocket;

    WallpaperServer(Context ctx, Listener listener) {
        this.app = ctx.getApplicationContext();
        this.listener = listener;
    }

    synchronized boolean start() {
        if (running) return true;
        try {
            ServerSocket ss = new ServerSocket(PORT);
            ss.setReuseAddress(true);
            serverSocket = ss;
            running = true;
            new Thread(() -> acceptLoop(ss), "wallpaper-http").start();
            Log.i(TAG, "WallpaperServer started on port " + PORT);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "WallpaperServer start failed: " + t);
            return false;
        }
    }

    synchronized void stop() {
        running = false;
        ServerSocket ss = serverSocket;
        serverSocket = null;
        if (ss != null) {
            try { ss.close(); } catch (Throwable ignored) { }
        }
    }

    boolean isRunning() {
        return running;
    }

    static String findLocalUrl() {
        String ip = findLanIpv4();
        return ip == null ? null : ("http://" + ip + ":" + PORT);
    }

    private static String findLanIpv4() {
        String fallback = null;
        try {
            for (String preferred : new String[] { "wlan0", "ap0", "eth0" }) {
                NetworkInterface ni = NetworkInterface.getByName(preferred);
                if (ni == null || !ni.isUp()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
            Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
            while (all != null && all.hasMoreElements()) {
                NetworkInterface ni = all.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        if (fallback == null) fallback = a.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) { }
        return fallback;
    }

    private void acceptLoop(ServerSocket ss) {
        while (running) {
            try {
                final Socket client = ss.accept();
                new Thread(() -> handleClient(client), "wallpaper-http-req").start();
            } catch (Throwable t) {
                if (running) Log.w(TAG, "WallpaperServer accept error: " + t);
                break;
            }
        }
    }

    private void handleClient(Socket sock) {
        try {
            sock.setSoTimeout(15_000);
            InputStream in = new BufferedInputStream(sock.getInputStream());
            OutputStream out = sock.getOutputStream();

            String reqLine = readLine(in);
            if (reqLine == null || reqLine.isEmpty()) return;
            String[] parts = reqLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "GET";
            String path = parts.length > 1 ? parts[1] : "/";

            int contentLength = 0;
            String filename = "photo.jpg";
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String k = line.substring(0, colon).trim().toLowerCase(Locale.ENGLISH);
                String v = line.substring(colon + 1).trim();
                if ("content-length".equals(k)) {
                    try { contentLength = Integer.parseInt(v); } catch (NumberFormatException ignored) { }
                } else if ("x-filename".equals(k) && !v.isEmpty()) {
                    filename = sanitizeName(v);
                }
            }

            if ("GET".equals(method) && ("/".equals(path) || path.startsWith("/?"))) {
                sendResponse(out, "200 OK", "text/html; charset=utf-8", UPLOAD_HTML.getBytes(StandardCharsets.UTF_8));
            } else if ("POST".equals(method) && path.startsWith("/upload")) {
                if (contentLength <= 0 || contentLength > MAX_UPLOAD_BYTES) {
                    sendResponse(out, "400 Bad Request", "text/plain; charset=utf-8",
                            "Некорректный размер файла (до 16 МБ)".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                File dir = new File(app.getFilesDir(), "wallpapers");
                if (!dir.exists()) dir.mkdirs();
                String ext = guessExt(filename);
                String base = filename.replaceFirst("\\.[^.]+$", "");
                if (base.isEmpty()) base = "wallpaper";
                File dst = new File(dir, base + "_" + (System.currentTimeMillis() % 100000) + ext);

                int remaining = contentLength;
                byte[] buf = new byte[16384];
                try (FileOutputStream fos = new FileOutputStream(dst)) {
                    while (remaining > 0) {
                        int n = in.read(buf, 0, Math.min(buf.length, remaining));
                        if (n < 0) break;
                        fos.write(buf, 0, n);
                        remaining -= n;
                    }
                    fos.flush();
                }
                if (remaining != 0) {
                    dst.delete();
                    sendResponse(out, "400 Bad Request", "text/plain; charset=utf-8",
                            "Загрузка прервана".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                Log.i(TAG, "WallpaperServer saved " + dst.getAbsolutePath() + " (" + contentLength + " bytes)");
                if (listener != null) listener.onWallpaperUploaded(dst);
                sendResponse(out, "200 OK", "text/plain; charset=utf-8",
                        "OK".getBytes(StandardCharsets.UTF_8));
            } else {
                sendResponse(out, "404 Not Found", "text/plain; charset=utf-8",
                        "Not found".getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            Log.w(TAG, "WallpaperServer client error: " + t);
        } finally {
            try { sock.close(); } catch (Throwable ignored) { }
        }
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') baos.write(b);
            if (baos.size() > 8192) break;
        }
        if (b == -1 && baos.size() == 0) return null;
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void sendResponse(OutputStream out, String status, String contentType, byte[] body) throws Exception {
        String hdr = "HTTP/1.1 " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(hdr.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static String sanitizeName(String raw) {
        String clean = raw.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (clean.length() > 40) clean = clean.substring(clean.length() - 40);
        return clean.isEmpty() ? "photo.jpg" : clean;
    }

    private static String guessExt(String name) {
        String low = name.toLowerCase(Locale.ENGLISH);
        if (low.endsWith(".png")) return ".png";
        if (low.endsWith(".webp")) return ".webp";
        return ".jpg";
    }

    private static final String UPLOAD_HTML = "<!doctype html><html lang='ru'><head>"
            + "<meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<title>Обои Geely EX2</title>"
            + "<style>"
            + "body{margin:0;background:#101418;color:#f2f4f6;font-family:-apple-system,system-ui,sans-serif;padding:24px;}"
            + ".card{max-width:460px;margin:0 auto;background:#1c232b;border-radius:18px;padding:22px;}"
            + "h2{margin:0 0 8px;font-size:22px;}p{margin:0 0 18px;color:#9aa5b1;font-size:15px;}"
            + "input[type=file]{display:block;width:100%;margin-bottom:14px;color:#f2f4f6;}"
            + "img{display:none;width:100%;max-height:240px;object-fit:cover;border-radius:12px;margin-bottom:14px;}"
            + "button{width:100%;padding:14px;border:0;border-radius:12px;background:#ff8a3d;color:#000;font-weight:700;font-size:17px;}"
            + "button:disabled{opacity:.5;}"
            + "#st{margin-top:14px;font-size:15px;min-height:22px;}"
            + "</style></head><body><div class='card'>"
            + "<h2>Обои для Geely EX2</h2>"
            + "<p>Выберите фото из галереи телефона — оно сразу загрузится и установится на экран машины.</p>"
            + "<input id='f' type='file' accept='image/*'>"
            + "<img id='p'>"
            + "<button id='b' disabled>Отправить на экран машины</button>"
            + "<div id='st'></div></div><script>"
            + "const f=document.getElementById('f'),b=document.getElementById('b'),p=document.getElementById('p'),st=document.getElementById('st');"
            + "let blob=null,fname='photo.jpg';"
            + "f.onchange=async()=>{const file=f.files[0];if(!file)return;fname=file.name||'photo.jpg';st.textContent='Подготовка...';b.disabled=true;"
            + "const url=URL.createObjectURL(file);p.src=url;p.style.display='block';"
            + "try{const img=new Image();img.src=url;await img.decode();"
            + "const c=document.createElement('canvas');const maxW=1920,maxH=1080;"
            + "let w=img.width,h=img.height;const k=Math.min(1,maxW/w,maxH/h);c.width=Math.round(w*k);c.height=Math.round(h*k);"
            + "c.getContext('2d').drawImage(img,0,0,c.width,c.height);"
            + "blob=await new Promise(r=>c.toBlob(r,'image/jpeg',0.9));fname=fname.replace(/\\.[^.]+$/,'')+'.jpg';}"
            + "catch(e){blob=file;}"
            + "st.textContent='Готово к отправке ('+Math.round(blob.size/1024)+' КБ)';b.disabled=false;};"
            + "b.onclick=async()=>{if(!blob)return;b.disabled=true;st.textContent='Отправка...';"
            + "try{const r=await fetch('/upload',{method:'POST',headers:{'X-Filename':encodeURIComponent(fname)},body:blob});"
            + "st.textContent=r.ok?'Готово! Обои установлены на экране машины.':'Ошибка: '+await r.text();}"
            + "catch(e){st.textContent='Ошибка сети: '+e;}b.disabled=false;};"
            + "</script></body></html>";
}

package com.geely.assist.app;

import android.util.Log;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Lightweight local HTTP server for uploading arbitrary files from a phone browser
 * via QR code directly into a safe, user-chosen writable directory on the head unit.
 */
final class FileUploadServer {
    private static final String TAG = "DriveAssist";
    static final int PORT = 8789;
    private static final long MAX_UPLOAD_BYTES = 100L * 1024L * 1024L;

    interface Listener {
        void onFileUploaded(File savedFile);
    }

    private final File targetDir;
    private final String displayPath;
    private final Listener listener;
    private volatile boolean running;
    private volatile ServerSocket serverSocket;

    FileUploadServer(File targetDir, String displayPath, Listener listener) {
        this.targetDir = targetDir;
        this.displayPath = displayPath != null ? displayPath : targetDir.getName();
        this.listener = listener;
    }

    synchronized boolean start() {
        if (running) return true;
        try {
            ServerSocket ss = new ServerSocket(PORT);
            ss.setReuseAddress(true);
            serverSocket = ss;
            running = true;
            new Thread(() -> acceptLoop(ss), "file-upload-http").start();
            Log.i(TAG, "FileUploadServer started on port " + PORT + " -> " + targetDir);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "FileUploadServer start failed: " + t);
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

    static String findLocalUrl() {
        String base = WallpaperServer.findLocalUrl();
        if (base == null) return null;
        return base.replace(":" + WallpaperServer.PORT, ":" + PORT);
    }

    private void acceptLoop(ServerSocket ss) {
        while (running) {
            try {
                final Socket client = ss.accept();
                new Thread(() -> handleClient(client), "file-upload-req").start();
            } catch (Throwable t) {
                if (running) Log.w(TAG, "FileUploadServer accept error: " + t);
                break;
            }
        }
    }

    private void handleClient(Socket sock) {
        try {
            sock.setSoTimeout(30_000);
            InputStream in = new BufferedInputStream(sock.getInputStream());
            OutputStream out = sock.getOutputStream();

            String reqLine = readLine(in);
            if (reqLine == null || reqLine.isEmpty()) return;
            String[] parts = reqLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "GET";
            String path = parts.length > 1 ? parts[1] : "/";

            long contentLength = 0;
            String filename = "file.bin";
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String k = line.substring(0, colon).trim().toLowerCase(Locale.ENGLISH);
                String v = line.substring(colon + 1).trim();
                if ("content-length".equals(k)) {
                    try { contentLength = Long.parseLong(v); } catch (NumberFormatException ignored) { }
                } else if ("x-filename".equals(k) && !v.isEmpty()) {
                    try {
                        filename = sanitizeName(URLDecoder.decode(v, "UTF-8"));
                    } catch (Throwable ignored) {
                        filename = sanitizeName(v);
                    }
                }
            }

            if ("GET".equals(method) && ("/".equals(path) || path.startsWith("/?"))) {
                String html = UPLOAD_HTML.replace("__DIR__", escapeHtml(displayPath));
                sendResponse(out, "200 OK", "text/html; charset=utf-8", html.getBytes(StandardCharsets.UTF_8));
            } else if ("POST".equals(method) && path.startsWith("/upload")) {
                if (contentLength <= 0 || contentLength > MAX_UPLOAD_BYTES) {
                    sendResponse(out, "400 Bad Request", "text/plain; charset=utf-8",
                            "Некорректный размер файла (до 100 МБ)".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                if (!targetDir.exists()) targetDir.mkdirs();
                File dst = uniqueFile(targetDir, filename);

                long remaining = contentLength;
                byte[] buf = new byte[32768];
                try (FileOutputStream fos = new FileOutputStream(dst)) {
                    while (remaining > 0) {
                        int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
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
                Log.i(TAG, "FileUploadServer saved " + dst.getAbsolutePath() + " (" + contentLength + " bytes)");
                if (listener != null) listener.onFileUploaded(dst);
                sendResponse(out, "200 OK", "text/plain; charset=utf-8",
                        ("Сохранено: " + dst.getName()).getBytes(StandardCharsets.UTF_8));
            } else {
                sendResponse(out, "404 Not Found", "text/plain; charset=utf-8",
                        "Not found".getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            Log.w(TAG, "FileUploadServer client error: " + t);
        } finally {
            try { sock.close(); } catch (Throwable ignored) { }
        }
    }

    private static File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 999; i++) {
            File cand = new File(dir, base + "_" + i + ext);
            if (!cand.exists()) return cand;
        }
        return new File(dir, base + "_" + (System.currentTimeMillis() % 100000) + ext);
    }

    private static String sanitizeName(String raw) {
        if (raw == null) return "file.bin";
        // Strip path separators and control chars, keep Cyrillic/Latin/digits/dots/spaces/dashes
        String s = raw.replace('/', '_').replace('\\', '_').replace("..", "_").trim();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 32 && c != ':' && c != '*' && c != '?' && c != '"' && c != '<' && c != '>' && c != '|') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        String out = sb.toString().trim();
        if (out.length() > 80) out = out.substring(out.length() - 80);
        return out.isEmpty() || ".".equals(out) ? "file.bin" : out;
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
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

    private static final String UPLOAD_HTML = "<!doctype html><html lang='ru'><head>"
            + "<meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<title>Загрузка файла — Geely EX2</title>"
            + "<style>"
            + "body{margin:0;background:#101418;color:#f2f4f6;font-family:-apple-system,system-ui,sans-serif;padding:24px;}"
            + ".card{max-width:480px;margin:0 auto;background:#1c232b;border-radius:18px;padding:22px;}"
            + "h2{margin:0 0 6px;font-size:22px;}p{margin:0 0 16px;color:#9aa5b1;font-size:15px;}"
            + ".dir{background:#12171e;padding:10px 12px;border-radius:10px;font-family:monospace;font-size:14px;color:#5aa2ff;margin-bottom:16px;word-break:break-all;}"
            + "input[type=file]{display:block;width:100%;margin-bottom:16px;color:#f2f4f6;}"
            + "button{width:100%;padding:14px;border:0;border-radius:12px;background:#1366f5;color:#fff;font-weight:700;font-size:17px;}"
            + "button:disabled{opacity:.5;}"
            + "#st{margin-top:14px;font-size:15px;min-height:22px;color:#c9d4e0;}"
            + "</style></head><body><div class='card'>"
            + "<h2>Добавить файл на ГУ</h2>"
            + "<p>Папка назначения:</p>"
            + "<div class='dir'>__DIR__</div>"
            + "<input id='f' type='file' multiple>"
            + "<button id='b' disabled>Загрузить на экран машины</button>"
            + "<div id='st'></div></div><script>"
            + "const f=document.getElementById('f'),b=document.getElementById('b'),st=document.getElementById('st');"
            + "f.onchange=()=>{if(!f.files.length){b.disabled=true;return;}b.disabled=false;"
            + "st.textContent='Выбрано файлов: '+f.files.length;};"
            + "b.onclick=async()=>{if(!f.files.length)return;b.disabled=true;let ok=0;"
            + "for(const file of f.files){st.textContent='Отправка '+file.name+'...';"
            + "try{const r=await fetch('/upload',{method:'POST',headers:{'X-Filename':encodeURIComponent(file.name)},body:file});"
            + "if(r.ok)ok++;else{st.textContent='Ошибка ('+file.name+'): '+await r.text();b.disabled=false;return;}}"
            + "catch(e){st.textContent='Ошибка сети: '+e;b.disabled=false;return;}}"
            + "st.textContent='Готово! Загружено файлов: '+ok;b.disabled=false;};"
            + "</script></body></html>";
}

package com.geely.assist.app;

import android.util.Log;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Lightweight local HTTP server (port 8788) for uploading custom audio alerts
 * (.mp3, .wav, .ogg, .m4a) from a phone browser over Wi-Fi via QR code.
 */
final class SoundUploadServer {
    private static final String TAG = "DriveAssist";
    static final int PORT = 8788;
    private static final int MAX_BYTES = 3 * 1024 * 1024;

    interface Listener {
        void onSoundUploaded(String target, String fileName, byte[] data);
    }

    private final Listener listener;
    private volatile boolean running;
    private volatile ServerSocket serverSocket;

    SoundUploadServer(Listener listener) {
        this.listener = listener;
    }

    synchronized boolean start() {
        if (running) return true;
        try {
            ServerSocket ss = new ServerSocket(PORT);
            ss.setReuseAddress(true);
            serverSocket = ss;
            running = true;
            new Thread(() -> acceptLoop(ss), "sound-http").start();
            Log.i(TAG, "SoundUploadServer started on port " + PORT);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "SoundUploadServer start failed: " + t);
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

    private void acceptLoop(ServerSocket ss) {
        while (running) {
            try {
                final Socket s = ss.accept();
                new Thread(() -> handleClient(s), "sound-req").start();
            } catch (Throwable t) {
                if (running) Log.w(TAG, "SoundUploadServer accept: " + t);
            }
        }
    }

    private void handleClient(Socket s) {
        try {
            s.setSoTimeout(30_000);
            InputStream raw = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();

            String requestLine = readLine(raw);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "GET";
            String path = parts.length > 1 ? parts[1] : "/";

            int contentLength = 0;
            String line;
            while ((line = readLine(raw)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String k = line.substring(0, colon).trim().toLowerCase(Locale.US);
                    String v = line.substring(colon + 1).trim();
                    if ("content-length".equals(k)) {
                        try { contentLength = Integer.parseInt(v); } catch (NumberFormatException ignored) { }
                    }
                }
            }

            if ("POST".equalsIgnoreCase(method) && path.startsWith("/upload")) {
                if (contentLength <= 0 || contentLength > MAX_BYTES) {
                    sendResponse(out, "413 Payload Too Large", "text/plain; charset=utf-8",
                            "Файл слишком большой (макс. 3 МБ)".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                byte[] body = readExact(raw, contentLength);
                if (body == null || body.length == 0) {
                    sendResponse(out, "400 Bad Request", "text/plain; charset=utf-8",
                            "Пустой файл".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                String name = "custom.mp3";
                String target = "speed";
                int qIdx = path.indexOf('?');
                if (qIdx >= 0) {
                    for (String param : path.substring(qIdx + 1).split("&")) {
                        String[] kv = param.split("=", 2);
                        if (kv.length == 2) {
                            try {
                                if ("name".equals(kv[0])) name = URLDecoder.decode(kv[1], "UTF-8");
                                else if ("target".equals(kv[0])) target = URLDecoder.decode(kv[1], "UTF-8");
                            } catch (Throwable ignored) { }
                        }
                    }
                }
                if (listener != null) listener.onSoundUploaded(target, name, body);
                sendResponse(out, "200 OK", "text/plain; charset=utf-8",
                        "Звук загружен на экран Geely!".getBytes(StandardCharsets.UTF_8));
                return;
            }

            byte[] html = buildHtml().getBytes(StandardCharsets.UTF_8);
            sendResponse(out, "200 OK", "text/html; charset=utf-8", html);
        } catch (Throwable t) {
            Log.w(TAG, "SoundUploadServer client: " + t);
        } finally {
            try { s.close(); } catch (Throwable ignored) { }
        }
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
        }
        if (b == -1 && buf.size() == 0) return null;
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static byte[] readExact(InputStream in, int len) throws Exception {
        byte[] data = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(data, off, len - off);
            if (n < 0) return null;
            off += n;
        }
        return data;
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

    private static String buildHtml() {
        return "<!doctype html><html lang='ru'><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>Звук оповещения — Geely</title>"
                + "<style>body{font-family:-apple-system,sans-serif;background:#12161f;color:#f3f5f8;"
                + "display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0;padding:20px;box-sizing:border-box}"
                + ".card{background:#1d2330;border-radius:20px;padding:26px;max-width:420px;width:100%;text-align:center}"
                + "h2{margin:0 0 8px}p{color:#9aa4b2;font-size:15px;margin:0 0 20px}"
                + "input[type=file]{display:none}"
                + ".btn{display:block;background:#1366F5;color:#fff;padding:15px;border-radius:12px;"
                + "font-size:17px;font-weight:600;cursor:pointer;margin-top:12px}"
                + "#st{margin-top:16px;font-size:15px;color:#4ade80;min-height:22px}</style></head><body>"
                + "<div class='card'><h2>Загрузка звуков Geely</h2>"
                + "<p>Выберите, какой звук загрузить (.mp3, .wav, .ogg, .m4a, до 3 МБ):</p>"
                + "<label class='btn' for='f_speed'>⚡ Превышение скорости (салон)</label>"
                + "<input id='f_speed' type='file' accept='audio/*,.mp3,.wav,.ogg,.m4a'>"
                + "<label class='btn' style='background:#16A34A' for='f_avas'>🔊 Движение AVAS (снаружи)</label>"
                + "<input id='f_avas' type='file' accept='audio/*,.mp3,.wav,.ogg,.m4a'>"
                + "<label class='btn' style='background:#0EA5E9' for='f_lock'>🔒 Закрытие авто (снаружи)</label>"
                + "<input id='f_lock' type='file' accept='audio/*,.mp3,.wav,.ogg,.m4a'>"
                + "<div id='st'></div></div>"
                + "<script>function bind(id,target){document.getElementById(id).addEventListener('change',async e=>{"
                + "const f=e.target.files[0];if(!f)return;"
                + "const st=document.getElementById('st');"
                + "if(f.size>3*1024*1024){st.style.color='#ff5a52';st.textContent='Файл больше 3 МБ';return;}"
                + "st.style.color='#9aa4b2';st.textContent='Отправка '+f.name+'...';"
                + "try{const r=await fetch('/upload?target='+target+'&name='+encodeURIComponent(f.name),{method:'POST',body:f});"
                + "const t=await r.text();st.style.color=r.ok?'#4ade80':'#ff5a52';st.textContent=t;}"
                + "catch(err){st.style.color='#ff5a52';st.textContent='Ошибка: '+err;}"
                + "});}bind('f_speed','speed');bind('f_avas','avas');bind('f_lock','lock');</script></body></html>";
    }
}

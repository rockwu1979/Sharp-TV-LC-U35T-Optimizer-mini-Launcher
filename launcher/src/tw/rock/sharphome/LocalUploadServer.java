package tw.rock.sharphome;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Handler;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * On-demand LAN HTTP upload server for transferring personal photos and local MP3/audio tracks
 * from a phone/computer directly to the TV (SD card preferred, internal storage fallback) via QR code.
 *
 * Security & resource safeguards:
 *  - Starts ONLY when the user opens the QR Upload modal; stops immediately on close / onPause / onDestroy.
 *  - Binds exclusively to the single detected LAN IPv4 address (never 0.0.0.0).
 *  - Requires a fresh per-session 6-digit random PIN (checked in constant time) and shuts down the
 *    server immediately after 5 consecutive failed PIN attempts (HTTP 429 lockout).
 *  - Streams uploads directly to disk with an 8 KB buffer (zero OOM on 1.31 GB RAM TV).
 *  - Enforces extension allowlist, filename sanitization, 30 MB per-file cap, and 20 MB free-space reserve.
 *  - Delete endpoint strictly permits deleting ONLY files recorded as uploaded by this QR upload server
 *    (pre-existing camera/SD/internal files are read-only and return 403).
 */
public class LocalUploadServer {
    private static final String TAG = "SharpHome";
    private static final int DEFAULT_PORT = 8765;
    private static final int MAX_PORT_TRIES = 10;
    private static final int MAX_AUTH_FAILURES = 5;
    private static final long MAX_UPLOAD_BYTES = 30L * 1024L * 1024L; // 30 MB per file
    private static final long MIN_FREE_RESERVE_BYTES = 20L * 1024L * 1024L; // Keep 20 MB free
    private static final int SOCKET_TIMEOUT_MS = 30000;
    private static final String UPLOAD_MANIFEST_NAME = "qr_uploaded_files.txt";

    public interface UploadListener {
        void onMediaChanged(String action, String filename, int photoCount, int trackCount);
        void onServerLockedOut();
    }

    private final Context context;
    private final LocalMediaRepository mediaRepo;
    private final Handler uiHandler;
    private final UploadListener listener;
    private final SecureRandom secureRandom = new SecureRandom();
    private final AtomicInteger failedAuthCount = new AtomicInteger(0);
    private final Object manifestLock = new Object();
    private final Set<String> uploadedCanonicalPaths = new HashSet<>();

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ExecutorService clientPool;

    private volatile boolean running = false;
    private volatile String activeIp = "";
    private volatile int activePort = 0;
    private volatile String activeToken = "";
    private volatile String cachedQrSvg = "";

    public LocalUploadServer(
            Context context,
            LocalMediaRepository mediaRepo,
            Handler uiHandler,
            UploadListener listener) {
        this.context = context.getApplicationContext();
        this.mediaRepo = mediaRepo;
        this.uiHandler = uiHandler;
        this.listener = listener;
        loadUploadedManifest();
    }

    public synchronized String startServer() {
        if (running && serverSocket != null && !serverSocket.isClosed()) {
            return buildStatusJson(null);
        }
        String ip = findLanIpv4Address();
        if (ip == null || ip.isEmpty()) {
            return buildStatusJson("NO_NETWORK");
        }

        InetAddress bindAddr;
        try {
            bindAddr = InetAddress.getByName(ip);
        } catch (Exception e) {
            return buildStatusJson("NO_NETWORK");
        }

        ServerSocket bound = null;
        int chosenPort = 0;
        for (int p = DEFAULT_PORT; p < DEFAULT_PORT + MAX_PORT_TRIES; p++) {
            try {
                ServerSocket ss = new ServerSocket(p, 16, bindAddr);
                ss.setReuseAddress(true);
                bound = ss;
                chosenPort = p;
                break;
            } catch (IOException ignored) {}
        }
        if (bound == null) {
            return buildStatusJson("PORT_BUSY");
        }

        String token = String.format(Locale.US, "%06d", secureRandom.nextInt(1000000));
        String url = "http://" + ip + ":" + chosenPort + "/?t=" + token;
        String qrSvg;
        try {
            qrSvg = QrCodeGenerator.toSvg(url);
        } catch (Exception e) {
            Log.e(TAG, "QR generation failed for " + url, e);
            try { bound.close(); } catch (IOException ignored) {}
            return buildStatusJson("QR_ERROR");
        }

        serverSocket = bound;
        activeIp = ip;
        activePort = chosenPort;
        activeToken = token;
        cachedQrSvg = qrSvg;
        failedAuthCount.set(0);
        running = true;
        clientPool = Executors.newFixedThreadPool(4);

        final ServerSocket ssRef = bound;
        acceptThread = new Thread(new Runnable() {
            @Override
            public void run() {
                Log.i(TAG, "LocalUploadServer started on http://" + activeIp + ":" + activePort + "/");
                while (running && !ssRef.isClosed()) {
                    try {
                        final Socket sock = ssRef.accept();
                        ExecutorService pool = clientPool;
                        if (pool != null && !pool.isShutdown()) {
                            pool.execute(new Runnable() {
                                @Override
                                public void run() {
                                    handleClient(sock);
                                }
                            });
                        } else {
                            try { sock.close(); } catch (IOException ignored) {}
                        }
                    } catch (IOException e) {
                        if (running) {
                            Log.w(TAG, "LocalUploadServer accept interrupted: " + e.getMessage());
                        }
                        break;
                    }
                }
            }
        }, "SharpHomeUploadAccept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        return buildStatusJson(null);
    }

    public synchronized void stopServer() {
        boolean wasRunning = running;
        running = false;
        activeToken = "";
        cachedQrSvg = "";
        if (serverSocket != null) {
            try { serverSocket.close(); } catch (IOException ignored) {}
            serverSocket = null;
        }
        if (clientPool != null) {
            clientPool.shutdownNow();
            clientPool = null;
        }
        acceptThread = null;
        if (wasRunning) {
            Log.i(TAG, "LocalUploadServer stopped");
        }
    }

    public boolean isRunning() {
        return running;
    }

    public String getStatusJson() {
        return buildStatusJson(running ? null : "STOPPED");
    }

    private String buildStatusJson(String errorCode) {
        JSONObject o = new JSONObject();
        try {
            o.put("running", running);
            if (errorCode != null) o.put("error", errorCode);
            o.put("ip", activeIp);
            o.put("port", activePort);
            o.put("token", activeToken);
            String url = running ? ("http://" + activeIp + ":" + activePort + "/?t=" + activeToken) : "";
            String baseUrl = running ? ("http://" + activeIp + ":" + activePort) : "";
            o.put("url", url);
            o.put("baseUrl", baseUrl);
            o.put("qrSvg", running ? cachedQrSvg : "");

            File photoDir = mediaRepo.resolveWritableMediaDir(true);
            boolean isSd = mediaRepo.isPortableSdDir(photoDir);
            long freeMb = (photoDir != null) ? (photoDir.getUsableSpace() / (1024L * 1024L)) : 0L;
            o.put("storageType", isSd ? "sd" : "internal");
            o.put("freeMb", freeMb);
            o.put("photos", mediaRepo.scanLocalPhotos().size());
            o.put("tracks", mediaRepo.scanLocalAudio().size());
        } catch (Exception ignored) {}
        return o.toString();
    }

    private void handleClient(Socket sock) {
        try {
            sock.setSoTimeout(SOCKET_TIMEOUT_MS);
            BufferedInputStream in = new BufferedInputStream(sock.getInputStream(), 8192);
            BufferedOutputStream out = new BufferedOutputStream(sock.getOutputStream(), 8192);

            String requestLine = readLineAscii(in, 4096);
            if (requestLine == null || requestLine.isEmpty()) return;

            String[] reqParts = requestLine.split(" ");
            if (reqParts.length < 2) {
                sendText(out, 400, "Bad Request", "text/plain", "Bad Request");
                return;
            }
            String method = reqParts[0].toUpperCase(Locale.US);
            String rawTarget = reqParts[1];

            // Parse headers
            Map<String, String> headers = new HashMap<>();
            String hLine;
            int headerCount = 0;
            while ((hLine = readLineAscii(in, 4096)) != null && !hLine.isEmpty()) {
                if (++headerCount > 64) break;
                int colon = hLine.indexOf(':');
                if (colon > 0) {
                    String k = hLine.substring(0, colon).trim().toLowerCase(Locale.US);
                    String v = hLine.substring(colon + 1).trim();
                    headers.put(k, v);
                }
            }

            // Parse path & query params
            String path = rawTarget;
            String queryStr = "";
            int qPos = rawTarget.indexOf('?');
            if (qPos >= 0) {
                path = rawTarget.substring(0, qPos);
                queryStr = rawTarget.substring(qPos + 1);
            }
            Map<String, String> query = parseQueryParams(queryStr);

            if ("GET".equals(method) && ("/".equals(path) || "/index.html".equals(path))) {
                sendText(out, 200, "OK", "text/html; charset=utf-8", buildUploadPageHtml());
                return;
            }

            if ("GET".equals(method) && "/api/info".equals(path)) {
                if (!checkAuthOrLockout(query, headers, out)) return;
                sendJson(out, 200, "OK", buildApiInfoJson());
                return;
            }

            if ("POST".equals(method) && "/api/upload".equals(path)) {
                if (!checkAuthOrLockout(query, headers, out)) return;
                handleUploadPost(in, out, query, headers);
                return;
            }

            if ("POST".equals(method) && "/api/delete".equals(path)) {
                if (!checkAuthOrLockout(query, headers, out)) return;
                handleDeletePost(out, query);
                return;
            }

            sendText(out, 404, "Not Found", "text/plain", "Not Found");
        } catch (Exception e) {
            Log.w(TAG, "LocalUploadServer client error: " + e.getMessage());
        } finally {
            try { sock.close(); } catch (IOException ignored) {}
        }
    }

    private boolean checkAuthOrLockout(Map<String, String> query, Map<String, String> headers, OutputStream out) throws IOException {
        if (verifyToken(query, headers)) {
            failedAuthCount.set(0);
            return true;
        }
        int fails = failedAuthCount.incrementAndGet();
        try { Thread.sleep(250); } catch (InterruptedException ignored) {}
        if (SharpHomeLogic.shouldLockOutUploadServer(fails, MAX_AUTH_FAILURES)) {
            Log.w(TAG, "LocalUploadServer: " + fails + " consecutive failed PIN attempts -> shutting down server");
            sendJson(out, 429, "Too Many Requests", "{\"error\":\"AUTH_LOCKED\"}");
            stopServer();
            if (listener != null) {
                uiHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.onServerLockedOut();
                    }
                });
            }
            return false;
        }
        int remaining = Math.max(0, MAX_AUTH_FAILURES - fails);
        sendJson(out, 403, "Forbidden", "{\"error\":\"INVALID_TOKEN\",\"remaining\":" + remaining + "}");
        return false;
    }

    private boolean verifyToken(Map<String, String> query, Map<String, String> headers) {
        String cur = activeToken;
        if (cur == null || cur.isEmpty()) return false;
        String supplied = query.get("t");
        if (supplied == null || supplied.isEmpty()) {
            supplied = headers.get("x-upload-token");
        }
        return SharpHomeLogic.constantTimeEquals(cur, supplied);
    }

    private void handleUploadPost(
            InputStream in,
            OutputStream out,
            Map<String, String> query,
            Map<String, String> headers) throws IOException {

        String rawName = query.get("name");
        String safeName = SharpHomeLogic.sanitizeUploadFilename(rawName);
        boolean isPhoto = SharpHomeLogic.isSupportedPhotoFilename(safeName);
        boolean isAudio = SharpHomeLogic.isSupportedAudioFilename(safeName);
        if (!isPhoto && !isAudio) {
            sendJson(out, 400, "Bad Request", "{\"error\":\"UNSUPPORTED_TYPE\"}");
            return;
        }

        long contentLength = -1L;
        String cl = headers.get("content-length");
        if (cl != null) {
            try { contentLength = Long.parseLong(cl.trim()); } catch (NumberFormatException ignored) {}
        }
        if (contentLength <= 0L) {
            sendJson(out, 411, "Length Required", "{\"error\":\"INVALID_LENGTH\"}");
            return;
        }
        if (contentLength > MAX_UPLOAD_BYTES) {
            sendJson(out, 413, "Payload Too Large", "{\"error\":\"FILE_TOO_LARGE\",\"maxMb\":30}");
            return;
        }

        File targetDir = mediaRepo.resolveWritableMediaDir(isPhoto);
        if (targetDir == null) {
            sendJson(out, 500, "Internal Server Error", "{\"error\":\"STORAGE_UNAVAILABLE\"}");
            return;
        }
        long usable = targetDir.getUsableSpace();
        if (usable < contentLength + MIN_FREE_RESERVE_BYTES) {
            sendJson(out, 507, "Insufficient Storage", "{\"error\":\"LOW_STORAGE\",\"freeMb\":" + (usable / (1024L * 1024L)) + "}");
            return;
        }

        // Honor Expect: 100-continue before reading request body
        String expect = headers.get("expect");
        if (expect != null && expect.toLowerCase(Locale.US).contains("100-continue")) {
            out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }

        File destFile = allocateUniqueFile(targetDir, safeName);
        File tmpFile = new File(targetDir, "." + destFile.getName() + ".upload.tmp");

        long remaining = contentLength;
        byte[] buf = new byte[8192];
        boolean success = false;
        try (FileOutputStream fos = new FileOutputStream(tmpFile)) {
            while (remaining > 0L) {
                int toRead = (int) Math.min(buf.length, remaining);
                int n = in.read(buf, 0, toRead);
                if (n < 0) {
                    throw new IOException("Unexpected EOF during upload (" + remaining + " bytes missing)");
                }
                fos.write(buf, 0, n);
                remaining -= n;
            }
            fos.flush();
            success = true;
        } catch (IOException e) {
            tmpFile.delete();
            sendJson(out, 400, "Bad Request", "{\"error\":\"INCOMPLETE_UPLOAD\"}");
            return;
        }

        if (!success || !tmpFile.renameTo(destFile)) {
            tmpFile.delete();
            sendJson(out, 500, "Internal Server Error", "{\"error\":\"SAVE_FAILED\"}");
            return;
        }

        Log.i(TAG, "LocalUploadServer saved " + destFile.getAbsolutePath() + " (" + contentLength + " bytes)");
        recordTrackedUpload(destFile);
        if (isPhoto) {
            mediaRepo.clearPhotoQueue();
        }
        try {
            MediaScannerConnection.scanFile(context, new String[] { destFile.getAbsolutePath() }, null, null);
        } catch (Exception ignored) {}

        notifyMediaChanged("upload", destFile.getName());

        JSONObject resp = new JSONObject();
        try {
            resp.put("ok", true);
            resp.put("name", destFile.getName());
            resp.put("size", contentLength);
            resp.put("type", isPhoto ? "photo" : "audio");
            resp.put("storage", mediaRepo.isPortableSdDir(targetDir) ? "sd" : "internal");
        } catch (Exception ignored) {}
        sendJson(out, 200, "OK", resp.toString());
    }

    private void handleDeletePost(OutputStream out, Map<String, String> query) throws IOException {
        String type = query.get("type");
        String safeName = SharpHomeLogic.sanitizeUploadFilename(query.get("name"));
        if (safeName.isEmpty() || (!"photo".equals(type) && !"audio".equals(type))) {
            sendJson(out, 400, "Bad Request", "{\"error\":\"BAD_PARAMS\"}");
            return;
        }

        boolean isPhoto = "photo".equals(type);
        List<File> list = isPhoto ? mediaRepo.scanLocalPhotos() : mediaRepo.scanLocalAudio();
        File matched = null;
        for (File f : list) {
            if (f.getName().equals(safeName)) {
                matched = f;
                break;
            }
        }
        if (matched == null) {
            sendJson(out, 404, "Not Found", "{\"error\":\"FILE_NOT_FOUND\"}");
            return;
        }
        if (!isTrackedUpload(matched)) {
            Log.w(TAG, "LocalUploadServer blocked delete of non-QR-uploaded file: " + matched.getAbsolutePath());
            sendJson(out, 403, "Forbidden", "{\"error\":\"DELETE_PROTECTED_FILE\"}");
            return;
        }
        if (!matched.delete()) {
            sendJson(out, 403, "Forbidden", "{\"error\":\"DELETE_DENIED\"}");
            return;
        }
        removeTrackedUpload(matched);
        if (isPhoto) {
            mediaRepo.clearPhotoQueue();
        }
        Log.i(TAG, "LocalUploadServer deleted " + matched.getAbsolutePath());
        notifyMediaChanged("delete", matched.getName());
        sendJson(out, 200, "OK", "{\"ok\":true}");
    }

    private void loadUploadedManifest() {
        File mf = new File(context.getFilesDir(), UPLOAD_MANIFEST_NAME);
        if (!mf.exists() || !mf.isFile()) return;
        synchronized (manifestLock) {
            uploadedCanonicalPaths.clear();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(mf), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty()) {
                        uploadedCanonicalPaths.add(trimmed);
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "loadUploadedManifest warning: " + e.getMessage());
            }
        }
    }

    private void saveUploadedManifestLocked() {
        File mf = new File(context.getFilesDir(), UPLOAD_MANIFEST_NAME);
        File tmp = new File(context.getFilesDir(), UPLOAD_MANIFEST_NAME + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            StringBuilder sb = new StringBuilder();
            for (String p : uploadedCanonicalPaths) {
                sb.append(p).append('\n');
            }
            fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Exception e) {
            tmp.delete();
            return;
        }
        if (mf.exists()) mf.delete();
        tmp.renameTo(mf);
    }

    private String safeCanonicalPath(File f) {
        if (f == null) return "";
        try {
            return f.getCanonicalPath();
        } catch (Exception e) {
            return f.getAbsolutePath();
        }
    }

    private void recordTrackedUpload(File f) {
        String cp = safeCanonicalPath(f);
        if (cp.isEmpty()) return;
        synchronized (manifestLock) {
            uploadedCanonicalPaths.add(cp);
            saveUploadedManifestLocked();
        }
    }

    private void removeTrackedUpload(File f) {
        String cp = safeCanonicalPath(f);
        if (cp.isEmpty()) return;
        synchronized (manifestLock) {
            if (uploadedCanonicalPaths.remove(cp)) {
                saveUploadedManifestLocked();
            }
        }
    }

    private boolean isTrackedUpload(File f) {
        String cp = safeCanonicalPath(f);
        synchronized (manifestLock) {
            return SharpHomeLogic.isPathAllowedForQrDelete(cp, uploadedCanonicalPaths);
        }
    }

    private void notifyMediaChanged(final String action, final String filename) {
        final int photos = mediaRepo.scanLocalPhotos().size();
        final int tracks = mediaRepo.scanLocalAudio().size();
        if (listener != null) {
            uiHandler.post(new Runnable() {
                @Override
                public void run() {
                    listener.onMediaChanged(action, filename, photos, tracks);
                }
            });
        }
    }

    private String buildApiInfoJson() {
        JSONObject root = new JSONObject();
        try {
            File photoDir = mediaRepo.resolveWritableMediaDir(true);
            boolean isSd = mediaRepo.isPortableSdDir(photoDir);
            long freeMb = (photoDir != null) ? (photoDir.getUsableSpace() / (1024L * 1024L)) : 0L;
            root.put("storage", isSd ? "sd" : "internal");
            root.put("freeMb", freeMb);
            root.put("maxUploadMb", MAX_UPLOAD_BYTES / (1024L * 1024L));

            JSONArray photosArr = new JSONArray();
            for (File f : mediaRepo.scanLocalPhotos()) {
                JSONObject item = new JSONObject();
                item.put("name", f.getName());
                item.put("size", f.length());
                item.put("deletable", isTrackedUpload(f) && f.canWrite());
                photosArr.put(item);
            }
            JSONArray tracksArr = new JSONArray();
            for (File f : mediaRepo.scanLocalAudio()) {
                JSONObject item = new JSONObject();
                item.put("name", f.getName());
                item.put("size", f.length());
                item.put("deletable", isTrackedUpload(f) && f.canWrite());
                tracksArr.put(item);
            }
            root.put("photos", photosArr);
            root.put("tracks", tracksArr);
        } catch (Exception ignored) {}
        return root.toString();
    }

    private File allocateUniqueFile(File dir, String filename) {
        File cand = new File(dir, filename);
        if (!cand.exists()) return cand;
        int dot = filename.lastIndexOf('.');
        String base = dot > 0 ? filename.substring(0, dot) : filename;
        String ext = dot > 0 ? filename.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            File next = new File(dir, base + "_" + i + ext);
            if (!next.exists()) return next;
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    private String findLanIpv4Address() {
        String ethIp = null;
        String wlanIp = null;
        String otherIp = null;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            if (ifaces == null) return null;
            for (NetworkInterface nif : Collections.list(ifaces)) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                String name = nif.getName() != null ? nif.getName().toLowerCase(Locale.US) : "";
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress() && !addr.isLinkLocalAddress()) {
                        String host = addr.getHostAddress();
                        if (host == null || host.isEmpty()) continue;
                        if (name.startsWith("eth")) ethIp = host;
                        else if (name.startsWith("wlan")) wlanIp = host;
                        else if (otherIp == null) otherIp = host;
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "findLanIpv4Address error", e);
        }
        if (ethIp != null) return ethIp;
        if (wlanIp != null) return wlanIp;
        return otherIp;
    }

    private static String readLineAscii(InputStream in, int maxLen) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') {
                baos.write(b);
                if (baos.size() >= maxLen) break;
            }
        }
        if (b == -1 && baos.size() == 0) return null;
        return new String(baos.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static Map<String, String> parseQueryParams(String qs) {
        Map<String, String> map = new HashMap<>();
        if (qs == null || qs.isEmpty()) return map;
        for (String pair : qs.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            try {
                if (eq > 0) {
                    String k = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                    String v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                    map.put(k, v);
                } else {
                    map.put(URLDecoder.decode(pair, "UTF-8"), "");
                }
            } catch (Exception ignored) {}
        }
        return map;
    }

    private static void sendText(OutputStream out, int code, String reason, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String hdr = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(hdr.getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    private static void sendJson(OutputStream out, int code, String reason, String json) throws IOException {
        sendText(out, code, reason, "application/json; charset=utf-8", json);
    }

    private static String buildUploadPageHtml() {
        return "<!DOCTYPE html><html lang=\"zh-Hant\"><head>"
                + "<meta charset=\"UTF-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=1\">"
                + "<title>Sharp Home Upload</title>"
                + "<style>"
                + "*{box-sizing:border-box;margin:0;padding:0;font-family:-apple-system,BlinkMacSystemFont,'Noto Sans TC','Segoe UI',sans-serif}"
                + "body{background:#0b1322;color:#f1f5f9;min-height:100vh;padding:18px 14px 40px}"
                + ".wrap{max-width:520px;margin:0 auto;display:flex;flex-direction:column;gap:14px}"
                + ".card{background:#121f36;border:1px solid rgba(255,255,255,.12);border-radius:16px;padding:16px}"
                + "h1{font-size:20px;font-weight:700;display:flex;justify-content:space-between;align-items:center}"
                + ".badge{font-size:11px;font-weight:600;background:rgba(16,185,129,.2);color:#6ee7b7;padding:4px 9px;border-radius:999px}"
                + ".sub{font-size:12.5px;color:#94a3b8;margin-top:6px}"
                + ".btn-row{display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-top:12px}"
                + ".btn{display:flex;flex-direction:column;align-items:center;justify-content:center;gap:6px;padding:16px 10px;border-radius:12px;border:1px solid rgba(255,255,255,.15);background:rgba(59,130,246,.22);color:#fff;font-size:14px;font-weight:700;cursor:pointer;text-align:center}"
                + ".btn.music{background:rgba(6,182,212,.22)}"
                + ".btn small{font-size:11px;font-weight:400;color:#cbd5e1}"
                + "input[type=file]{display:none}"
                + ".prog-box{margin-top:12px;display:none;flex-direction:column;gap:6px}"
                + ".prog-bar{height:8px;border-radius:999px;background:rgba(255,255,255,.12);overflow:hidden}"
                + ".prog-fill{height:100%;width:0%;background:#10b981;transition:width .15s}"
                + ".status{font-size:12.5px;color:#93c5fd}"
                + ".sec-title{font-size:13.5px;font-weight:700;color:#e2e8f0;margin-bottom:8px;display:flex;justify-content:space-between}"
                + ".file-list{display:flex;flex-direction:column;gap:6px}"
                + ".file-item{display:flex;align-items:center;justify-content:space-between;gap:8px;background:rgba(255,255,255,.05);padding:9px 11px;border-radius:10px;font-size:13px}"
                + ".file-name{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;flex:1}"
                + ".file-size{font-size:11px;color:#94a3b8;flex-shrink:0}"
                + ".del-btn{background:rgba(239,68,68,.22);color:#fca5a5;border:1px solid rgba(239,68,68,.35);border-radius:7px;padding:4px 9px;font-size:11.5px;font-weight:600;cursor:pointer}"
                + ".pin-box{display:flex;gap:8px;margin-top:12px}"
                + ".pin-in{flex:1;padding:11px 12px;border-radius:10px;border:1px solid rgba(255,255,255,.2);background:#08101e;color:#fff;font-size:18px;letter-spacing:4px;text-align:center}"
                + ".pin-go{padding:0 18px;border-radius:10px;border:0;background:#10b981;color:#fff;font-weight:700;font-size:14px;cursor:pointer}"
                + ".empty{font-size:12.5px;color:#64748b;padding:6px 2px}"
                + "</style></head><body><div class=\"wrap\">"
                + "<div class=\"card\">"
                + "<h1><span>📺 Sharp Home</span><span class=\"badge\" id=\"storeBadge\">...</span></h1>"
                + "<div class=\"sub\" id=\"subtitle\"></div>"
                + "<div id=\"pinWrap\" style=\"display:none\">"
                + "<div class=\"sub\" id=\"pinHint\" style=\"margin-top:10px;color:#fbbf24\"></div>"
                + "<div class=\"pin-box\"><input id=\"pinInput\" class=\"pin-in\" maxlength=\"6\" inputmode=\"numeric\" placeholder=\"000000\"><button id=\"pinBtn\" class=\"pin-go\">OK</button></div>"
                + "</div>"
                + "<div id=\"uploadWrap\" style=\"display:none\">"
                + "<div class=\"btn-row\">"
                + "<label class=\"btn\" for=\"photoInput\"><span id=\"btnPhotoLbl\"></span><small>JPG / PNG / WEBP</small></label>"
                + "<label class=\"btn music\" for=\"audioInput\"><span id=\"btnAudioLbl\"></span><small>MP3 / M4A / FLAC / WAV</small></label>"
                + "</div>"
                + "<input id=\"photoInput\" type=\"file\" multiple accept=\"image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp\">"
                + "<input id=\"audioInput\" type=\"file\" multiple accept=\"audio/*,.mp3,.m4a,.flac,.ogg,.wav\">"
                + "<div class=\"prog-box\" id=\"progBox\">"
                + "<div class=\"status\" id=\"progText\"></div>"
                + "<div class=\"prog-bar\"><div class=\"prog-fill\" id=\"progFill\"></div></div>"
                + "</div>"
                + "</div></div>"
                + "<div class=\"card\" id=\"photosCard\" style=\"display:none\"><div class=\"sec-title\"><span id=\"pTitle\"></span><span id=\"pCount\"></span></div><div class=\"file-list\" id=\"photoList\"></div></div>"
                + "<div class=\"card\" id=\"tracksCard\" style=\"display:none\"><div class=\"sec-title\"><span id=\"tTitle\"></span><span id=\"tCount\"></span></div><div class=\"file-list\" id=\"trackList\"></div></div>"
                + "</div>"
                + "<script>"
                + "var zh=(navigator.language||'').toLowerCase().indexOf('zh')===0;"
                + "var T=zh?{"
                + "sub:'透過區網直接傳送個人相片與 MP3 到電視電子相框（單檔上限 30 MB）',"
                + "pin:'請輸入電視螢幕上顯示的 6 位數安全碼：',"
                + "photoBtn:'📷 上傳相片',audioBtn:'🎵 上傳 MP3 音樂',"
                + "pTitle:'📷 電視上的個人相片',tTitle:'🎵 電視上的本地音樂',"
                + "sd:'SD 卡・可用 ',internal:'內建儲存・可用 ',"
                + "del:'刪除',confirmDel:'確定要從電視刪除這個檔案嗎？\\n',"
                + "empty:'尚無檔案',uploading:'上傳中 ',done:'✅ 全部上傳完成！',"
                + "badPin:'❌ 安全碼錯誤，請核對電視畫面。',lockedPin:'🔒 安全碼連續錯誤 5 次，電視端傳輸服務已自動關閉。',err:'❌ 上傳失敗：'"
                + "}:{"
                + "sub:'Upload personal photos & MP3 tracks directly to Sharp Home Photo Frame (max 30 MB/file)',"
                + "pin:'Enter the 6-digit security PIN shown on your TV screen:',"
                + "photoBtn:'📷 Upload Photos',audioBtn:'🎵 Upload MP3 Music',"
                + "pTitle:'📷 Personal Photos on TV',tTitle:'🎵 Local Music on TV',"
                + "sd:'SD Card · Free ',internal:'TV Storage · Free ',"
                + "del:'Delete',confirmDel:'Delete this file from TV?\\n',"
                + "empty:'No files yet',uploading:'Uploading ',done:'✅ All files uploaded!',"
                + "badPin:'❌ Invalid PIN. Check your TV screen.',lockedPin:'🔒 5 failed PIN attempts. Server stopped on TV.',err:'❌ Upload failed: '"
                + "};"
                + "document.getElementById('subtitle').textContent=T.sub;"
                + "document.getElementById('pinHint').textContent=T.pin;"
                + "document.getElementById('btnPhotoLbl').textContent=T.photoBtn;"
                + "document.getElementById('btnAudioLbl').textContent=T.audioBtn;"
                + "document.getElementById('pTitle').textContent=T.pTitle;"
                + "document.getElementById('tTitle').textContent=T.tTitle;"
                + "var params=new URLSearchParams(location.search);"
                + "var token=params.get('t')||sessionStorage.getItem('sh_token')||'';"
                + "function fmtSize(b){if(b>=1048576)return (b/1048576).toFixed(1)+' MB';return Math.max(1,Math.round(b/1024))+' KB';}"
                + "function showPin(msg){document.getElementById('pinWrap').style.display='block';document.getElementById('uploadWrap').style.display='none';document.getElementById('photosCard').style.display='none';document.getElementById('tracksCard').style.display='none';if(msg)document.getElementById('pinHint').textContent=msg;}"
                + "function renderList(elId,items,type){var el=document.getElementById(elId);el.innerHTML='';if(!items||!items.length){var d=document.createElement('div');d.className='empty';d.textContent=T.empty;el.appendChild(d);return;}"
                + "items.forEach(function(it){var row=document.createElement('div');row.className='file-item';"
                + "var nm=document.createElement('div');nm.className='file-name';nm.textContent=it.name;row.appendChild(nm);"
                + "var sz=document.createElement('div');sz.className='file-size';sz.textContent=fmtSize(it.size);row.appendChild(sz);"
                + "if(it.deletable){var b=document.createElement('button');b.className='del-btn';b.textContent=T.del;b.onclick=function(){if(!confirm(T.confirmDel+it.name))return;fetch('/api/delete?t='+encodeURIComponent(token)+'&type='+type+'&name='+encodeURIComponent(it.name),{method:'POST'}).then(loadInfo);};row.appendChild(b);}"
                + "el.appendChild(row);});}"
                + "function loadInfo(){if(!token){showPin();return;}"
                + "fetch('/api/info?t='+encodeURIComponent(token)).then(function(r){if(r.status===429){token='';sessionStorage.removeItem('sh_token');showPin(T.lockedPin);throw 'LOCKED';}if(r.status===403){token='';sessionStorage.removeItem('sh_token');showPin(T.badPin);throw 'AUTH';}return r.json();}).then(function(d){"
                + "sessionStorage.setItem('sh_token',token);"
                + "document.getElementById('pinWrap').style.display='none';document.getElementById('uploadWrap').style.display='block';"
                + "document.getElementById('photosCard').style.display='block';document.getElementById('tracksCard').style.display='block';"
                + "document.getElementById('storeBadge').textContent=(d.storage==='sd'?T.sd:T.internal)+d.freeMb+' MB';"
                + "document.getElementById('pCount').textContent=d.photos.length;document.getElementById('tCount').textContent=d.tracks.length;"
                + "renderList('photoList',d.photos,'photo');renderList('trackList',d.tracks,'audio');"
                + "}).catch(function(){});}"
                + "function uploadQueue(files){if(!files||!files.length)return;var arr=Array.prototype.slice.call(files);var box=document.getElementById('progBox');var txt=document.getElementById('progText');var fill=document.getElementById('progFill');box.style.display='flex';"
                + "var idx=0;function next(){if(idx>=arr.length){fill.style.width='100%';txt.textContent=T.done;loadInfo();return;}"
                + "var f=arr[idx];var xhr=new XMLHttpRequest();xhr.open('POST','/api/upload?t='+encodeURIComponent(token)+'&name='+encodeURIComponent(f.name),true);"
                + "xhr.upload.onprogress=function(e){if(e.lengthComputable){var p=Math.round((e.loaded/e.total)*100);fill.style.width=p+'%';txt.textContent=T.uploading+'('+(idx+1)+'/'+arr.length+') '+f.name+' · '+p+'%';}};"
                + "xhr.onload=function(){if(xhr.status===200){idx++;next();}else{txt.textContent=T.err+f.name+' (HTTP '+xhr.status+')';loadInfo();}};"
                + "xhr.onerror=function(){txt.textContent=T.err+f.name;};xhr.send(f);}next();}"
                + "document.getElementById('photoInput').onchange=function(e){uploadQueue(e.target.files);e.target.value='';};"
                + "document.getElementById('audioInput').onchange=function(e){uploadQueue(e.target.files);e.target.value='';};"
                + "document.getElementById('pinBtn').onclick=function(){token=document.getElementById('pinInput').value.trim();loadInfo();};"
                + "loadInfo();"
                + "</script></body></html>";
    }
}

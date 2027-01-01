package tw.rock.sharphome;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

public class MainActivity extends Activity {
    private static final String TAG = "SharpHome";
    private static final String LOCAL_BG_HOST = "local.sharphome";
    private static final int MAX_CACHED_BGS = 10;
    private static final String WEATHER_URL =
            "https://api.open-meteo.com/v1/forecast?latitude=22.6273&longitude=120.3014"
            + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m"
            + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
            + "&timezone=Asia%2FTaipei&forecast_days=7";

    private WebView webView;
    private SSLSocketFactory customSocketFactory;
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final LinkedList<String> recentWallIds = new LinkedList<>();
    private final Map<String, LinkedList<String[]>> queryPools = new HashMap<>();
    private static final int MAX_RECENT_IDS = 200;
    private static final String PREFS_NAME = "sharphome_prefs";
    private static final String KEY_RECENT_IDS = "recent_wall_ids";

    private MediaSessionManager mediaSessionManager;
    private MediaSessionManager.OnActiveSessionsChangedListener sessionsListener;
    private MediaController activeMediaController;
    private MediaController.Callback mediaCallback;
    private volatile String activeMediaPkg = "";
    private volatile boolean activeMediaPlaying = false;
    private volatile String lastMediaArtKey = "";
    private volatile long mediaArtVersion = 0L;
    private volatile String cachedNowPlayingJson = "{\"active\":false}";
    private volatile long lastAutoResumeTryMs = 0L;
    private volatile boolean inPhotoFrameMode = false;
    private volatile boolean returningToPhotoFrame = false;
    private AudioManager audioManager;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private boolean mediaPushScheduled = false;
    private final Runnable mediaPushRunnable = new Runnable() {
        @Override
        public void run() {
            mediaPushScheduled = false;
            pushMediaStateToWebNow();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        loadRecentWallIds();
        initCustomSsl();

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#080d18"));
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUseWideViewPort(false);
        s.setLoadWithOverviewMode(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri != null && LOCAL_BG_HOST.equals(uri.getHost())) {
                    return serveLocalBg(uri.getLastPathSegment());
                }
                return super.shouldInterceptRequest(view, request);
            }
        });
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new TvBridge(), "TvBridge");

        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");
        restoreSystemScreenTimeout();
        initMediaMonitor();
    }

    private WebResourceResponse serveLocalBg(String filename) {
        if (filename == null || !filename.matches("[a-zA-Z0-9_\\-]+\\.jpg")) {
            return null;
        }
        try {
            File f = new File(getCacheDir(), filename);
            if (f.exists() && f.length() > 512) {
                return new WebResourceResponse("image/jpeg", null, new FileInputStream(f));
            }
        } catch (Exception e) {
            Log.e(TAG, "serveLocalBg error: " + filename, e);
        }
        return null;
    }

    private void initCustomSsl() {
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);

            String[] certAssets = new String[] { "isrgrootx1.pem", "globalsign_r4.der", "gts_roots.pem" };
            int idx = 0;
            for (String assetName : certAssets) {
                try (InputStream is = getAssets().open(assetName)) {
                    for (Certificate ca : cf.generateCertificates(is)) {
                        ks.setCertificateEntry("ca_" + (idx++), ca);
                    }
                } catch (Exception ex) {
                    Log.w(TAG, "Could not load cert asset: " + assetName, ex);
                }
            }
            Log.i(TAG, "Loaded trusted CA count=" + idx);

            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext ctx = SSLContext.getInstance("TLSv1.2");
            ctx.init(null, tmf.getTrustManagers(), null);
            customSocketFactory = ctx.getSocketFactory();
        } catch (Exception e) {
            Log.e(TAG, "initCustomSsl failed", e);
        }
    }

    private String httpGetString(String urlStr) throws Exception {
        String currentUrl = urlStr;
        for (int redirect = 0; redirect < 4; redirect++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(currentUrl);
                conn = (HttpURLConnection) url.openConnection();
                if (conn instanceof HttpsURLConnection && customSocketFactory != null) {
                    ((HttpsURLConnection) conn).setSSLSocketFactory(customSocketFactory);
                }
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 6.0.1; SharpTV) SharpHome/1.6");
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.isEmpty()) throw new Exception("Empty redirect");
                    currentUrl = new URL(url, loc).toString();
                    continue;
                }
                if (code != 200) throw new Exception("HTTP " + code);
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                try (InputStream is = conn.getInputStream()) {
                    while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
                }
                return baos.toString("UTF-8");
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw new Exception("Too many redirects");
    }

    private boolean downloadAndNormalizeImage(String imageUrl, File target) {
        if (target.exists() && target.length() > 10240) {
            target.setLastModified(System.currentTimeMillis());
            return true;
        }
        String currentUrl = imageUrl;
        File rawTmp = new File(getCacheDir(), target.getName() + ".raw");
        for (int redirect = 0; redirect < 4; redirect++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(currentUrl);
                conn = (HttpURLConnection) url.openConnection();
                if (conn instanceof HttpsURLConnection && customSocketFactory != null) {
                    ((HttpsURLConnection) conn).setSSLSocketFactory(customSocketFactory);
                }
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 6.0.1; SharpTV) SharpHome/1.6");
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.isEmpty()) return false;
                    currentUrl = new URL(url, loc).toString();
                    continue;
                }
                if (code != 200) {
                    Log.w(TAG, "Image HTTP " + code + " for " + currentUrl);
                    return false;
                }
                try (InputStream is = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(rawTmp)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                    }
                    fos.flush();
                }
                if (rawTmp.length() <= 10240) {
                    rawTmp.delete();
                    return false;
                }
                boolean ok = normalizeTo1080pJpeg(rawTmp, target);
                rawTmp.delete();
                if (ok) pruneBgCache();
                return ok;
            } catch (Exception e) {
                Log.e(TAG, "downloadAndNormalizeImage error: " + currentUrl, e);
                rawTmp.delete();
                return false;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        rawTmp.delete();
        return false;
    }

    // Ensures downloaded wallpaper never exceeds 1920x1080 JPEG to protect 1.31GB TV RAM
    private boolean normalizeTo1080pJpeg(File rawFile, File target) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(rawFile.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;

            boolean isJpeg = "image/jpeg".equalsIgnoreCase(bounds.outMimeType);
            if (isJpeg && bounds.outWidth <= 1920 && bounds.outHeight <= 1080 && rawFile.length() <= 2200000) {
                if (target.exists()) target.delete();
                return rawFile.renameTo(target);
            }

            int inSample = 1;
            while ((bounds.outWidth / inSample) > 2200 || (bounds.outHeight / inSample) > 1300) {
                inSample *= 2;
            }
            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = inSample;
            decodeOpts.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap bmp = BitmapFactory.decodeFile(rawFile.getAbsolutePath(), decodeOpts);
            if (bmp == null) return false;

            Bitmap finalBmp = bmp;
            if (bmp.getWidth() > 1920 || bmp.getHeight() > 1080) {
                float scale = Math.min(1920f / bmp.getWidth(), 1080f / bmp.getHeight());
                int nw = Math.max(1, Math.round(bmp.getWidth() * scale));
                int nh = Math.max(1, Math.round(bmp.getHeight() * scale));
                finalBmp = Bitmap.createScaledBitmap(bmp, nw, nh, true);
                if (finalBmp != bmp) bmp.recycle();
            }

            File tmpJpg = new File(getCacheDir(), target.getName() + ".jpgtmp");
            try (FileOutputStream fos = new FileOutputStream(tmpJpg)) {
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 86, fos);
                fos.flush();
            }
            finalBmp.recycle();

            if (tmpJpg.length() > 10240) {
                if (target.exists()) target.delete();
                return tmpJpg.renameTo(target);
            }
            tmpJpg.delete();
            return false;
        } catch (Throwable t) {
            Log.e(TAG, "normalizeTo1080pJpeg error", t);
            return false;
        }
    }

    private void pruneBgCache() {
        try {
            File[] files = getCacheDir().listFiles();
            if (files == null) return;
            List<File> bgs = new ArrayList<>();
            for (File f : files) {
                if (f.isFile() && f.getName().startsWith("bg_") && f.getName().endsWith(".jpg")) {
                    bgs.add(f);
                }
            }
            if (bgs.size() <= MAX_CACHED_BGS) return;
            Collections.sort(bgs, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            int toDelete = bgs.size() - MAX_CACHED_BGS;
            for (int i = 0; i < toDelete; i++) {
                bgs.get(i).delete();
            }
        } catch (Exception ignored) {}
    }

    private String randomSeed(int len) {
        String chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private void loadRecentWallIds() {
        try {
            SharedPreferences sp = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            String saved = sp.getString(KEY_RECENT_IDS, "");
            if (saved != null && !saved.isEmpty()) {
                for (String id : saved.split(",")) {
                    if (!id.isEmpty() && !recentWallIds.contains(id)) {
                        recentWallIds.addLast(id);
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    private void rememberWallId(String wallId) {
        if (wallId == null || wallId.isEmpty()) return;
        recentWallIds.remove(wallId);
        recentWallIds.addLast(wallId);
        while (recentWallIds.size() > MAX_RECENT_IDS) {
            recentWallIds.removeFirst();
        }
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < recentWallIds.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(recentWallIds.get(i));
            }
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putString(KEY_RECENT_IDS, sb.toString())
                    .apply();
        } catch (Exception ignored) {}
    }

    private boolean isProtectedCorePkg(String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        if (pkg.equals(getPackageName())) return true;
        if (pkg.equals("android") || pkg.equals("system")) return true;
        if (pkg.equals("com.android.systemui")) return true;
        if (pkg.equals("com.android.tv.settings") || pkg.equals("com.android.settings")) return true;
        if (pkg.startsWith("com.android.providers.")) return true;
        if (pkg.startsWith("com.android.inputmethod.")) return true;
        if (pkg.startsWith("jp.co.sharp.")) return true;
        if (pkg.startsWith("com.mediatek.")) return true;
        if (pkg.startsWith("com.mtk.")) return true;
        return false;
    }

    private long[] readMemMb() {
        long total = 0, free = 0, cached = 0, buffers = 0;
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("MemTotal:")) total = parseKb(line);
                else if (line.startsWith("MemFree:")) free = parseKb(line);
                else if (line.startsWith("Cached:")) cached = parseKb(line);
                else if (line.startsWith("Buffers:")) buffers = parseKb(line);
            }
        } catch (Exception ignored) {}
        return new long[] { (free + cached + buffers) / 1024, total / 1024 };
    }

    private long parseKb(String line) {
        String[] parts = line.trim().split("\\s+");
        if (parts.length >= 2) {
            try { return Long.parseLong(parts[1]); } catch (Exception ignored) {}
        }
        return 0;
    }

    // =========================================================================
    // MediaSession Monitor (Spotify / SmartTube Background Playback Card)
    // =========================================================================
    private void initMediaMonitor() {
        try {
            audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            mediaSessionManager = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (mediaSessionManager == null) return;
            ComponentName listenerComp = new ComponentName(this, MediaBridgeService.class);
            sessionsListener = new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> controllers) {
                    updateBestMediaController(controllers);
                }
            };
            mediaSessionManager.addOnActiveSessionsChangedListener(sessionsListener, listenerComp);
            refreshActiveMediaSessions();
        } catch (SecurityException se) {
            Log.w(TAG, "MediaSession monitor not authorized yet (NotificationListener missing)");
        } catch (Exception e) {
            Log.e(TAG, "initMediaMonitor failed", e);
        }
    }

    private void refreshActiveMediaSessions() {
        try {
            if (mediaSessionManager == null) return;
            ComponentName listenerComp = new ComponentName(this, MediaBridgeService.class);
            List<MediaController> list = mediaSessionManager.getActiveSessions(listenerComp);
            updateBestMediaController(list);
        } catch (Exception ignored) {}
    }

    private void updateBestMediaController(List<MediaController> controllers) {
        MediaController chosen = null;
        if (controllers != null) {
            // Pass 1: prefer actively playing or buffering session
            for (MediaController mc : controllers) {
                if (mc == null || getPackageName().equals(mc.getPackageName())) continue;
                PlaybackState ps = mc.getPlaybackState();
                if (ps != null && (ps.getState() == PlaybackState.STATE_PLAYING
                        || ps.getState() == PlaybackState.STATE_BUFFERING)) {
                    chosen = mc;
                    break;
                }
            }
            // Pass 2: fallback to paused session that has valid metadata (title / displayTitle)
            if (chosen == null) {
                for (MediaController mc : controllers) {
                    if (mc == null || getPackageName().equals(mc.getPackageName())) continue;
                    PlaybackState ps = mc.getPlaybackState();
                    MediaMetadata mm = mc.getMetadata();
                    if (ps != null && ps.getState() == PlaybackState.STATE_PAUSED
                            && extractMediaTitle(mm) != null) {
                        chosen = mc;
                        break;
                    }
                }
            }
        }

        if (activeMediaController != null && mediaCallback != null) {
            try { activeMediaController.unregisterCallback(mediaCallback); } catch (Exception ignored) {}
        }
        activeMediaController = chosen;
        if (activeMediaController != null) {
            mediaCallback = new MediaController.Callback() {
                @Override
                public void onPlaybackStateChanged(PlaybackState state) {
                    pushMediaStateToWeb();
                }

                @Override
                public void onMetadataChanged(MediaMetadata metadata) {
                    pushMediaStateToWeb();
                }

                @Override
                public void onSessionDestroyed() {
                    refreshActiveMediaSessions();
                }
            };
            try {
                activeMediaController.registerCallback(mediaCallback);
            } catch (Exception ignored) {}
        }
        pushMediaStateToWeb();
    }

    private String friendlyMediaAppName(String pkg) {
        if (pkg == null) return "媒體播放";
        if (pkg.contains("spotify")) return "Spotify";
        if (pkg.contains("smarttube")) return "SmartTube";
        if (pkg.contains("youtube")) return "YouTube";
        if (pkg.contains("netflix")) return "Netflix";
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence l = pm.getApplicationLabel(ai);
            if (l != null && l.length() > 0) return l.toString();
        } catch (Exception ignored) {}
        return "媒體播放";
    }

    private void pushMediaStateToWeb() {
        if (mediaPushScheduled) return;
        mediaPushScheduled = true;
        uiHandler.postDelayed(mediaPushRunnable, 220L);
    }

    private String extractMediaTitle(MediaMetadata mm) {
        if (mm == null) return null;
        String t = mm.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (t == null || t.trim().isEmpty()) t = mm.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        if ((t == null || t.trim().isEmpty()) && mm.getDescription() != null && mm.getDescription().getTitle() != null) {
            t = mm.getDescription().getTitle().toString();
        }
        return (t != null && !t.trim().isEmpty()) ? t.trim() : null;
    }

    private String extractMediaArtist(MediaMetadata mm) {
        if (mm == null) return "";
        String a = mm.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (a == null || a.trim().isEmpty()) a = mm.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        if (a == null || a.trim().isEmpty()) a = mm.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        if ((a == null || a.trim().isEmpty()) && mm.getDescription() != null && mm.getDescription().getSubtitle() != null) {
            a = mm.getDescription().getSubtitle().toString();
        }
        return a != null ? a.trim() : "";
    }

    private void pushMediaStateToWebNow() {
        try {
            MediaController mc = activeMediaController;
            if (mc == null) {
                activeMediaPkg = "";
                activeMediaPlaying = false;
                cachedNowPlayingJson = "{\"active\":false}";
                emitNowPlayingToJs();
                return;
            }
            PlaybackState ps = mc.getPlaybackState();
            MediaMetadata mm = mc.getMetadata();
            int st = (ps != null) ? ps.getState() : PlaybackState.STATE_NONE;
            boolean isPlaying = (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING);
            boolean isPaused = (st == PlaybackState.STATE_PAUSED);

            String title = extractMediaTitle(mm);
            if (title == null || (!isPlaying && !isPaused)) {
                activeMediaPkg = "";
                activeMediaPlaying = false;
                cachedNowPlayingJson = "{\"active\":false}";
                emitNowPlayingToJs();
                return;
            }

            String artist = extractMediaArtist(mm);
            String album = (mm != null) ? mm.getString(MediaMetadata.METADATA_KEY_ALBUM) : "";
            long duration = (mm != null) ? mm.getLong(MediaMetadata.METADATA_KEY_DURATION) : 0L;
            long pos = (ps != null) ? ps.getPosition() : 0L;
            long lastPosUpdate = (ps != null) ? ps.getLastPositionUpdateTime() : 0L;
            float speed = (ps != null && isPlaying) ? ps.getPlaybackSpeed() : 0f;
            if (isPlaying && lastPosUpdate > 0 && speed > 0f) {
                long elapsed = Math.max(0L, SystemClock.elapsedRealtime() - lastPosUpdate);
                pos = pos + (long) (elapsed * speed);
                if (duration > 0 && pos > duration) pos = duration;
            }

            String pkg = mc.getPackageName();
            activeMediaPkg = pkg != null ? pkg : "";

            // Detect Spotify TV ghost-playing bug (MediaSession says PLAYING with pos > 3s after TvCoreView stole AudioFocus,
            // but AudioFlinger has 0 active music tracks -> silent). Do not interfere with normal initial buffering (pos <= 3s).
            boolean audioActive = (audioManager == null) || audioManager.isMusicActive();
            boolean actuallyPlaying = isPlaying && (audioActive || st == PlaybackState.STATE_BUFFERING || pos <= 3000L);
            if (st == PlaybackState.STATE_PLAYING && !audioActive && pos > 3000L) {
                long nowMs = SystemClock.elapsedRealtime();
                if (nowMs - lastAutoResumeTryMs > 4000L) {
                    lastAutoResumeTryMs = nowMs;
                    Log.i(TAG, "Detected silent ghost-playing state for " + activeMediaPkg + " -> auto-sending play()");
                    try {
                        mc.getTransportControls().play();
                    } catch (Exception ignored) {}
                    uiHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            pushMediaStateToWebNow();
                        }
                    }, 1500L);
                }
            }
            activeMediaPlaying = actuallyPlaying;

            // Check & cache album art / video thumbnail asynchronously when track changes
            String artUri = null;
            Bitmap artBmp = null;
            if (mm != null) {
                artBmp = mm.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (artBmp == null) artBmp = mm.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (artBmp == null) artBmp = mm.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                if (artBmp == null && mm.getDescription() != null) artBmp = mm.getDescription().getIconBitmap();

                artUri = mm.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
                if (artUri == null) artUri = mm.getString(MediaMetadata.METADATA_KEY_ART_URI);
                if (artUri == null) artUri = mm.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
                if (artUri == null && mm.getDescription() != null && mm.getDescription().getIconUri() != null) {
                    artUri = mm.getDescription().getIconUri().toString();
                }
            }
            String trackKey = pkg + "|" + title + "|" + (artist != null ? artist : "") + "|" + (artUri != null ? artUri : "");
            if (!trackKey.equals(lastMediaArtKey)) {
                lastMediaArtKey = trackKey;
                saveMediaArtAsync(artBmp, artUri, trackKey);
            }

            JSONObject o = new JSONObject();
            o.put("active", true);
            o.put("pkg", activeMediaPkg);
            o.put("appName", friendlyMediaAppName(activeMediaPkg));
            o.put("playing", actuallyPlaying);
            o.put("title", title);
            o.put("artist", artist != null ? artist : "");
            o.put("album", album != null ? album : "");
            o.put("durationMs", Math.max(0L, duration));
            o.put("positionMs", Math.max(0L, pos));
            o.put("ts", System.currentTimeMillis());
            File artFile = new File(getCacheDir(), "media_art.jpg");
            if (mediaArtVersion > 0 && artFile.exists() && artFile.length() > 512) {
                o.put("artUrl", "https://" + LOCAL_BG_HOST + "/media_art.jpg?v=" + mediaArtVersion);
            } else {
                o.put("artUrl", "");
            }
            cachedNowPlayingJson = o.toString();
            emitNowPlayingToJs();
        } catch (Exception e) {
            Log.e(TAG, "pushMediaStateToWeb error", e);
        }
    }

    private void saveMediaArtAsync(final Bitmap bmp, final String artUri, final String trackKey) {
        final File target = new File(getCacheDir(), "media_art.jpg");
        new Thread(new Runnable() {
            @Override
            public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                boolean saved = false;
                try {
                    Bitmap src = bmp;
                    if (src == null && artUri != null && (artUri.startsWith("http://") || artUri.startsWith("https://"))) {
                        src = downloadSmallBitmap(artUri);
                    }
                    if (src != null) {
                        int sz = 180;
                        Bitmap scaled = Bitmap.createScaledBitmap(src, sz, sz, true);
                        File tmp = new File(getCacheDir(), "media_art.jpg.tmp");
                        try (FileOutputStream fos = new FileOutputStream(tmp)) {
                            scaled.compress(Bitmap.CompressFormat.JPEG, 86, fos);
                            fos.flush();
                        }
                        if (scaled != src) scaled.recycle();
                        if (bmp == null && src != null) src.recycle();
                        if (tmp.length() > 512) {
                            if (target.exists()) target.delete();
                            saved = tmp.renameTo(target);
                        } else {
                            tmp.delete();
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "saveMediaArtAsync failed: " + t.getMessage());
                }
                if (saved && trackKey.equals(lastMediaArtKey)) {
                    mediaArtVersion = System.currentTimeMillis();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            pushMediaStateToWeb();
                        }
                    });
                }
            }
        }).start();
    }

    private Bitmap downloadSmallBitmap(String imgUrl) {
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(imgUrl);
                conn = (HttpURLConnection) url.openConnection();
                if (conn instanceof HttpsURLConnection && attempt == 0 && customSocketFactory != null) {
                    ((HttpsURLConnection) conn).setSSLSocketFactory(customSocketFactory);
                }
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 6.0.1; SharpTV)");
                if (conn.getResponseCode() == 200) {
                    try (InputStream is = conn.getInputStream()) {
                        return BitmapFactory.decodeStream(is);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    private void emitNowPlayingToJs() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (webView != null) {
                    webView.evaluateJavascript(
                            "if(window.onMediaState)window.onMediaState(" + JSONObject.quote(cachedNowPlayingJson) + ");", null);
                }
            }
        });
    }

    private void releaseMediaMonitor() {
        uiHandler.removeCallbacks(mediaPushRunnable);
        mediaPushScheduled = false;
        if (activeMediaController != null && mediaCallback != null) {
            try { activeMediaController.unregisterCallback(mediaCallback); } catch (Exception ignored) {}
            activeMediaController = null;
        }
        if (mediaSessionManager != null && sessionsListener != null) {
            try { mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener); } catch (Exception ignored) {}
            sessionsListener = null;
        }
    }

    private void restoreSystemScreenTimeout() {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(this)) {
                Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, Integer.MAX_VALUE);
            }
        } catch (Exception ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        restoreSystemScreenTimeout();
        refreshActiveMediaSessions();
        if (webView != null) {
            webView.onResume();
            if (returningToPhotoFrame) {
                returningToPhotoFrame = false;
                applyPhotoFrameWindowFlags(true, lastFrameBrightnessPct);
                webView.evaluateJavascript("if(window.onHomeResume)window.onHomeResume(true);", null);
            } else {
                webView.evaluateJavascript("if(window.onHomeResume)window.onHomeResume(false);", null);
            }
        }
    }

    private volatile int lastFrameBrightnessPct = 20;
    private volatile String lastOfflineBgName = "";

    private void applyPhotoFrameWindowFlags(final boolean enabled, final int brightnessPct) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    if (enabled) {
                        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        float b = Math.max(0.05f, Math.min(1.0f, brightnessPct / 100.0f));
                        lp.screenBrightness = b;
                    } else {
                        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                    }
                    getWindow().setAttributes(lp);
                } catch (Exception ignored) {}
            }
        });
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.evaluateJavascript("if(window.onHomePause)window.onHomePause();", null);
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        releaseMediaMonitor();
        bgExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            String key = null;
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_LEFT: key = "LEFT"; break;
                case KeyEvent.KEYCODE_DPAD_RIGHT: key = "RIGHT"; break;
                case KeyEvent.KEYCODE_DPAD_UP: key = "UP"; break;
                case KeyEvent.KEYCODE_DPAD_DOWN: key = "DOWN"; break;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER: key = "OK"; break;
                case KeyEvent.KEYCODE_BACK: key = "BACK"; break;
                case KeyEvent.KEYCODE_MENU: key = "MENU"; break;
                case KeyEvent.KEYCODE_0:
                case KeyEvent.KEYCODE_NUMPAD_0: key = "NUM0"; break;
                case KeyEvent.KEYCODE_1:
                case KeyEvent.KEYCODE_NUMPAD_1: key = "NUM1"; break;
                case KeyEvent.KEYCODE_2:
                case KeyEvent.KEYCODE_NUMPAD_2: key = "NUM2"; break;
                case KeyEvent.KEYCODE_3:
                case KeyEvent.KEYCODE_NUMPAD_3: key = "NUM3"; break;
                case KeyEvent.KEYCODE_4:
                case KeyEvent.KEYCODE_NUMPAD_4: key = "NUM4"; break;
                case KeyEvent.KEYCODE_5:
                case KeyEvent.KEYCODE_NUMPAD_5: key = "NUM5"; break;
                case KeyEvent.KEYCODE_9:
                case KeyEvent.KEYCODE_NUMPAD_9: key = "NUM9"; break;
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: key = "MEDIA_TOGGLE"; break;
                case KeyEvent.KEYCODE_MEDIA_NEXT: key = "MEDIA_NEXT"; break;
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS: key = "MEDIA_PREV"; break;
                default: break;
            }
            if (key != null && webView != null) {
                webView.evaluateJavascript("if(window.onRemoteKey)window.onRemoteKey('" + key + "');", null);
                return true;
            }
        } else if (event.getAction() == KeyEvent.ACTION_UP) {
            int c = event.getKeyCode();
            if (c == KeyEvent.KEYCODE_DPAD_LEFT || c == KeyEvent.KEYCODE_DPAD_RIGHT
                    || c == KeyEvent.KEYCODE_DPAD_UP || c == KeyEvent.KEYCODE_DPAD_DOWN
                    || c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER
                    || c == KeyEvent.KEYCODE_BACK || c == KeyEvent.KEYCODE_MENU
                    || c == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || c == KeyEvent.KEYCODE_MEDIA_NEXT
                    || c == KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    || (c >= KeyEvent.KEYCODE_0 && c <= KeyEvent.KEYCODE_5)
                    || (c >= KeyEvent.KEYCODE_NUMPAD_0 && c <= KeyEvent.KEYCODE_NUMPAD_5)
                    || c == KeyEvent.KEYCODE_9 || c == KeyEvent.KEYCODE_NUMPAD_9) {
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    public class TvBridge {
        @JavascriptInterface
        public void fetchKaohsiungWeather(final boolean manual) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        final String json = httpGetString(WEATHER_URL);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (webView != null) {
                                    String safe = JSONObject.quote(json);
                                    webView.evaluateJavascript(
                                            "if(window.onWeatherData)window.onWeatherData(" + safe + "," + manual + ");", null);
                                }
                            }
                        });
                    } catch (final Exception e) {
                        Log.e(TAG, "fetchKaohsiungWeather error", e);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (webView != null) {
                                    String err = JSONObject.quote(String.valueOf(e.getMessage()));
                                    webView.evaluateJavascript(
                                            "if(window.onWeatherError)window.onWeatherError(" + err + ");", null);
                                }
                            }
                        });
                    }
                }
            }).start();
        }

        // Fetches a random landscape SFW real-photo wallpaper from Wallhaven public API
        // Uses per-query shuffled pool + 200-ID persistent history to avoid repeats & rate limits
        @JavascriptInterface
        public void fetchRandomWallpaper(final String query, final String label, final int reqToken) {
            bgExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                    try {
                        LinkedList<String[]> pool = queryPools.get(query);
                        if (pool == null) {
                            pool = new LinkedList<>();
                            queryPools.put(query, pool);
                        }

                        if (pool.isEmpty()) {
                            String q = URLEncoder.encode(query, "UTF-8");
                            String apiUrl = "https://wallhaven.cc/api/v1/search?q=" + q
                                    + "&categories=100&purity=100&ratios=landscape&atleast=1920x1080"
                                    + "&sorting=random&seed=" + randomSeed(6);
                            String jsonStr = httpGetString(apiUrl);
                            JSONObject root = new JSONObject(jsonStr);
                            JSONArray data = root.optJSONArray("data");
                            if (data == null || data.length() == 0) {
                                notifyBgError(reqToken);
                                return;
                            }

                            List<String[]> fresh = new ArrayList<>();
                            List<String[]> seen = new ArrayList<>();
                            for (int i = 0; i < data.length(); i++) {
                                JSONObject item = data.optJSONObject(i);
                                if (item == null) continue;
                                String id = item.optString("id", "").replaceAll("[^a-zA-Z0-9]", "");
                                String path = item.optString("path", "");
                                long fsize = item.optLong("file_size", 0);
                                int dimX = item.optInt("dimension_x", 0);
                                long maxSize = activeMediaPlaying ? 2200000L : 4200000L;
                                if (id.isEmpty() || path.isEmpty() || fsize > maxSize) continue;
                                // Prefer native 1080p images while audio is playing to avoid CPU decode spikes
                                if (activeMediaPlaying && dimX > 2200) continue;
                                if (!recentWallIds.contains(id)) {
                                    fresh.add(new String[] { id, path });
                                } else {
                                    seen.add(new String[] { id, path });
                                }
                            }
                            Collections.shuffle(fresh, random);
                            Collections.shuffle(seen, random);
                            pool.addAll(fresh);
                            if (pool.isEmpty()) {
                                pool.addAll(seen);
                            }
                        }

                        if (pool.isEmpty()) {
                            notifyBgError(reqToken);
                            return;
                        }

                        String[] pick = pool.removeFirst();
                        String wallId = pick[0];
                        String imgUrl = pick[1];
                        rememberWallId(wallId);
                        Log.i(TAG, "Picked random wall=" + wallId + " query=" + query + " poolLeft=" + pool.size());

                        final String fileName = "bg_wh_" + wallId + ".jpg";
                        final File target = new File(getCacheDir(), fileName);
                        boolean ok = downloadAndNormalizeImage(imgUrl, target);
                        if (ok) {
                            notifyBgLoaded("https://" + LOCAL_BG_HOST + "/" + fileName, label, reqToken);
                        } else {
                            notifyBgError(reqToken);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "fetchRandomWallpaper error for query=" + query, e);
                        notifyBgError(reqToken);
                    }
                }
            });
        }

        // Direct fallback image loader (e.g. curated Pexels backups if Wallhaven is temporarily unreachable)
        @JavascriptInterface
        public void loadBackgroundImage(final String cacheId, final String imageUrl, final String label, final int reqToken) {
            final String safeId = cacheId.replaceAll("[^a-zA-Z0-9_\\-]", "");
            final String fileName = "bg_" + safeId + ".jpg";
            final File target = new File(getCacheDir(), fileName);
            bgExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    if (downloadAndNormalizeImage(imageUrl, target)) {
                        notifyBgLoaded("https://" + LOCAL_BG_HOST + "/" + fileName, label, reqToken);
                    } else {
                        notifyBgError(reqToken);
                    }
                }
            });
        }

        // Offline fallback: rotate through already-cached 1080p wallpapers on disk if network is down
        @JavascriptInterface
        public void loadOfflineCachedBackground(final int reqToken) {
            bgExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                    try {
                        File[] files = getCacheDir().listFiles();
                        List<File> bgs = new ArrayList<>();
                        if (files != null) {
                            for (File f : files) {
                                if (f.isFile() && f.getName().startsWith("bg_")
                                        && f.getName().endsWith(".jpg") && f.length() > 10240) {
                                    bgs.add(f);
                                }
                            }
                        }
                        if (bgs.isEmpty()) {
                            notifyBgError(reqToken);
                            return;
                        }
                        List<File> candidates = new ArrayList<>();
                        for (File f : bgs) {
                            if (!f.getName().equals(lastOfflineBgName)) {
                                candidates.add(f);
                            }
                        }
                        if (candidates.isEmpty()) candidates = bgs;
                        File pick = candidates.get(random.nextInt(candidates.size()));
                        lastOfflineBgName = pick.getName();
                        notifyBgLoaded("https://" + LOCAL_BG_HOST + "/" + pick.getName(),
                                "🖼️ 本機快取風景（離線輪播）", reqToken);
                    } catch (Exception e) {
                        notifyBgError(reqToken);
                    }
                }
            });
        }

        private void notifyBgLoaded(final String localUrl, final String label, final int reqToken) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (webView == null) return;
                    webView.evaluateJavascript(
                            "if(window.onBgLoaded)window.onBgLoaded("
                                    + JSONObject.quote(localUrl) + ","
                                    + JSONObject.quote(label) + ","
                                    + reqToken + ");", null);
                }
            });
        }

        private void notifyBgError(final int reqToken) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (webView == null) return;
                    webView.evaluateJavascript(
                            "if(window.onBgError)window.onBgError(" + reqToken + ");", null);
                }
            });
        }

        // One-click kill all non-core background apps (and stop/clear any active media card) to free TV RAM
        @JavascriptInterface
        public void killBackgroundApps() {
            // Stop & clear any active background music/video player card immediately
            try {
                MediaController mc = activeMediaController;
                if (mc != null) {
                    try { mc.getTransportControls().pause(); } catch (Exception ignored) {}
                    try { mc.getTransportControls().stop(); } catch (Exception ignored) {}
                }
                if (activeMediaController != null && mediaCallback != null) {
                    try { activeMediaController.unregisterCallback(mediaCallback); } catch (Exception ignored) {}
                }
                activeMediaController = null;
                activeMediaPkg = "";
                activeMediaPlaying = false;
                lastMediaArtKey = "";
                mediaArtVersion = 0L;
                cachedNowPlayingJson = "{\"active\":false}";
                new File(getCacheDir(), "media_art.jpg").delete();
                emitNowPlayingToJs();
            } catch (Exception ignored) {}

            new Thread(new Runnable() {
                @Override
                public void run() {
                    long[] before = readMemMb();
                    int killedCount = 0;
                    try {
                        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                        PackageManager pm = getPackageManager();
                        Set<String> runningNonCore = new HashSet<>();
                        Set<String> allTargets = new HashSet<>();

                        if (am != null) {
                            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
                            if (procs != null) {
                                for (ActivityManager.RunningAppProcessInfo p : procs) {
                                    if (p.pkgList == null) continue;
                                    for (String pkg : p.pkgList) {
                                        if (!isProtectedCorePkg(pkg)) {
                                            runningNonCore.add(pkg);
                                            allTargets.add(pkg);
                                        }
                                    }
                                }
                            }
                            List<ApplicationInfo> installed = pm.getInstalledApplications(0);
                            if (installed != null) {
                                for (ApplicationInfo ai : installed) {
                                    if (!isProtectedCorePkg(ai.packageName)) {
                                        boolean isUserApp = (ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0
                                                || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                                        if (isUserApp || runningNonCore.contains(ai.packageName)) {
                                            allTargets.add(ai.packageName);
                                        }
                                    }
                                }
                            }
                            for (String pkg : allTargets) {
                                try {
                                    am.killBackgroundProcesses(pkg);
                                } catch (Exception ignored) {}
                            }
                            killedCount = runningNonCore.size() > 0 ? runningNonCore.size() : allTargets.size();
                        }
                        System.gc();
                        Thread.sleep(400);
                    } catch (Exception e) {
                        Log.e(TAG, "killBackgroundApps error", e);
                    }

                    final long[] after = readMemMb();
                    final int finalKilled = killedCount;
                    final long beforeMb = before[0];
                    final long afterMb = after[0];
                    final long totalMb = after[1];
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (webView != null) {
                                webView.evaluateJavascript(
                                        "if(window.onCleanupDone)window.onCleanupDone("
                                                + finalKilled + "," + beforeMb + "," + afterMb + "," + totalMb + ");", null);
                            }
                        }
                    });
                }
            }).start();
        }

        private void stopOtherActiveMedia(String targetPkg) {
            try {
                MediaController mc = activeMediaController;
                String prevPkg = activeMediaPkg;
                if (prevPkg == null || prevPkg.isEmpty() || prevPkg.equals(targetPkg)) {
                    return;
                }
                Log.i(TAG, "Switching from media app " + prevPkg + " to " + targetPkg + " -> stopping background playback");
                if (mc != null) {
                    try { mc.getTransportControls().pause(); } catch (Exception ignored) {}
                    try { mc.getTransportControls().stop(); } catch (Exception ignored) {}
                }
                activeMediaPlaying = false;
                activeMediaPkg = "";
                cachedNowPlayingJson = "{\"active\":false}";
                emitNowPlayingToJs();
                // Clean up background media process slightly after pause/stop if it lingers
                final String pkgToStop = prevPkg;
                uiHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                            if (am != null && !pkgToStop.equals(targetPkg)) {
                                am.killBackgroundProcesses(pkgToStop);
                            }
                        } catch (Exception ignored) {}
                    }
                }, 400L);
            } catch (Exception e) {
                Log.w(TAG, "stopOtherActiveMedia error", e);
            }
        }

        @JavascriptInterface
        public boolean launchApp(String pkg) {
            try {
                // Auto-stop background Spotify/SmartTube when opening a DIFFERENT app
                stopOtherActiveMedia(pkg);
                if ("jp.co.sharp.av.android.smartcentral".equals(pkg)) {
                    HomeGuardService.markUserOpenedTv();
                }
                PackageManager pm = getPackageManager();
                Intent intent = null;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    intent = pm.getLeanbackLaunchIntentForPackage(pkg);
                }
                if (intent == null) {
                    intent = pm.getLaunchIntentForPackage(pkg);
                }
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(intent);
                    return true;
                }
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "找不到應用程式：" + pkg, Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "啟動失敗", Toast.LENGTH_SHORT).show());
            }
            return false;
        }

        @JavascriptInterface
        public void openSettings() {
            try {
                Intent i = new Intent(Settings.ACTION_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception ignored) {
                launchApp("com.android.tv.settings");
            }
        }

        @JavascriptInterface
        public String getInstalledAppsJson() {
            JSONArray arr = new JSONArray();
            try {
                PackageManager pm = getPackageManager();
                Map<String, String> found = new HashMap<>();

                Intent leanback = new Intent(Intent.ACTION_MAIN, null);
                leanback.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
                for (ResolveInfo ri : pm.queryIntentActivities(leanback, 0)) {
                    String p = ri.activityInfo.packageName;
                    if (!p.equals(getPackageName())) {
                        found.put(p, ri.loadLabel(pm).toString());
                    }
                }

                Intent normal = new Intent(Intent.ACTION_MAIN, null);
                normal.addCategory(Intent.CATEGORY_LAUNCHER);
                for (ResolveInfo ri : pm.queryIntentActivities(normal, 0)) {
                    String p = ri.activityInfo.packageName;
                    if (!p.equals(getPackageName()) && !found.containsKey(p)) {
                        found.put(p, ri.loadLabel(pm).toString());
                    }
                }

                List<Map.Entry<String, String>> list = new ArrayList<>(found.entrySet());
                Collections.sort(list, new Comparator<Map.Entry<String, String>>() {
                    @Override
                    public int compare(Map.Entry<String, String> a, Map.Entry<String, String> b) {
                        return a.getValue().compareToIgnoreCase(b.getValue());
                    }
                });

                for (Map.Entry<String, String> e : list) {
                    JSONObject o = new JSONObject();
                    o.put("pkg", e.getKey());
                    o.put("label", e.getValue());
                    arr.put(o);
                }
            } catch (Exception ignored) {
            }
            return arr.toString();
        }

        @JavascriptInterface
        public String getMemSummary() {
            long[] m = readMemMb();
            if (m[1] <= 0) return "";
            return "可用 RAM " + m[0] + "/" + m[1] + " MB";
        }

        @JavascriptInterface
        public String getNowPlayingJson() {
            return cachedNowPlayingJson;
        }

        @JavascriptInterface
        public void mediaPlayPause() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (activeMediaController == null) return;
                        PlaybackState ps = activeMediaController.getPlaybackState();
                        boolean statePlaying = ps != null && (ps.getState() == PlaybackState.STATE_PLAYING
                                || ps.getState() == PlaybackState.STATE_BUFFERING);
                        boolean audioActive = (audioManager == null) || audioManager.isMusicActive();
                        // If Spotify is stuck in silent ghost-playing (state=PLAYING but audio silent), send play() to wake it up!
                        if (statePlaying && audioActive) {
                            activeMediaController.getTransportControls().pause();
                        } else {
                            activeMediaController.getTransportControls().play();
                        }
                        uiHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                pushMediaStateToWebNow();
                            }
                        }, 800L);
                    } catch (Exception ignored) {}
                }
            });
        }

        @JavascriptInterface
        public void mediaNext() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (activeMediaController != null) {
                            activeMediaController.getTransportControls().skipToNext();
                        }
                    } catch (Exception ignored) {}
                }
            });
        }

        @JavascriptInterface
        public void mediaPrev() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (activeMediaController != null) {
                            activeMediaController.getTransportControls().skipToPrevious();
                        }
                    } catch (Exception ignored) {}
                }
            });
        }

        @JavascriptInterface
        public void mediaOpenApp() {
            if (activeMediaPkg != null && !activeMediaPkg.isEmpty()) {
                launchApp(activeMediaPkg);
            }
        }

        @JavascriptInterface
        public void enterPhotoFrameMode(final int brightnessPct, final boolean autoPlaySpotify) {
            inPhotoFrameMode = true;
            lastFrameBrightnessPct = brightnessPct;
            applyPhotoFrameWindowFlags(true, brightnessPct);
            Log.i(TAG, "Entering Photo Frame mode (brightness=" + brightnessPct + "%, autoSpotify=" + autoPlaySpotify + ")");

            if (!autoPlaySpotify) {
                return;
            }

            // Check if any music is already playing; if not, auto-start Spotify and return to Photo Frame
            boolean musicPlayingNow = (audioManager != null && audioManager.isMusicActive()) || activeMediaPlaying;
            if (musicPlayingNow) {
                Log.i(TAG, "Photo Frame: music already playing, keeping current audio.");
                return;
            }

            // Step 1: If Spotify already has a paused session, try resuming seamlessly first
            MediaController mc = activeMediaController;
            if (mc != null && mc.getPackageName() != null && mc.getPackageName().contains("spotify")) {
                Log.i(TAG, "Photo Frame: trying seamless resume on existing Spotify session");
                try { mc.getTransportControls().play(); } catch (Exception ignored) {}
                uiHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!inPhotoFrameMode) return;
                        boolean nowPlaying = (audioManager != null && audioManager.isMusicActive());
                        if (!nowPlaying) {
                            launchSpotifyAutoPlayAndReturn();
                        }
                    }
                }, 2500L);
            } else {
                launchSpotifyAutoPlayAndReturn();
            }
        }

        private void bringBackToPhotoFrame() {
            if (!returningToPhotoFrame) return;
            Log.i(TAG, "Photo Frame: bringing Sharp Home back to foreground");
            if (!HomeGuardService.bringSharpHomeToFront("photo_frame_return")) {
                try {
                    Intent back = new Intent(MainActivity.this, MainActivity.class);
                    back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(back);
                } catch (Exception e) {
                    Log.e(TAG, "Return to Sharp Home failed", e);
                }
            }
        }

        private void launchSpotifyAutoPlayAndReturn() {
            if (!inPhotoFrameMode) return;
            Log.i(TAG, "Photo Frame: no audio playing -> auto-starting Spotify & waiting for playback before returning");
            returningToPhotoFrame = true;
            try {
                Intent playIntent = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("spotify:playlist:37i9dQZF1DX4WYpdgoIcn6:play"));
                playIntent.setPackage("com.spotify.tv.android");
                playIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(playIntent);

                final long startMs = SystemClock.elapsedRealtime();
                final Runnable pollReturn = new Runnable() {
                    @Override
                    public void run() {
                        if (!returningToPhotoFrame) return;
                        long elapsed = SystemClock.elapsedRealtime() - startMs;
                        boolean playing = (audioManager != null && audioManager.isMusicActive());
                        // Wait until Spotify actually starts outputting audio (at least 3s elapsed), or timeout at 18s
                        if ((playing && elapsed >= 3000L) || elapsed >= 18000L) {
                            Log.i(TAG, "Photo Frame return check: playing=" + playing + " elapsed=" + elapsed + "ms");
                            // Wait 1.5s for audio stream to stabilize, then pull Sharp Home to front (+1.5s safety retry)
                            uiHandler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    bringBackToPhotoFrame();
                                }
                            }, 1500L);
                            uiHandler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    if (returningToPhotoFrame) bringBackToPhotoFrame();
                                }
                            }, 3200L);
                        } else {
                            uiHandler.postDelayed(this, 1200L);
                        }
                    }
                };
                uiHandler.postDelayed(pollReturn, 2500L);
            } catch (Exception e) {
                returningToPhotoFrame = false;
                Log.w(TAG, "Auto-start Spotify failed", e);
            }
        }

        @JavascriptInterface
        public void exitPhotoFrameMode() {
            restoreSystemScreenTimeout();
            if (!inPhotoFrameMode && !returningToPhotoFrame) return;
            inPhotoFrameMode = false;
            returningToPhotoFrame = false;
            applyPhotoFrameWindowFlags(false, 100);
            Log.i(TAG, "Exited Photo Frame mode (brightness restored 100%)");
        }

        @JavascriptInterface
        public void triggerAutoPowerOff() {
            Log.i(TAG, "Auto Power-Off triggered -> stopping media & putting TV to sleep");
            inPhotoFrameMode = false;
            returningToPhotoFrame = false;
            // Stop any active media playback & background apps cleanly
            killBackgroundApps();
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        WindowManager.LayoutParams lp = getWindow().getAttributes();
                        lp.screenBrightness = 0.0f;
                        getWindow().setAttributes(lp);
                    } catch (Exception ignored) {}
                    try {
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(MainActivity.this)) {
                            // Set minimum 10s hardware screen-off timeout so PowerManager puts TV into true Standby
                            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 10000);
                            Log.i(TAG, "SCREEN_OFF_TIMEOUT set to 10000ms for hardware standby");
                        } else {
                            Log.w(TAG, "WRITE_SETTINGS not granted; using black-screen sleep fallback");
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "triggerAutoPowerOff timeout write error", e);
                    }
                }
            });
        }

        @JavascriptInterface
        public void cancelAutoPowerOff() {
            restoreSystemScreenTimeout();
        }

        @JavascriptInterface
        public String getAppVersionLine() {
            String ver = "1.6.1";
            try {
                ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            } catch (Exception ignored) {}
            return "Sharp Home v" + ver + "（2027-01-01）";
        }
    }
}

package tw.rock.sharphome;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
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
    }

    private WebResourceResponse serveLocalBg(String filename) {
        if (filename == null || !filename.matches("[a-zA-Z0-9_\\-]+\\.jpg")) {
            return null;
        }
        try {
            File f = new File(getCacheDir(), filename);
            if (f.exists() && f.length() > 10240) {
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
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(12000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 6.0.1; SharpTV) SharpHome/1.2");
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
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(18000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 6.0.1; SharpTV) SharpHome/1.2");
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
            if (isJpeg && bounds.outWidth <= 1920 && bounds.outHeight <= 1080 && rawFile.length() <= 1200000) {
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

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            webView.evaluateJavascript("if(window.onHomeResume)window.onHomeResume();", null);
        }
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
                    || (c >= KeyEvent.KEYCODE_0 && c <= KeyEvent.KEYCODE_5)
                    || (c >= KeyEvent.KEYCODE_NUMPAD_0 && c <= KeyEvent.KEYCODE_NUMPAD_5)) {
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
                                if (id.isEmpty() || path.isEmpty() || fsize > 6500000) continue;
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

        // One-click kill all non-core background apps to free TV RAM
        @JavascriptInterface
        public void killBackgroundApps() {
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

        @JavascriptInterface
        public boolean launchApp(String pkg) {
            try {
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
        public String getAppVersionLine() {
            String ver = "1.3.5";
            try {
                ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            } catch (Exception ignored) {}
            return "Sharp 精簡首頁 v" + ver + "（2027-01-01）";
        }
    }
}

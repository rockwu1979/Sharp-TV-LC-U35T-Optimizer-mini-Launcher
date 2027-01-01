package tw.rock.sharphome;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Sharp Home TV Launcher main Activity.
 * Delegates TLS/HTTP, wallpaper pools, media session monitoring, and photo-frame/power control
 * to SslHelper, WallpaperRepository, MediaSessionMonitor, and PowerController.
 */
public class MainActivity extends Activity {
    private static final String TAG = "SharpHome";

    private WebView webView;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private SslHelper sslHelper;
    private WallpaperRepository wallpaperRepo;
    private LocalMediaRepository localMediaRepo;
    private LocalAudioPlayer localAudioPlayer;
    private LocalUploadServer localUploadServer;
    private MediaSessionMonitor mediaMonitor;
    private PowerController powerController;

    private final WallpaperRepository.LoadCallback wallpaperCallback = new WallpaperRepository.LoadCallback() {
        @Override
        public void onLoaded(final String localUrl, final String label, final int reqToken) {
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

        @Override
        public void onError(final int reqToken) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (webView == null) return;
                    webView.evaluateJavascript(
                            "if(window.onBgError)window.onBgError(" + reqToken + ");", null);
                }
            });
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        sslHelper = new SslHelper(this);
        wallpaperRepo = new WallpaperRepository(this, sslHelper);
        localMediaRepo = new LocalMediaRepository(this);
        MediaSessionMonitor.StateListener mediaStateSink = new MediaSessionMonitor.StateListener() {
            @Override
            public void onNowPlayingJsonChanged(String json) {
                if (webView != null) {
                    webView.evaluateJavascript(
                            "if(window.onMediaState)window.onMediaState(" + JSONObject.quote(json) + ");", null);
                }
            }
        };
        localAudioPlayer = new LocalAudioPlayer(this, localMediaRepo, uiHandler, mediaStateSink);
        localUploadServer = new LocalUploadServer(this, localMediaRepo, uiHandler, new LocalUploadServer.UploadListener() {
            @Override
            public void onMediaChanged(String action, String filename, int photoCount, int trackCount) {
                if (webView != null) {
                    webView.evaluateJavascript(
                            "if(window.onLocalMediaUploaded)window.onLocalMediaUploaded("
                                    + JSONObject.quote(action) + ","
                                    + JSONObject.quote(filename) + ","
                                    + photoCount + ","
                                    + trackCount + ");", null);
                }
            }

            @Override
            public void onServerLockedOut() {
                if (webView != null) {
                    webView.evaluateJavascript(
                            "if(window.onUploadServerLockedOut)window.onUploadServerLockedOut();", null);
                }
            }
        });
        mediaMonitor = new MediaSessionMonitor(this, sslHelper, uiHandler, new MediaSessionMonitor.StateListener() {
            @Override
            public void onNowPlayingJsonChanged(String json) {
                // Keep local MP3 card visible if external sessions are idle while local MP3 is active
                if (localAudioPlayer != null && localAudioPlayer.isActive() && "{\"active\":false}".equals(json)) {
                    return;
                }
                if (webView != null) {
                    webView.evaluateJavascript(
                            "if(window.onMediaState)window.onMediaState(" + JSONObject.quote(json) + ");", null);
                }
            }
        });
        powerController = new PowerController(this, uiHandler, mediaMonitor, localAudioPlayer);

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
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return url == null || !url.startsWith("file:///android_asset/");
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request != null ? request.getUrl() : null;
                return uri == null || !uri.toString().startsWith("file:///android_asset/");
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri != null && WallpaperRepository.LOCAL_BG_HOST.equals(uri.getHost())) {
                    return wallpaperRepo.serveLocalAsset(uri.getLastPathSegment());
                }
                return super.shouldInterceptRequest(view, request);
            }
        });
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new TvBridge(), "TvBridge");

        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");
        powerController.restoreSystemScreenTimeout();
        mediaMonitor.start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean returnedToPhotoFrame = powerController.onActivityResume();
        mediaMonitor.refreshActiveSessions();
        if (webView != null) {
            webView.onResume();
            webView.evaluateJavascript(
                    "if(window.onHomeResume)window.onHomeResume(" + returnedToPhotoFrame + ");", null);
        }
    }

    @Override
    protected void onPause() {
        if (localUploadServer != null) {
            localUploadServer.stopServer();
        }
        if (powerController != null) {
            powerController.onActivityPause();
        }
        if (webView != null) {
            webView.evaluateJavascript("if(window.onHomePause)window.onHomePause();", null);
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (localUploadServer != null) {
            localUploadServer.stopServer();
        }
        localAudioPlayer.shutdown();
        localMediaRepo.shutdown();
        mediaMonitor.release();
        wallpaperRepo.shutdown();
        super.onDestroy();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            String key = mapRemoteKey(event.getKeyCode());
            if (key != null && webView != null) {
                webView.evaluateJavascript("if(window.onRemoteKey)window.onRemoteKey('" + key + "');", null);
                return true;
            }
        } else if (event.getAction() == KeyEvent.ACTION_UP) {
            if (mapRemoteKey(event.getKeyCode()) != null) {
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private static String mapRemoteKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: return "LEFT";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "RIGHT";
            case KeyEvent.KEYCODE_DPAD_UP: return "UP";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "DOWN";
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: return "OK";
            case KeyEvent.KEYCODE_BACK: return "BACK";
            case KeyEvent.KEYCODE_MENU: return "MENU";
            case KeyEvent.KEYCODE_0:
            case KeyEvent.KEYCODE_NUMPAD_0: return "NUM0";
            case KeyEvent.KEYCODE_1:
            case KeyEvent.KEYCODE_NUMPAD_1: return "NUM1";
            case KeyEvent.KEYCODE_2:
            case KeyEvent.KEYCODE_NUMPAD_2: return "NUM2";
            case KeyEvent.KEYCODE_3:
            case KeyEvent.KEYCODE_NUMPAD_3: return "NUM3";
            case KeyEvent.KEYCODE_4:
            case KeyEvent.KEYCODE_NUMPAD_4: return "NUM4";
            case KeyEvent.KEYCODE_5:
            case KeyEvent.KEYCODE_NUMPAD_5: return "NUM5";
            case KeyEvent.KEYCODE_9:
            case KeyEvent.KEYCODE_NUMPAD_9: return "NUM9";
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: return "MEDIA_TOGGLE";
            case KeyEvent.KEYCODE_MEDIA_NEXT: return "MEDIA_NEXT";
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: return "MEDIA_PREV";
            case KeyEvent.KEYCODE_DEL: return "DEL";
            case KeyEvent.KEYCODE_SPACE: return "SPACE";
            default:
                if (code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z) {
                    return "CHAR_" + (char) ('A' + (code - KeyEvent.KEYCODE_A));
                }
                return null;
        }
    }

    private long[] readMemMb() {
        long total = 0, free = 0, cached = 0, buffers = 0;
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("MemTotal:")) total = SharpHomeLogic.parseProcMeminfoLineKb(line);
                else if (line.startsWith("MemFree:")) free = SharpHomeLogic.parseProcMeminfoLineKb(line);
                else if (line.startsWith("Cached:")) cached = SharpHomeLogic.parseProcMeminfoLineKb(line);
                else if (line.startsWith("Buffers:")) buffers = SharpHomeLogic.parseProcMeminfoLineKb(line);
            }
        } catch (Exception ignored) {}
        return new long[] { SharpHomeLogic.computeAvailableMemMb(free, cached, buffers), total / 1024L };
    }

    private void killNonCoreBackgroundAppsAsync() {
        localAudioPlayer.stopAndRelease();
        mediaMonitor.stopAndClearActiveMedia();
        final String selfPkg = getPackageName();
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
                                    if (!SharpHomeLogic.isProtectedCorePackage(pkg, selfPkg)) {
                                        runningNonCore.add(pkg);
                                        allTargets.add(pkg);
                                    }
                                }
                            }
                        }
                        List<ApplicationInfo> installed = pm.getInstalledApplications(0);
                        if (installed != null) {
                            for (ApplicationInfo ai : installed) {
                                if (!SharpHomeLogic.isProtectedCorePackage(ai.packageName, selfPkg)) {
                                    boolean isUserApp = (ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0
                                            || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                                    if (isUserApp || runningNonCore.contains(ai.packageName)) {
                                        allTargets.add(ai.packageName);
                                    }
                                }
                            }
                        }
                        for (String pkg : allTargets) {
                            try { am.killBackgroundProcesses(pkg); } catch (Exception ignored) {}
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

    public class TvBridge {
        @JavascriptInterface
        public String getSystemLocationJson() {
            JSONObject o = new JSONObject();
            try {
                String tzId = TimeZone.getDefault().getID();
                SharpHomeLogic.LocationPreset p = SharpHomeLogic.resolveDefaultLocationFromTimeZone(tzId);
                o.put("cityEn", p.cityEn);
                o.put("cityZh", p.cityZh);
                o.put("lat", p.lat);
                o.put("lon", p.lon);
                o.put("tz", p.tzId);
                o.put("needsGeocode", p.needsGeocode);
            } catch (Exception ignored) {}
            return o.toString();
        }

        @JavascriptInterface
        public void fetchWeather(final double lat, final double lon, final String tz, final boolean manual) {
            final String url = SharpHomeLogic.buildOpenMeteoWeatherUrl(lat, lon, tz);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        final String json = sslHelper.httpGetString(url);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (webView != null) {
                                    webView.evaluateJavascript(
                                            "if(window.onWeatherData)window.onWeatherData("
                                                    + JSONObject.quote(json) + "," + manual + ");", null);
                                }
                            }
                        });
                    } catch (final Exception e) {
                        Log.e(TAG, "fetchWeather error", e);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (webView != null) {
                                    webView.evaluateJavascript(
                                            "if(window.onWeatherError)window.onWeatherError("
                                                    + JSONObject.quote(String.valueOf(e.getMessage())) + ");", null);
                                }
                            }
                        });
                    }
                }
            }).start();
        }

        @JavascriptInterface
        public void fetchKaohsiungWeather(final boolean manual) {
            fetchWeather(22.6273, 120.3014, "Asia/Taipei", manual);
        }

        @JavascriptInterface
        public void resolveCityLocation(final String cityName, final boolean isSystemFallback) {
            final String url = SharpHomeLogic.buildOpenMeteoGeocodingUrl(cityName);
            if (url.isEmpty()) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (webView != null) {
                            webView.evaluateJavascript(
                                    "if(window.onCityResolveError)window.onCityResolveError('EMPTY'," + isSystemFallback + ");", null);
                        }
                    }
                });
                return;
            }
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        String resp = sslHelper.httpGetString(url);
                        JSONObject root = new JSONObject(resp);
                        JSONArray results = root.optJSONArray("results");
                        if (results == null || results.length() == 0) {
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (webView != null) {
                                        webView.evaluateJavascript(
                                                "if(window.onCityResolveError)window.onCityResolveError('NOT_FOUND'," + isSystemFallback + ");", null);
                                    }
                                }
                            });
                            return;
                        }
                        JSONObject first = results.getJSONObject(0);
                        JSONObject out = new JSONObject();
                        out.put("name", first.optString("name", SharpHomeLogic.sanitizeCityQuery(cityName)));
                        out.put("country", first.optString("country", ""));
                        out.put("countryCode", first.optString("country_code", ""));
                        out.put("admin1", first.optString("admin1", ""));
                        out.put("lat", first.getDouble("latitude"));
                        out.put("lon", first.getDouble("longitude"));
                        out.put("tz", first.optString("timezone", "auto"));
                        final String outJson = out.toString();
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (webView != null) {
                                    webView.evaluateJavascript(
                                            "if(window.onCityResolved)window.onCityResolved("
                                                    + JSONObject.quote(outJson) + "," + isSystemFallback + ");", null);
                                }
                            }
                        });
                    } catch (final Exception e) {
                        Log.e(TAG, "resolveCityLocation error for " + cityName, e);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (webView != null) {
                                    webView.evaluateJavascript(
                                            "if(window.onCityResolveError)window.onCityResolveError('NETWORK'," + isSystemFallback + ");", null);
                                }
                            }
                        });
                    }
                }
            }).start();
        }

        @JavascriptInterface
        public void fetchRandomWallpaper(String query, String label, int reqToken) {
            boolean audioBusy = mediaMonitor.isPlayingNow() || localAudioPlayer.isPlaying();
            wallpaperRepo.fetchRandomWallpaper(query, label, reqToken, audioBusy, wallpaperCallback);
        }

        @JavascriptInterface
        public void fetchLocalPhoto(int reqToken) {
            localMediaRepo.loadNextLocalPhoto(reqToken, wallpaperCallback);
        }

        @JavascriptInterface
        public String getLocalMediaSummaryJson() {
            return localMediaRepo.getSummaryJson();
        }

        @JavascriptInterface
        public boolean startLocalMusic() {
            mediaMonitor.stopAndClearActiveMedia();
            return localAudioPlayer.startIfAvailable();
        }

        @JavascriptInterface
        public void stopLocalMusic() {
            localAudioPlayer.stopAndRelease();
        }

        @JavascriptInterface
        public String startUploadServer() {
            return localUploadServer.startServer();
        }

        @JavascriptInterface
        public void stopUploadServer() {
            localUploadServer.stopServer();
        }

        @JavascriptInterface
        public String getUploadServerStatusJson() {
            return localUploadServer.getStatusJson();
        }

        @JavascriptInterface
        public void loadBackgroundImage(String cacheId, String imageUrl, String label, int reqToken) {
            wallpaperRepo.loadDirectImage(cacheId, imageUrl, label, reqToken, wallpaperCallback);
        }

        @JavascriptInterface
        public void loadOfflineCachedBackground(int reqToken) {
            wallpaperRepo.loadOfflineCachedBackground(reqToken, wallpaperCallback);
        }

        @JavascriptInterface
        public void killBackgroundApps() {
            killNonCoreBackgroundAppsAsync();
        }

        @JavascriptInterface
        public boolean launchApp(String pkg) {
            try {
                localAudioPlayer.stopAndRelease();
                mediaMonitor.stopOtherActiveMedia(pkg);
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
            } catch (Exception ignored) {}
            return arr.toString();
        }

        @JavascriptInterface
        public String getMemSummary() {
            long[] m = readMemMb();
            if (m[1] <= 0) return "";
            return "Available RAM " + m[0] + "/" + m[1] + " MB";
        }

        @JavascriptInterface
        public String getMemInfoJson() {
            long[] m = readMemMb();
            return "{\"availMb\":" + m[0] + ",\"totalMb\":" + m[1] + "}";
        }

        @JavascriptInterface
        public String getNowPlayingJson() {
            if (localAudioPlayer.isActive()) {
                return localAudioPlayer.getNowPlayingJson();
            }
            return mediaMonitor.getCachedNowPlayingJson();
        }

        @JavascriptInterface
        public void mediaPlayPause() {
            if (localAudioPlayer.isActive()) {
                localAudioPlayer.togglePlayPause();
            } else {
                mediaMonitor.togglePlayPause();
            }
        }

        @JavascriptInterface
        public void mediaNext() {
            if (localAudioPlayer.isActive()) {
                localAudioPlayer.skipNext();
            } else {
                mediaMonitor.skipNext();
            }
        }

        @JavascriptInterface
        public void mediaPrev() {
            if (localAudioPlayer.isActive()) {
                localAudioPlayer.skipPrevious();
            } else {
                mediaMonitor.skipPrevious();
            }
        }

        @JavascriptInterface
        public void mediaOpenApp() {
            if (localAudioPlayer.isActive()) {
                localAudioPlayer.stopAndRelease();
                return;
            }
            String pkg = mediaMonitor.getActivePackage();
            if (pkg != null && !pkg.isEmpty()) {
                launchApp(pkg);
            }
        }

        @JavascriptInterface
        public void enterPhotoFrameMode(int brightnessPct, boolean autoPlaySpotify) {
            powerController.enterPhotoFrameMode(brightnessPct, autoPlaySpotify);
        }

        @JavascriptInterface
        public void enterPhotoFrameModeV2(int brightnessPct, String musicSourceMode) {
            powerController.enterPhotoFrameModeWithSource(brightnessPct, musicSourceMode);
        }

        @JavascriptInterface
        public void exitPhotoFrameMode() {
            powerController.exitPhotoFrameMode();
        }

        @JavascriptInterface
        public void triggerAutoPowerOff() {
            powerController.triggerAutoPowerOff(new Runnable() {
                @Override
                public void run() {
                    killNonCoreBackgroundAppsAsync();
                }
            });
        }

        @JavascriptInterface
        public void cancelAutoPowerOff() {
            powerController.cancelAutoPowerOff();
        }

        @JavascriptInterface
        public String getAppVersionLine() {
            String ver = "1.9.1";
            try {
                ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            } catch (Exception ignored) {}
            return "Sharp Home v" + ver + " (2027-01-02)";
        }

        @JavascriptInterface
        public String getAppVersionName() {
            try {
                return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            } catch (Exception ignored) {
                return "1.9.1";
            }
        }
    }
}

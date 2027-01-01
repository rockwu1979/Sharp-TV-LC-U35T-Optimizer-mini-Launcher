package tw.rock.sharphome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Process;
import android.util.Log;
import android.webkit.WebResourceResponse;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Manages Wallhaven random wallpaper pools, Pexels fallback downloads,
 * 1080p JPEG normalization, 200-ID persistent deduplication, 10-file disk LRU cache,
 * and offline cache rotation.
 */
public class WallpaperRepository {
    public static final String LOCAL_BG_HOST = "local.sharphome";

    private static final String TAG = "SharpHome";
    private static final int MAX_CACHED_BGS = 10;
    private static final int MAX_RECENT_IDS = 200;
    private static final String PREFS_NAME = "sharphome_prefs";
    private static final String KEY_RECENT_IDS = "recent_wall_ids";

    public interface LoadCallback {
        void onLoaded(String localUrl, String label, int reqToken);
        void onError(int reqToken);
    }

    private final Context context;
    private final SslHelper sslHelper;
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final LinkedList<String> recentWallIds = new LinkedList<>();
    private final Map<String, LinkedList<String[]>> queryPools = new HashMap<>();
    private volatile String lastOfflineBgName = "";

    public WallpaperRepository(Context context, SslHelper sslHelper) {
        this.context = context.getApplicationContext();
        this.sslHelper = sslHelper;
        loadRecentWallIds();
    }

    public WebResourceResponse serveLocalAsset(String filename) {
        if (!SharpHomeLogic.isSafeCacheFilename(filename)) {
            return null;
        }
        try {
            File f = new File(context.getCacheDir(), filename);
            if (f.exists() && f.length() > 512) {
                return new WebResourceResponse("image/jpeg", null, new FileInputStream(f));
            }
        } catch (Exception e) {
            Log.e(TAG, "serveLocalAsset error: " + filename, e);
        }
        return null;
    }

    public void fetchRandomWallpaper(
            final String query,
            final String label,
            final int reqToken,
            final boolean mediaPlayingNow,
            final LoadCallback callback) {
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
                        String jsonStr = sslHelper.httpGetString(apiUrl);
                        JSONObject root = new JSONObject(jsonStr);
                        JSONArray data = root.optJSONArray("data");
                        if (data == null || data.length() == 0) {
                            callback.onError(reqToken);
                            return;
                        }

                        List<String[]> fresh = new ArrayList<>();
                        List<String[]> seen = new ArrayList<>();
                        long maxSize = mediaPlayingNow ? 2200000L : 4200000L;
                        for (int i = 0; i < data.length(); i++) {
                            JSONObject item = data.optJSONObject(i);
                            if (item == null) continue;
                            String id = item.optString("id", "").replaceAll("[^a-zA-Z0-9]", "");
                            String path = item.optString("path", "");
                            long fsize = item.optLong("file_size", 0);
                            int dimX = item.optInt("dimension_x", 0);
                            if (id.isEmpty() || path.isEmpty() || fsize > maxSize) continue;
                            // Prefer native 1080p images while audio is playing to avoid CPU decode spikes
                            if (mediaPlayingNow && dimX > 2200) continue;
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
                        callback.onError(reqToken);
                        return;
                    }

                    String[] pick = pool.removeFirst();
                    String wallId = pick[0];
                    String imgUrl = pick[1];
                    rememberWallId(wallId);
                    Log.i(TAG, "Picked random wall=" + wallId + " query=" + query + " poolLeft=" + pool.size());

                    final String fileName = "bg_wh_" + wallId + ".jpg";
                    final File target = new File(context.getCacheDir(), fileName);
                    boolean ok = downloadAndNormalizeImage(imgUrl, target);
                    if (ok) {
                        callback.onLoaded("https://" + LOCAL_BG_HOST + "/" + fileName, label, reqToken);
                    } else {
                        callback.onError(reqToken);
                    }
                } catch (Exception e) {
                    Log.e(TAG, "fetchRandomWallpaper error for query=" + query, e);
                    callback.onError(reqToken);
                }
            }
        });
    }

    public void loadDirectImage(
            final String cacheId,
            final String imageUrl,
            final String label,
            final int reqToken,
            final LoadCallback callback) {
        final String safeId = SharpHomeLogic.sanitizeCacheId(cacheId);
        final String fileName = "bg_" + safeId + ".jpg";
        final File target = new File(context.getCacheDir(), fileName);
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                if (downloadAndNormalizeImage(imageUrl, target)) {
                    callback.onLoaded("https://" + LOCAL_BG_HOST + "/" + fileName, label, reqToken);
                } else {
                    callback.onError(reqToken);
                }
            }
        });
    }

    public void loadOfflineCachedBackground(final int reqToken, final LoadCallback callback) {
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                try {
                    File[] files = context.getCacheDir().listFiles();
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
                        callback.onError(reqToken);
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
                    callback.onLoaded("https://" + LOCAL_BG_HOST + "/" + pick.getName(),
                            "🖼️ 本機快取風景（離線輪播）", reqToken);
                } catch (Exception e) {
                    callback.onError(reqToken);
                }
            }
        });
    }

    public void shutdown() {
        bgExecutor.shutdownNow();
    }

    private boolean downloadAndNormalizeImage(String imageUrl, File target) {
        if (target.exists() && target.length() > 10240) {
            target.setLastModified(System.currentTimeMillis());
            return true;
        }
        File rawTmp = new File(context.getCacheDir(), target.getName() + ".raw");
        try {
            if (!sslHelper.downloadToFile(imageUrl, rawTmp)) {
                rawTmp.delete();
                return false;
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
            Log.e(TAG, "downloadAndNormalizeImage error: " + imageUrl, e);
            rawTmp.delete();
            return false;
        }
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

            int inSample = SharpHomeLogic.computeInSampleSize(bounds.outWidth, bounds.outHeight, 2200, 1300);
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

            File tmpJpg = new File(context.getCacheDir(), target.getName() + ".jpgtmp");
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
            File[] files = context.getCacheDir().listFiles();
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
            SharedPreferences sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String saved = sp.getString(KEY_RECENT_IDS, "");
            recentWallIds.clear();
            recentWallIds.addAll(SharpHomeLogic.deserializeHistory(saved, MAX_RECENT_IDS));
        } catch (Exception ignored) {}
    }

    private void rememberWallId(String wallId) {
        SharpHomeLogic.updateRecentHistory(recentWallIds, wallId, MAX_RECENT_IDS);
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_RECENT_IDS, SharpHomeLogic.serializeHistory(recentWallIds))
                    .apply();
        } catch (Exception ignored) {}
    }
}

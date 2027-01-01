package tw.rock.sharphome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Environment;
import android.os.Process;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Discovers personal photos and local MP3/audio tracks across mounted portable SD/USB
 * volumes (/storage/<UUID>/) and internal shared storage (/sdcard/Pictures, DCIM, Music).
 * Normalizes personal photos to 1080p RGB_565 JPEG inside app cache so WebView serves them
 * safely via https://local.sharphome/ without enabling WebSettings.setAllowFileAccess(true).
 */
public class LocalMediaRepository {
    private static final String TAG = "SharpHome";
    private static final long MIN_PHOTO_BYTES = 4096L;
    private static final long MIN_AUDIO_BYTES = 16384L;
    private static final int MAX_FILES_PER_SCAN = 500;

    private final Context context;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final LinkedList<File> photoQueue = new LinkedList<>();
    private volatile String lastPhotoPath = "";

    public LocalMediaRepository(Context context) {
        this.context = context.getApplicationContext();
    }

    public List<File> scanLocalPhotos() {
        List<File> results = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (File dir : discoverMediaDirs(true)) {
            collectFiles(dir, true, 0, results, seen);
            if (results.size() >= MAX_FILES_PER_SCAN) break;
        }
        return results;
    }

    public List<File> scanLocalAudio() {
        List<File> results = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (File dir : discoverMediaDirs(false)) {
            collectFiles(dir, false, 0, results, seen);
            if (results.size() >= MAX_FILES_PER_SCAN) break;
        }
        return results;
    }

    public String getSummaryJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("photos", scanLocalPhotos().size());
            o.put("tracks", scanLocalAudio().size());
        } catch (Exception ignored) {}
        return o.toString();
    }

    public void loadNextLocalPhoto(final int reqToken, final WallpaperRepository.LoadCallback callback) {
        ioExecutor.execute(new Runnable() {
            @Override
            public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                try {
                    File pick = nextShuffledPhoto();
                    if (pick == null) {
                        callback.onError(reqToken);
                        return;
                    }
                    File target = new File(context.getCacheDir(), "local_photo_cur.jpg");
                    if (!renderTo1080pJpeg(pick, target)) {
                        callback.onError(reqToken);
                        return;
                    }
                    String niceName = SharpHomeLogic.stripFileExtension(pick.getName());
                    JSONObject meta = new JSONObject();
                    meta.put("icon", "📷");
                    meta.put("en", niceName);
                    meta.put("zh", niceName);
                    meta.put("srcType", "local");
                    String localUrl = "https://" + WallpaperRepository.LOCAL_BG_HOST
                            + "/local_photo_cur.jpg?v=" + System.currentTimeMillis();
                    callback.onLoaded(localUrl, meta.toString(), reqToken);
                } catch (Exception e) {
                    Log.e(TAG, "loadNextLocalPhoto error", e);
                    callback.onError(reqToken);
                }
            }
        });
    }

    public void shutdown() {
        ioExecutor.shutdownNow();
    }

    /**
     * Resolves the best writable target directory for LAN HTTP uploads.
     * Priority:
     *   1. Portable SD/USB root Pictures or Music (/storage/<UUID>/Pictures) if writable
     *   2. Portable SD/USB app-specific media dir (/storage/<UUID>/Android/data/<pkg>/files/Pictures)
     *   3. Internal shared storage (/sdcard/Pictures/SharpHome or /sdcard/Music/SharpHome)
     */
    public File resolveWritableMediaDir(boolean forPhotos) {
        String subName = forPhotos ? "Pictures" : "Music";
        String envType = forPhotos ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_MUSIC;

        // 1. Try portable SD/USB standard public folder first
        File storageRoot = new File("/storage");
        File[] volumes = storageRoot.listFiles();
        if (volumes != null) {
            for (File vol : volumes) {
                if (!vol.isDirectory()) continue;
                String name = vol.getName();
                if ("emulated".equals(name) || "self".equals(name)
                        || "sdcard".equals(name) || "sdcard0".equals(name)) {
                    continue;
                }
                File cand = new File(vol, subName);
                if (ensureWritableDir(cand)) {
                    return cand;
                }
            }
        }

        // 2. Try portable SD/USB app-specific external files dir (index >= 1 in getExternalFilesDirs)
        try {
            File[] appDirs = context.getExternalFilesDirs(envType);
            if (appDirs != null) {
                for (int i = 1; i < appDirs.length; i++) {
                    if (appDirs[i] != null && ensureWritableDir(appDirs[i])) {
                        return appDirs[i];
                    }
                }
            }
        } catch (Exception ignored) {}

        // 3. Fallback to internal shared storage
        File internal = Environment.getExternalStorageDirectory();
        if (internal != null) {
            File cand = new File(new File(internal, subName), "SharpHome");
            if (ensureWritableDir(cand)) {
                return cand;
            }
        }

        // 4. Last-resort internal app external files dir
        try {
            File fallback = context.getExternalFilesDir(envType);
            if (fallback != null && ensureWritableDir(fallback)) {
                return fallback;
            }
        } catch (Exception ignored) {}
        return null;
    }

    public boolean isPortableSdDir(File dir) {
        if (dir == null) return false;
        String p = dir.getAbsolutePath();
        return p.startsWith("/storage/") && !p.startsWith("/storage/emulated") && !p.startsWith("/storage/self");
    }

    public synchronized void clearPhotoQueue() {
        photoQueue.clear();
    }

    private boolean ensureWritableDir(File dir) {
        if (dir == null) return false;
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                return false;
            }
            if (!dir.isDirectory()) return false;
            File probe = new File(dir, ".sharphome_write_probe");
            try (FileOutputStream fos = new FileOutputStream(probe)) {
                fos.write(1);
                fos.flush();
            }
            probe.delete();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private synchronized File nextShuffledPhoto() {
        if (photoQueue.isEmpty()) {
            List<File> all = scanLocalPhotos();
            if (all.isEmpty()) return null;
            Collections.shuffle(all, random);
            // Avoid immediately repeating the previous cycle's last photo when >= 2 photos exist
            if (all.size() > 1 && all.get(0).getAbsolutePath().equals(lastPhotoPath)) {
                File first = all.remove(0);
                all.add(first);
            }
            photoQueue.addAll(all);
        }
        while (!photoQueue.isEmpty()) {
            File f = photoQueue.removeFirst();
            if (f.exists() && f.isFile() && f.canRead() && f.length() >= MIN_PHOTO_BYTES) {
                lastPhotoPath = f.getAbsolutePath();
                return f;
            }
        }
        return null;
    }

    private List<File> discoverMediaDirs(boolean forPhotos) {
        List<File> dirs = new ArrayList<>();
        String[] subNames = forPhotos
                ? new String[] { "Pictures", "DCIM", "Photo", "Photos" }
                : new String[] { "Music", "MP3", "Audio" };

        // 1. Portable SD cards / USB drives mounted under /storage/<UUID>
        File storageRoot = new File("/storage");
        File[] volumes = storageRoot.listFiles();
        if (volumes != null) {
            for (File vol : volumes) {
                if (!vol.isDirectory()) continue;
                String name = vol.getName();
                if ("emulated".equals(name) || "self".equals(name)
                        || "sdcard".equals(name) || "sdcard0".equals(name)) {
                    continue;
                }
                for (String sub : subNames) {
                    File cand = new File(vol, sub);
                    if (cand.isDirectory() && cand.canRead()) {
                        dirs.add(cand);
                    }
                }
                // Also inspect files placed directly in portable SD root (depth 0 only handled below)
                if (vol.canRead()) {
                    dirs.add(vol);
                }
            }
        }

        // 1b. App-specific media folders on external SD/USB & internal storage (always writable on Android 6 without SAF)
        String envType = forPhotos ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_MUSIC;
        try {
            File[] appDirs = context.getExternalFilesDirs(envType);
            if (appDirs != null) {
                for (File d : appDirs) {
                    if (d != null && d.isDirectory() && d.canRead()) {
                        dirs.add(d);
                    }
                }
            }
        } catch (Exception ignored) {}

        // 2. Internal shared storage (/sdcard/Pictures, DCIM, Music)
        File internal = Environment.getExternalStorageDirectory();
        if (internal != null && internal.isDirectory()) {
            for (String sub : subNames) {
                File cand = new File(internal, sub);
                if (cand.isDirectory() && cand.canRead()) {
                    dirs.add(cand);
                }
            }
        }
        return dirs;
    }

    private void collectFiles(File dir, boolean forPhotos, int depth, List<File> out, Set<String> seen) {
        if (dir == null || !dir.isDirectory() || depth > 2 || out.size() >= MAX_FILES_PER_SCAN) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        boolean isPortableRoot = (dir.getParentFile() != null && "/storage".equals(dir.getParentFile().getAbsolutePath()));
        for (File f : children) {
            if (out.size() >= MAX_FILES_PER_SCAN) break;
            String name = f.getName();
            if (name.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (isPortableRoot) continue; // Already explicitly added known subdirs on SD root
                if ("Android".equalsIgnoreCase(name) || "LOST.DIR".equalsIgnoreCase(name)) continue;
                collectFiles(f, forPhotos, depth + 1, out, seen);
            } else if (f.isFile() && f.canRead()) {
                boolean match = forPhotos
                        ? (SharpHomeLogic.isSupportedPhotoFilename(name) && f.length() >= MIN_PHOTO_BYTES)
                        : (SharpHomeLogic.isSupportedAudioFilename(name) && f.length() >= MIN_AUDIO_BYTES);
                if (match) {
                    String key = f.getAbsolutePath();
                    if (seen.add(key)) {
                        out.add(f);
                    }
                }
            }
        }
    }

    private boolean renderTo1080pJpeg(File srcFile, File target) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(srcFile.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;

            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = SharpHomeLogic.computeInSampleSize(bounds.outWidth, bounds.outHeight, 2200, 1300);
            decodeOpts.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap bmp = BitmapFactory.decodeFile(srcFile.getAbsolutePath(), decodeOpts);
            if (bmp == null) return false;

            Bitmap finalBmp = bmp;
            if (bmp.getWidth() > 1920 || bmp.getHeight() > 1080) {
                float scale = Math.min(1920f / bmp.getWidth(), 1080f / bmp.getHeight());
                int nw = Math.max(1, Math.round(bmp.getWidth() * scale));
                int nh = Math.max(1, Math.round(bmp.getHeight() * scale));
                finalBmp = Bitmap.createScaledBitmap(bmp, nw, nh, true);
                if (finalBmp != bmp) bmp.recycle();
            }

            File tmpJpg = new File(context.getCacheDir(), target.getName() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmpJpg)) {
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                fos.flush();
            }
            finalBmp.recycle();

            if (tmpJpg.length() > 1024) {
                if (target.exists()) target.delete();
                return tmpJpg.renameTo(target);
            }
            tmpJpg.delete();
            return false;
        } catch (Throwable t) {
            Log.e(TAG, "renderTo1080pJpeg error: " + srcFile.getName(), t);
            return false;
        }
    }
}

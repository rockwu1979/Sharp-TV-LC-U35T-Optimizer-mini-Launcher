package tw.rock.sharphome;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

/**
 * Pure Java helper logic with zero Android framework dependencies,
 * allowing direct unit testing on standard JDK without an emulator.
 */
public final class SharpHomeLogic {
    private SharpHomeLogic() {}

    /**
     * Validates local cached wallpaper / media art filenames served by WebView interception.
     * Prevents directory traversal (../, \, null bytes) and unexpected extensions.
     */
    public static boolean isSafeCacheFilename(String filename) {
        if (filename == null || filename.isEmpty() || filename.length() > 128) {
            return false;
        }
        return filename.matches("[a-zA-Z0-9_\\-]+\\.jpg");
    }

    /**
     * Sanitizes an arbitrary cache identifier into filename-safe characters.
     */
    public static String sanitizeCacheId(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[^a-zA-Z0-9_\\-]", "");
    }

    /**
     * Clamps photo-frame brightness percentage (0..100) into safe Android WindowManager
     * screenBrightness range [0.05f, 1.0f] so the screen never becomes completely invisible.
     */
    public static float clampBrightnessFraction(int brightnessPct) {
        return Math.max(0.05f, Math.min(1.0f, brightnessPct / 100.0f));
    }

    /**
     * Updates an LRU history list in place: moves existing ID to tail, appends new ID,
     * and evicts oldest entries beyond maxSize.
     */
    public static void updateRecentHistory(LinkedList<String> list, String id, int maxSize) {
        if (list == null || id == null || id.isEmpty() || maxSize <= 0) return;
        list.remove(id);
        list.addLast(id);
        while (list.size() > maxSize) {
            list.removeFirst();
        }
    }

    public static String serializeHistory(List<String> list) {
        if (list == null || list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            String item = list.get(i);
            if (item == null || item.isEmpty()) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(item);
        }
        return sb.toString();
    }

    public static List<String> deserializeHistory(String csv, int maxSize) {
        List<String> out = new ArrayList<>();
        if (csv == null || csv.isEmpty() || maxSize <= 0) return out;
        for (String part : csv.split(",")) {
            String id = part.trim();
            if (!id.isEmpty() && !out.contains(id)) {
                out.add(id);
            }
        }
        if (out.size() > maxSize) {
            return new ArrayList<>(out.subList(out.size() - maxSize, out.size()));
        }
        return out;
    }

    /**
     * Computes power-of-two BitmapFactory inSampleSize so decoded dimensions stay within budget.
     */
    public static int computeInSampleSize(int width, int height, int maxWidth, int maxHeight) {
        if (width <= 0 || height <= 0 || maxWidth <= 0 || maxHeight <= 0) return 1;
        int inSample = 1;
        while ((width / inSample) > maxWidth || (height / inSample) > maxHeight) {
            inSample *= 2;
        }
        return inSample;
    }

    /**
     * Returns true if a package must never be killed by the one-click RAM cleaner.
     */
    public static boolean isProtectedCorePackage(String pkg, String selfPkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        if (selfPkg != null && pkg.equals(selfPkg)) return true;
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

    /**
     * Parses a /proc/meminfo line such as "MemTotal:        1370620 kB" into kilobytes.
     */
    public static long parseProcMeminfoLineKb(String line) {
        if (line == null) return 0L;
        String[] parts = line.trim().split("\\s+");
        if (parts.length >= 2) {
            try {
                return Long.parseLong(parts[1]);
            } catch (NumberFormatException ignored) {}
        }
        return 0L;
    }

    public static long computeAvailableMemMb(long freeKb, long cachedKb, long buffersKb) {
        long sum = Math.max(0L, freeKb) + Math.max(0L, cachedKb) + Math.max(0L, buffersKb);
        return sum / 1024L;
    }

    /**
     * Detects Spotify TV ghost-playing state (MediaSession reports PLAYING past 3s,
     * while AudioFlinger has no active music stream).
     */
    public static boolean isGhostPlaying(boolean stateIsPlaying, boolean isBuffering, boolean audioActive, long positionMs) {
        return stateIsPlaying && !isBuffering && !audioActive && positionMs > 3000L;
    }

    /**
     * Computes live interpolated playback position clamped to [0, durationMs] when duration is known.
     */
    public static long computeInterpolatedPositionMs(
            long basePosMs, long lastUpdateElapsedMs, long nowElapsedMs,
            float speed, long durationMs, boolean isPlaying) {
        long pos = Math.max(0L, basePosMs);
        if (isPlaying && lastUpdateElapsedMs > 0L && speed > 0f) {
            long elapsed = Math.max(0L, nowElapsedMs - lastUpdateElapsedMs);
            pos = pos + (long) (elapsed * speed);
        }
        if (durationMs > 0L && pos > durationMs) {
            pos = durationMs;
        }
        return Math.max(0L, pos);
    }
}

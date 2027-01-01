package tw.rock.sharphome;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure Java helper logic with zero Android framework dependencies,
 * allowing direct unit testing on standard JDK without an emulator.
 */
public final class SharpHomeLogic {
    private SharpHomeLogic() {}

    public static final class LocationPreset {
        public final String cityEn;
        public final String cityZh;
        public final double lat;
        public final double lon;
        public final String tzId;
        public final boolean needsGeocode;

        public LocationPreset(String cityEn, String cityZh, double lat, double lon, String tzId, boolean needsGeocode) {
            this.cityEn = cityEn;
            this.cityZh = cityZh;
            this.lat = lat;
            this.lon = lon;
            this.tzId = tzId;
            this.needsGeocode = needsGeocode;
        }
    }

    private static final Map<String, LocationPreset> TZ_PRESETS;
    static {
        Map<String, LocationPreset> m = new HashMap<>();
        m.put("Asia/Taipei", new LocationPreset("Taipei", "台北市", 25.0330, 121.5654, "Asia/Taipei", false));
        m.put("Asia/Tokyo", new LocationPreset("Tokyo", "東京", 35.6762, 139.6503, "Asia/Tokyo", false));
        m.put("Asia/Seoul", new LocationPreset("Seoul", "首爾", 37.5665, 126.9780, "Asia/Seoul", false));
        m.put("Asia/Hong_Kong", new LocationPreset("Hong Kong", "香港", 22.3193, 114.1694, "Asia/Hong_Kong", false));
        m.put("Asia/Macau", new LocationPreset("Macau", "澳門", 22.1987, 113.5439, "Asia/Macau", false));
        m.put("Asia/Singapore", new LocationPreset("Singapore", "新加坡", 1.3521, 103.8198, "Asia/Singapore", false));
        m.put("Asia/Kuala_Lumpur", new LocationPreset("Kuala Lumpur", "吉隆坡", 3.1390, 101.6869, "Asia/Kuala_Lumpur", false));
        m.put("Asia/Bangkok", new LocationPreset("Bangkok", "曼谷", 13.7563, 100.5018, "Asia/Bangkok", false));
        m.put("Asia/Ho_Chi_Minh", new LocationPreset("Ho Chi Minh City", "胡志明市", 10.8231, 106.6297, "Asia/Ho_Chi_Minh", false));
        m.put("Asia/Manila", new LocationPreset("Manila", "馬尼拉", 14.5995, 120.9842, "Asia/Manila", false));
        m.put("Asia/Jakarta", new LocationPreset("Jakarta", "雅加達", -6.2088, 106.8456, "Asia/Jakarta", false));
        m.put("Asia/Shanghai", new LocationPreset("Shanghai", "上海", 31.2304, 121.4737, "Asia/Shanghai", false));
        m.put("Asia/Kolkata", new LocationPreset("New Delhi", "新德里", 28.6139, 77.2090, "Asia/Kolkata", false));
        m.put("Asia/Dubai", new LocationPreset("Dubai", "杜拜", 25.2048, 55.2708, "Asia/Dubai", false));
        m.put("Australia/Sydney", new LocationPreset("Sydney", "雪梨", -33.8688, 151.2093, "Australia/Sydney", false));
        m.put("Australia/Melbourne", new LocationPreset("Melbourne", "墨爾本", -37.8136, 144.9631, "Australia/Melbourne", false));
        m.put("Pacific/Auckland", new LocationPreset("Auckland", "奧克蘭", -36.8485, 174.7633, "Pacific/Auckland", false));
        m.put("Europe/London", new LocationPreset("London", "倫敦", 51.5074, -0.1278, "Europe/London", false));
        m.put("Europe/Paris", new LocationPreset("Paris", "巴黎", 48.8566, 2.3522, "Europe/Paris", false));
        m.put("Europe/Berlin", new LocationPreset("Berlin", "柏林", 52.5200, 13.4050, "Europe/Berlin", false));
        m.put("Europe/Amsterdam", new LocationPreset("Amsterdam", "阿姆斯特丹", 52.3676, 4.9041, "Europe/Amsterdam", false));
        m.put("Europe/Zurich", new LocationPreset("Zurich", "蘇黎世", 47.3769, 8.5417, "Europe/Zurich", false));
        m.put("Europe/Rome", new LocationPreset("Rome", "羅馬", 41.9028, 12.4964, "Europe/Rome", false));
        m.put("Europe/Madrid", new LocationPreset("Madrid", "馬德里", 40.4168, -3.7038, "Europe/Madrid", false));
        m.put("America/New_York", new LocationPreset("New York", "紐約", 40.7128, -74.0060, "America/New_York", false));
        m.put("America/Chicago", new LocationPreset("Chicago", "芝加哥", 41.8781, -87.6298, "America/Chicago", false));
        m.put("America/Denver", new LocationPreset("Denver", "丹佛", 39.7392, -104.9903, "America/Denver", false));
        m.put("America/Los_Angeles", new LocationPreset("Los Angeles", "洛杉磯", 34.0522, -118.2437, "America/Los_Angeles", false));
        m.put("America/Toronto", new LocationPreset("Toronto", "多倫多", 43.6532, -79.3832, "America/Toronto", false));
        m.put("America/Vancouver", new LocationPreset("Vancouver", "溫哥華", 49.2827, -123.1207, "America/Vancouver", false));
        m.put("America/Sao_Paulo", new LocationPreset("Sao Paulo", "聖保羅", -23.5505, -46.6333, "America/Sao_Paulo", false));
        TZ_PRESETS = Collections.unmodifiableMap(m);
    }

    /**
     * Resolves a default weather city from the Android system IANA timezone ID (no location permission needed).
     * For unknown IANA zones (e.g. "Europe/Prague"), extracts "Prague" and marks needsGeocode=true.
     */
    public static LocationPreset resolveDefaultLocationFromTimeZone(String tzId) {
        if (tzId != null) {
            String trimmed = tzId.trim();
            LocationPreset exact = TZ_PRESETS.get(trimmed);
            if (exact != null) {
                return exact;
            }
            int slash = trimmed.lastIndexOf('/');
            if (slash > 0 && slash < trimmed.length() - 1) {
                String extracted = sanitizeCityQuery(trimmed.substring(slash + 1).replace('_', ' '));
                if (!extracted.isEmpty() && !extracted.equalsIgnoreCase("UTC") && !extracted.equalsIgnoreCase("GMT")) {
                    return new LocationPreset(extracted, extracted, 25.0330, 121.5654, trimmed, true);
                }
            }
        }
        return new LocationPreset("Taipei", "台北市", 25.0330, 121.5654, "Asia/Taipei", false);
    }

    /**
     * Sanitizes user-entered English city name queries (letters, spaces, hyphens, commas, apostrophes).
     */
    public static String sanitizeCityQuery(String raw) {
        if (raw == null) return "";
        String cleaned = raw.replaceAll("[^a-zA-Z0-9\\s,\\-']", " ").replaceAll("\\s+", " ").trim();
        if (cleaned.length() > 60) {
            cleaned = cleaned.substring(0, 60).trim();
        }
        return cleaned;
    }

    /**
     * Builds Open-Meteo weather forecast URL for any latitude/longitude and timezone.
     */
    public static String buildOpenMeteoWeatherUrl(double lat, double lon, String tzId) {
        double safeLat = Math.max(-90.0, Math.min(90.0, lat));
        double safeLon = Math.max(-180.0, Math.min(180.0, lon));
        String tz = (tzId != null && !tzId.trim().isEmpty()) ? tzId.trim() : "auto";
        String encTz;
        try {
            encTz = URLEncoder.encode(tz, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            encTz = "auto";
        }
        return String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                        + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m"
                        + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                        + "&timezone=%s&forecast_days=7",
                safeLat, safeLon, encTz);
    }

    /**
     * Builds Open-Meteo public geocoding search URL for an English city name.
     */
    public static String buildOpenMeteoGeocodingUrl(String cityName) {
        String safe = sanitizeCityQuery(cityName);
        if (safe.isEmpty()) return "";
        try {
            return "https://geocoding-api.open-meteo.com/v1/search?name="
                    + URLEncoder.encode(safe, "UTF-8")
                    + "&count=1&language=en&format=json";
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    /**
     * Checks whether a colon-separated Android secure setting (e.g. enabled_accessibility_services)
     * contains the exact service component entry. Used by BootReceiver to stay inert after -KeepApp restore.
     */
    public static boolean isServiceEnabledInColonList(String colonList, String targetComponent) {
        if (colonList == null || colonList.isEmpty() || targetComponent == null || targetComponent.isEmpty()) {
            return false;
        }
        for (String item : colonList.split(":")) {
            if (targetComponent.equals(item.trim())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns true only for HTTPS URLs (blocks cleartext http://, file://, javascript:, etc.).
     */
    public static boolean isHttpsUrl(String url) {
        if (url == null) return false;
        String trimmed = url.trim();
        return trimmed.length() > 8 && trimmed.regionMatches(true, 0, "https://", 0, 8);
    }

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

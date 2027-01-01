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
     * Checks whether a filename is a supported non-hidden local image for Photo Frame mode.
     */
    public static boolean isSupportedPhotoFilename(String name) {
        if (name == null || name.isEmpty() || name.startsWith(".")) return false;
        String low = name.toLowerCase(Locale.US);
        return low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".png") || low.endsWith(".webp");
    }

    /**
     * Checks whether a filename is a supported non-hidden local audio track for Photo Frame mode.
     */
    public static boolean isSupportedAudioFilename(String name) {
        if (name == null || name.isEmpty() || name.startsWith(".")) return false;
        String low = name.toLowerCase(Locale.US);
        return low.endsWith(".mp3") || low.endsWith(".m4a") || low.endsWith(".flac")
                || low.endsWith(".ogg") || low.endsWith(".wav");
    }

    /**
     * Strips the trailing file extension for cleaner track/photo display labels.
     */
    public static String stripFileExtension(String name) {
        if (name == null) return "";
        String t = name.trim();
        int dot = t.lastIndexOf('.');
        if (dot > 0) {
            return t.substring(0, dot).trim();
        }
        return t;
    }

    /**
     * Decides whether the next Photo Frame slide should pick a local personal photo
     * under sourceMode ("mixed" | "local" | "online").
     */
    public static boolean shouldPickLocalPhoto(String sourceMode, boolean hasLocalPhotos, int turnIndex) {
        if (!hasLocalPhotos) return false;
        if ("local".equals(sourceMode)) return true;
        if ("online".equals(sourceMode)) return false;
        // Default "mixed": alternate local personal photos and online scenic wallpapers
        return (Math.abs(turnIndex) % 2) == 0;
    }

    /**
     * Sanitizes a user-uploaded filename from the LAN QR uploader:
     * strips directory paths, traversal tokens, control characters, and leading dots,
     * preserves CJK/Unicode display names, and caps length at 120 chars.
     */
    public static String sanitizeUploadFilename(String rawName) {
        if (rawName == null) return "";
        String name = rawName.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7F) continue;
            if (c == '/' || c == '\\' || c == ':' || c == '*' || c == '?'
                    || c == '"' || c == '<' || c == '>' || c == '|') {
                sb.append('_');
            } else {
                sb.append(c);
            }
        }
        String cleaned = sb.toString().trim();
        while (cleaned.startsWith(".")) {
            cleaned = cleaned.substring(1).trim();
        }
        if (cleaned.isEmpty() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return "";
        }
        if (cleaned.length() > 120) {
            int dot = cleaned.lastIndexOf('.');
            if (dot > 0 && cleaned.length() - dot <= 10) {
                String ext = cleaned.substring(dot);
                cleaned = cleaned.substring(0, 120 - ext.length()) + ext;
            } else {
                cleaned = cleaned.substring(0, 120);
            }
        }
        return cleaned;
    }

    /**
     * Constant-time string comparison for LAN upload session tokens.
     */
    public static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        int lenA = a.length();
        int lenB = b.length();
        int diff = lenA ^ lenB;
        int min = Math.min(lenA, lenB);
        for (int i = 0; i < min; i++) {
            diff |= a.charAt(i) ^ b.charAt(i);
        }
        return diff == 0 && lenA > 0;
    }

    /**
     * Parses YouTube / SmartTube localized view-count strings into a numeric count so Photo Frame
     * SmartTube Music mode can prioritize the highest-viewed track visible on screen.
     * Supports Traditional/Simplified Chinese ("27萬", "1.2億", "觀看次數：50萬次") and English
     * ("1.5M views", "850K", "12,345 views"). Returns -1 if no view-count number is found.
     */
    public static long parseViewCountFromText(String text) {
        if (text == null || text.isEmpty()) return -1L;
        String s = text.replace(",", "").trim();
        // Skip durations like "3:45" or "1:03:36" and relative dates like "2 天前" / "3 years ago"
        if (s.matches("^\\d{1,2}:\\d{2}(:\\d{2})?$")) return -1L;

        // Match number + unit (萬/万/億/亿/K/M/B) first
        java.util.regex.Pattern unitPat = java.util.regex.Pattern.compile(
                "(\\d+(?:\\.\\d+)?)\\s*(億|亿|萬|万|[KMBkmb])(?:\\b|次|觀看|观看|\\s|$)");
        java.util.regex.Matcher m = unitPat.matcher(s);
        long best = -1L;
        while (m.find()) {
            try {
                double val = Double.parseDouble(m.group(1));
                String u = m.group(2);
                double mult = 1.0;
                if ("億".equals(u) || "亿".equals(u)) mult = 100_000_000.0;
                else if ("萬".equals(u) || "万".equals(u)) mult = 10_000.0;
                else if ("B".equalsIgnoreCase(u)) mult = 1_000_000_000.0;
                else if ("M".equalsIgnoreCase(u)) mult = 1_000_000.0;
                else if ("K".equalsIgnoreCase(u)) mult = 1_000.0;
                long parsed = Math.round(val * mult);
                if (parsed > best) best = parsed;
            } catch (NumberFormatException ignored) {}
        }
        if (best >= 0L) return best;

        // Match explicit plain view counts like "觀看次數：9850次" or "9850 views"
        java.util.regex.Pattern plainPat = java.util.regex.Pattern.compile(
                "(?:觀看次數[:：\\s]*|观看次数[:：\\s]*)(\\d+)|(\\d+)\\s*(?:次觀看|次观看|views?\\b)",
                java.util.regex.Pattern.CASE_INSENSITIVE);
        java.util.regex.Matcher pm = plainPat.matcher(s);
        if (pm.find()) {
            String num = pm.group(1) != null ? pm.group(1) : pm.group(2);
            try {
                return Long.parseLong(num);
            } catch (NumberFormatException ignored) {}
        }
        return -1L;
    }

    /**
     * Normalizes a captured Android SCREEN_OFF_TIMEOUT value (ms) into a safe finite timeout
     * to restore when leaving Sharp Home (onPause). Rejects sentinel values like Integer.MAX_VALUE
     * (never sleep) or 10s auto-power-off trigger values, falling back to 20 minutes (1,200,000 ms).
     */
    public static int sanitizeBackgroundScreenTimeoutMs(int rawTimeoutMs) {
        final int DEFAULT_STOCK_TIMEOUT_MS = 20 * 60 * 1000; // 20 min Android TV default
        final int MIN_SAFE_MS = 60 * 1000;                   // >= 1 min (ignores 10s sleep trigger)
        final int MAX_SAFE_MS = 4 * 60 * 60 * 1000;          // <= 4 hours (ignores MAX_VALUE / never)
        if (rawTimeoutMs >= MIN_SAFE_MS && rawTimeoutMs <= MAX_SAFE_MS) {
            return rawTimeoutMs;
        }
        return DEFAULT_STOCK_TIMEOUT_MS;
    }

    /**
     * Resolves a safe finite Android TV sleep_timeout (ms) when leaving Sharp Home (onPause),
     * so idling in another app or HDMI input can still enter standby instead of staying awake forever.
     */
    public static int resolveBackgroundSleepTimeoutMs(int rawSleepTimeoutMs, int fallbackScreenTimeoutMs) {
        final int MIN_SAFE_MS = 60 * 1000;
        final int MAX_SAFE_MS = 4 * 60 * 60 * 1000;
        if (rawSleepTimeoutMs >= MIN_SAFE_MS && rawSleepTimeoutMs <= MAX_SAFE_MS) {
            return rawSleepTimeoutMs;
        }
        return sanitizeBackgroundScreenTimeoutMs(fallbackScreenTimeoutMs);
    }

    /**
     * Returns true once failed PIN attempts on the LAN QR upload server reach or exceed maxFailures,
     * triggering immediate server shutdown to block brute-force guessing.
     */
    public static boolean shouldLockOutUploadServer(int failedAttempts, int maxFailures) {
        return maxFailures > 0 && failedAttempts >= maxFailures;
    }

    /**
     * Returns true ONLY if candidateCanonicalPath is explicitly present in the set of files
     * uploaded by Sharp Home's QR upload server (protecting pre-existing camera/SD files).
     */
    public static boolean isPathAllowedForQrDelete(String candidateCanonicalPath, java.util.Set<String> trackedCanonicalPaths) {
        if (candidateCanonicalPath == null || candidateCanonicalPath.isEmpty()
                || trackedCanonicalPaths == null || trackedCanonicalPaths.isEmpty()) {
            return false;
        }
        return trackedCanonicalPaths.contains(candidateCanonicalPath);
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

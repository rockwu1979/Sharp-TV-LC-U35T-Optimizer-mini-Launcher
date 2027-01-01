import tw.rock.sharphome.SharpHomeLogic;

import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;

/**
 * Standalone zero-dependency unit tests for SharpHomeLogic.
 * Run via tests/run_tests.ps1 using standard JDK 8+ (javac + java).
 */
public class SharpHomeLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("  [PASS] " + name);
        } else {
            failed++;
            System.err.println("  [FAIL] " + name);
        }
    }

    public static void main(String[] args) {
        System.out.println("=== Java Unit Tests: SharpHomeLogic ===");

        // 1. Safe cache filename validation (path traversal defense)
        check("safe filename: bg_wh_abc123.jpg", SharpHomeLogic.isSafeCacheFilename("bg_wh_abc123.jpg"));
        check("safe filename: media_art.jpg", SharpHomeLogic.isSafeCacheFilename("media_art.jpg"));
        check("reject traversal: ../passwd.jpg", !SharpHomeLogic.isSafeCacheFilename("../passwd.jpg"));
        check("reject slash: sub/bg.jpg", !SharpHomeLogic.isSafeCacheFilename("sub/bg.jpg"));
        check("reject backslash: sub\\bg.jpg", !SharpHomeLogic.isSafeCacheFilename("sub\\bg.jpg"));
        check("reject non-jpg: index.html", !SharpHomeLogic.isSafeCacheFilename("index.html"));
        check("reject null/empty", !SharpHomeLogic.isSafeCacheFilename(null) && !SharpHomeLogic.isSafeCacheFilename(""));
        StringBuilder tooLong = new StringBuilder();
        for (int i = 0; i < 130; i++) tooLong.append('a');
        tooLong.append(".jpg");
        check("reject oversized filename", !SharpHomeLogic.isSafeCacheFilename(tooLong.toString()));

        // 2. Cache ID sanitization
        check("sanitizeCacheId strips traversal", "pexels_01".equals(SharpHomeLogic.sanitizeCacheId("../pexels_01/!@#")));
        check("sanitizeCacheId handles null", "".equals(SharpHomeLogic.sanitizeCacheId(null)));

        // 3. Photo-frame brightness clamp
        check("brightness -10 -> 0.05", Math.abs(SharpHomeLogic.clampBrightnessFraction(-10) - 0.05f) < 0.0001f);
        check("brightness 0 -> 0.05", Math.abs(SharpHomeLogic.clampBrightnessFraction(0) - 0.05f) < 0.0001f);
        check("brightness 20 -> 0.20", Math.abs(SharpHomeLogic.clampBrightnessFraction(20) - 0.20f) < 0.0001f);
        check("brightness 100 -> 1.00", Math.abs(SharpHomeLogic.clampBrightnessFraction(100) - 1.0f) < 0.0001f);
        check("brightness 200 -> 1.00", Math.abs(SharpHomeLogic.clampBrightnessFraction(200) - 1.0f) < 0.0001f);

        // 4. Recent wallpaper LRU history & CSV persistence
        LinkedList<String> hist = new LinkedList<>();
        SharpHomeLogic.updateRecentHistory(hist, "a", 3);
        SharpHomeLogic.updateRecentHistory(hist, "b", 3);
        SharpHomeLogic.updateRecentHistory(hist, "c", 3);
        SharpHomeLogic.updateRecentHistory(hist, "d", 3);
        check("LRU evicts oldest entry", hist.equals(Arrays.asList("b", "c", "d")));
        SharpHomeLogic.updateRecentHistory(hist, "b", 3);
        check("LRU moves existing entry to tail", hist.equals(Arrays.asList("c", "d", "b")));
        String csv = SharpHomeLogic.serializeHistory(hist);
        check("serializeHistory matches", "c,d,b".equals(csv));
        List<String> restored = SharpHomeLogic.deserializeHistory("x, ,y,y,z,w", 3);
        check("deserializeHistory deduplicates & caps", restored.equals(Arrays.asList("y", "z", "w")));

        // 5. Image downsampling ratio
        check("inSampleSize 1920x1080 -> 1", SharpHomeLogic.computeInSampleSize(1920, 1080, 2200, 1300) == 1);
        check("inSampleSize 3840x2160 -> 2", SharpHomeLogic.computeInSampleSize(3840, 2160, 2200, 1300) == 2);
        check("inSampleSize 7680x4320 -> 4", SharpHomeLogic.computeInSampleSize(7680, 4320, 2200, 1300) == 4);
        check("inSampleSize invalid 0 -> 1", SharpHomeLogic.computeInSampleSize(0, -1, 2200, 1300) == 1);

        // 6. Core package protection for RAM cleaner
        check("protects self package", SharpHomeLogic.isProtectedCorePackage("tw.rock.sharphome", "tw.rock.sharphome"));
        check("protects Sharp system pkg", SharpHomeLogic.isProtectedCorePackage("jp.co.sharp.av.android.smartcentral", "tw.rock.sharphome"));
        check("protects MediaTek pkg", SharpHomeLogic.isProtectedCorePackage("com.mediatek.tv", "tw.rock.sharphome"));
        check("allows killing Spotify", !SharpHomeLogic.isProtectedCorePackage("com.spotify.tv.android", "tw.rock.sharphome"));
        check("allows killing SmartTube", !SharpHomeLogic.isProtectedCorePackage("org.smarttube.stable", "tw.rock.sharphome"));

        // 7. /proc/meminfo parsing
        check("parseProcMeminfoLineKb valid", SharpHomeLogic.parseProcMeminfoLineKb("MemTotal:        1370620 kB") == 1370620L);
        check("parseProcMeminfoLineKb invalid", SharpHomeLogic.parseProcMeminfoLineKb("corrupted") == 0L);
        check("computeAvailableMemMb", SharpHomeLogic.computeAvailableMemMb(102400, 204800, 10240) == 310L);

        // 8. Ghost-playing detection & position interpolation
        check("ghost playing detected when silent past 3s", SharpHomeLogic.isGhostPlaying(true, false, false, 5000L));
        check("not ghost playing during initial 3s", !SharpHomeLogic.isGhostPlaying(true, false, false, 2000L));
        check("not ghost playing while buffering", !SharpHomeLogic.isGhostPlaying(true, true, false, 8000L));
        check("not ghost playing when audio active", !SharpHomeLogic.isGhostPlaying(true, false, true, 12000L));
        check("interpolated pos advances", SharpHomeLogic.computeInterpolatedPositionMs(10000L, 1000L, 6000L, 1.0f, 60000L, true) == 15000L);
        check("interpolated pos clamps to duration", SharpHomeLogic.computeInterpolatedPositionMs(55000L, 1000L, 20000L, 1.0f, 60000L, true) == 60000L);
        check("interpolated pos static when paused", SharpHomeLogic.computeInterpolatedPositionMs(10000L, 1000L, 6000L, 1.0f, 60000L, false) == 10000L);

        // 9. Timezone default location & custom English city query helpers (v1.8.0)
        SharpHomeLogic.LocationPreset tzTp = SharpHomeLogic.resolveDefaultLocationFromTimeZone("Asia/Taipei");
        check("tz Asia/Taipei -> Taipei without geocode", "Taipei".equals(tzTp.cityEn) && !tzTp.needsGeocode);
        SharpHomeLogic.LocationPreset tzNy = SharpHomeLogic.resolveDefaultLocationFromTimeZone("America/New_York");
        check("tz America/New_York -> New York without geocode", "New York".equals(tzNy.cityEn) && !tzNy.needsGeocode);
        SharpHomeLogic.LocationPreset tzPrague = SharpHomeLogic.resolveDefaultLocationFromTimeZone("Europe/Prague");
        check("tz Europe/Prague -> Prague with needsGeocode=true", "Prague".equals(tzPrague.cityEn) && tzPrague.needsGeocode);
        SharpHomeLogic.LocationPreset tzNull = SharpHomeLogic.resolveDefaultLocationFromTimeZone(null);
        check("tz null -> safe default Taipei", "Taipei".equals(tzNull.cityEn) && !tzNull.needsGeocode);
        check("sanitizeCityQuery normalizes spaces & strips bad chars", "New York".equals(SharpHomeLogic.sanitizeCityQuery("  New   York;<>  ")));
        check("sanitizeCityQuery handles null", "".equals(SharpHomeLogic.sanitizeCityQuery(null)));
        String wUrl = SharpHomeLogic.buildOpenMeteoWeatherUrl(22.6273, 120.3014, "Asia/Taipei");
        check("buildOpenMeteoWeatherUrl formats lat/lon/tz", wUrl.contains("latitude=22.6273") && wUrl.contains("longitude=120.3014") && wUrl.contains("timezone=Asia%2FTaipei"));
        String gUrl = SharpHomeLogic.buildOpenMeteoGeocodingUrl("Kaohsiung");
        check("buildOpenMeteoGeocodingUrl encodes city", gUrl.equals("https://geocoding-api.open-meteo.com/v1/search?name=Kaohsiung&count=1&language=en&format=json"));
        check("buildOpenMeteoGeocodingUrl empty on blank", "".equals(SharpHomeLogic.buildOpenMeteoGeocodingUrl("   ")));

        // 10. HTTPS-only URL enforcement (v1.8.0 security hardening)
        check("isHttpsUrl accepts https", SharpHomeLogic.isHttpsUrl("https://api.open-meteo.com/v1/forecast"));
        check("isHttpsUrl accepts uppercase HTTPS", SharpHomeLogic.isHttpsUrl("HTTPS://wallhaven.cc/api"));
        check("isHttpsUrl rejects cleartext http", !SharpHomeLogic.isHttpsUrl("http://example.com/img.jpg"));
        check("isHttpsUrl rejects javascript:", !SharpHomeLogic.isHttpsUrl("javascript:alert(1)"));
        check("isHttpsUrl rejects file:// and null", !SharpHomeLogic.isHttpsUrl("file:///etc/passwd") && !SharpHomeLogic.isHttpsUrl(null));

        // 11. BootReceiver colon-list guard (v1.8.1 -KeepApp inert check)
        String guardComp = "tw.rock.sharphome/tw.rock.sharphome.HomeGuardService";
        check("isServiceEnabledInColonList exact match", SharpHomeLogic.isServiceEnabledInColonList(guardComp, guardComp));
        check("isServiceEnabledInColonList multi-entry match", SharpHomeLogic.isServiceEnabledInColonList("com.other/.Svc:" + guardComp, guardComp));
        check("isServiceEnabledInColonList false when removed", !SharpHomeLogic.isServiceEnabledInColonList("com.other/.Svc", guardComp));
        check("isServiceEnabledInColonList false on null/empty", !SharpHomeLogic.isServiceEnabledInColonList(null, guardComp) && !SharpHomeLogic.isServiceEnabledInColonList("", guardComp));

        System.out.println("Java unit tests summary: " + passed + " passed, " + failed + " failed.");
        if (failed > 0) {
            System.exit(1);
        }
    }
}

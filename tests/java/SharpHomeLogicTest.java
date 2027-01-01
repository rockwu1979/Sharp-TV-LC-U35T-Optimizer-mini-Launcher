import tw.rock.sharphome.QrCodeGenerator;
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

        // 12. Local SD/TV photo & audio helpers and mixed-mode picker (v1.9.0)
        check("isSupportedPhotoFilename accepts jpg/jpeg/png/webp case-insensitive",
                SharpHomeLogic.isSupportedPhotoFilename("IMG_001.JPG")
                && SharpHomeLogic.isSupportedPhotoFilename("trip.jpeg")
                && SharpHomeLogic.isSupportedPhotoFilename("cover.png")
                && SharpHomeLogic.isSupportedPhotoFilename("pic.webp"));
        check("isSupportedPhotoFilename rejects hidden/non-image",
                !SharpHomeLogic.isSupportedPhotoFilename(".hidden.jpg")
                && !SharpHomeLogic.isSupportedPhotoFilename("song.mp3")
                && !SharpHomeLogic.isSupportedPhotoFilename(null));
        check("isSupportedAudioFilename accepts mp3/m4a/aac/ogg/flac/wav",
                SharpHomeLogic.isSupportedAudioFilename("01_Track.MP3")
                && SharpHomeLogic.isSupportedAudioFilename("bgm.m4a")
                && SharpHomeLogic.isSupportedAudioFilename("jazz.flac"));
        check("isSupportedAudioFilename rejects hidden/non-audio",
                !SharpHomeLogic.isSupportedAudioFilename("._mac.mp3")
                && !SharpHomeLogic.isSupportedAudioFilename("photo.jpg")
                && !SharpHomeLogic.isSupportedAudioFilename(""));
        check("stripFileExtension removes last extension cleanly",
                "Sunset Beach".equals(SharpHomeLogic.stripFileExtension("Sunset Beach.JPG"))
                && "my.trip.photo".equals(SharpHomeLogic.stripFileExtension("my.trip.photo.jpeg")));
        check("stripFileExtension handles no-dot & null",
                "README".equals(SharpHomeLogic.stripFileExtension("README"))
                && "".equals(SharpHomeLogic.stripFileExtension(null)));
        check("shouldPickLocalPhoto local mode needs hasLocalPhotos",
                SharpHomeLogic.shouldPickLocalPhoto("local", true, 1)
                && !SharpHomeLogic.shouldPickLocalPhoto("local", false, 0));
        check("shouldPickLocalPhoto online mode always false",
                !SharpHomeLogic.shouldPickLocalPhoto("online", true, 0)
                && !SharpHomeLogic.shouldPickLocalPhoto("online", true, 1));
        check("shouldPickLocalPhoto mixed alternates even=local odd=online",
                SharpHomeLogic.shouldPickLocalPhoto("mixed", true, 0)
                && !SharpHomeLogic.shouldPickLocalPhoto("mixed", true, 1)
                && SharpHomeLogic.shouldPickLocalPhoto("mixed", true, 2)
                && !SharpHomeLogic.shouldPickLocalPhoto("mixed", false, 0));

        // 13. LAN QR upload filename sanitization & constant-time token compare (v1.9.0)
        check("sanitizeUploadFilename strips path traversal & keeps CJK",
                "高雄夜景.jpg".equals(SharpHomeLogic.sanitizeUploadFilename("../../sdcard/高雄夜景.jpg")));
        check("sanitizeUploadFilename strips leading dots & illegal chars",
                "song_1.mp3".equals(SharpHomeLogic.sanitizeUploadFilename("...song:1.mp3")));
        check("sanitizeUploadFilename rejects empty/dots",
                "".equals(SharpHomeLogic.sanitizeUploadFilename("..")) && "".equals(SharpHomeLogic.sanitizeUploadFilename(null)));
        check("constantTimeEquals matches equal non-empty tokens",
                SharpHomeLogic.constantTimeEquals("482913", "482913")
                && !SharpHomeLogic.constantTimeEquals("482913", "482914")
                && !SharpHomeLogic.constantTimeEquals("", "")
                && !SharpHomeLogic.constantTimeEquals("482913", null));

        // 14. Offline ISO/IEC 18004 QR Code generator (Version 3-M & Version 4-M)
        boolean[][] qr3 = QrCodeGenerator.encode("http://198.51.100.50:8765/?t=482913");
        check("QR V3-M matrix size is 29x29", qr3.length == 29 && qr3[0].length == 29);
        check("QR V3-M finder & alignment & dark module invariants",
                qr3[0][0] && qr3[0][6] && qr3[3][3] && !qr3[1][1]
                && qr3[0][28] && qr3[28][0]
                && qr3[22][22] && !qr3[21][21] && qr3[20][20]
                && qr3[21][8]);
        boolean[][] qr4 = QrCodeGenerator.encode("http://198.51.100.250:8765/?t=123456&extra=version4test");
        check("QR V4-M matrix size is 33x33", qr4.length == 33 && qr4[0].length == 33);
        String svg = QrCodeGenerator.toSvg("http://198.51.100.50:8765/?t=482913");
        check("QR SVG renders crisp viewBox 37x37 with quiet zone",
                svg.contains("viewBox=\"0 0 37 37\"") && svg.contains("<path fill=\"#000000\""));

        // 15. Public online view-count parser for SmartTube top-viewed Music selection (v1.9.0)
        check("parseViewCountFromText handles Traditional Chinese 萬/億",
                SharpHomeLogic.parseViewCountFromText("觀看次數：27萬次") == 270000L
                && SharpHomeLogic.parseViewCountFromText("1.2億次觀看") == 120000000L);
        check("parseViewCountFromText handles English K/M/plain views",
                SharpHomeLogic.parseViewCountFromText("1.5M views") == 1500000L
                && SharpHomeLogic.parseViewCountFromText("850K") == 850000L
                && SharpHomeLogic.parseViewCountFromText("12,345 views") == 12345L);
        check("parseViewCountFromText ignores durations and dates",
                SharpHomeLogic.parseViewCountFromText("1:03:36") == -1L
                && SharpHomeLogic.parseViewCountFromText("2 天前") == -1L);
        check("parseViewCountFromText compares millions vs thousands accurately",
                SharpHomeLogic.parseViewCountFromText("5200萬次觀看") > SharpHomeLogic.parseViewCountFromText("27萬次觀看"));

        // 16. Background sleep timeout restore on leaving Sharp Home (v1.9.1)
        check("sanitizeBackgroundScreenTimeoutMs keeps valid finite timeout",
                SharpHomeLogic.sanitizeBackgroundScreenTimeoutMs(900000) == 900000);
        check("sanitizeBackgroundScreenTimeoutMs replaces MAX_VALUE & 10s with 20m default",
                SharpHomeLogic.sanitizeBackgroundScreenTimeoutMs(Integer.MAX_VALUE) == 1200000
                && SharpHomeLogic.sanitizeBackgroundScreenTimeoutMs(10000) == 1200000
                && SharpHomeLogic.sanitizeBackgroundScreenTimeoutMs(-1) == 1200000);
        check("resolveBackgroundSleepTimeoutMs keeps finite value & falls back on -1",
                SharpHomeLogic.resolveBackgroundSleepTimeoutMs(1800000, 1200000) == 1800000
                && SharpHomeLogic.resolveBackgroundSleepTimeoutMs(-1, 900000) == 900000);

        // 17. QR upload server PIN lockout & delete scope whitelist (v1.9.1)
        check("shouldLockOutUploadServer allows attempts 1..4 and locks on 5th",
                !SharpHomeLogic.shouldLockOutUploadServer(0, 5)
                && !SharpHomeLogic.shouldLockOutUploadServer(4, 5)
                && SharpHomeLogic.shouldLockOutUploadServer(5, 5)
                && SharpHomeLogic.shouldLockOutUploadServer(6, 5));
        java.util.Set<String> tracked = new java.util.HashSet<>(Arrays.asList(
                "/storage/361D-07EB/Android/data/tw.rock.sharphome/files/Pictures/qr_01.jpg"));
        check("isPathAllowedForQrDelete allows tracked QR upload only",
                SharpHomeLogic.isPathAllowedForQrDelete(
                        "/storage/361D-07EB/Android/data/tw.rock.sharphome/files/Pictures/qr_01.jpg", tracked));
        check("isPathAllowedForQrDelete blocks pre-existing camera/SD photo",
                !SharpHomeLogic.isPathAllowedForQrDelete("/storage/361D-07EB/Pictures/IMG_camera.jpg", tracked)
                && !SharpHomeLogic.isPathAllowedForQrDelete("/sdcard/DCIM/Camera/IMG_001.jpg", tracked));
        check("isPathAllowedForQrDelete rejects null/empty path or empty whitelist",
                !SharpHomeLogic.isPathAllowedForQrDelete(null, tracked)
                && !SharpHomeLogic.isPathAllowedForQrDelete("", tracked)
                && !SharpHomeLogic.isPathAllowedForQrDelete("/any/file.jpg", new java.util.HashSet<String>()));

        System.out.println("Java unit tests summary: " + passed + " passed, " + failed + " failed.");
        if (failed > 0) {
            System.exit(1);
        }
    }
}

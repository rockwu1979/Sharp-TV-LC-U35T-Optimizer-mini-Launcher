> **Language / 語言**: **English (Default)** | [繁體中文（台灣）](CHANGELOG.zh-TW.md)

# Changelog

Complete release history for **Sharp TV LC-U35T Optimizer & Sharp Home (`tw.rock.sharphome`)** from `v1.0.0` through `v1.9.1`, with UTC+8 timestamps and the **external AI static source-code review (Claude, not device-verified)** timeline.

## Development & External Source-Review Timeline (UTC+8)

| Timestamp (UTC+8) | Stage / Version | Key Milestone |
| :--- | :--- | :--- |
| `2026-12-30` (`21:20` release) | `v1.0.0` – `v1.2.6` | TV diagnostics & tuning, 22 bundled public root CAs, Wallhaven random wallpapers, zero-ghosting UI, non-root Home guard, and initial public release `v1.2.6` |
| `2026-12-31 00:29` | `v1.3.0` – `v1.3.4` | High-volume landscape pools + 200-ID dedup, numpad `0`–`5` previews, and `98px` slim dark right forecast panel |
| `2027-01-01 17:34` | `v1.3.5` | Fixed cold-boot and standby-wake getting covered by Sharp HDMI/TV (`SmartCentralActivity`) |
| `2027-01-01 19:52` | `v1.4.0` – `v1.6.1` | Renamed to Sharp Home; added Mini Media Card (Spotify/SmartTube), Photo Frame mode, Settings modal, and offline cache slideshow |
| `2027-01-01 20:10` | `v1.6.2` | Fixed Auto Power-Off triggering Google Backdrop screensaver by using `WRITE_SECURE_SETTINGS` for true hardware standby |
| **`2027-01-01 20:20`** | **🔍 Claude Source Review #1 (Not Device-Verified) — Start** | **Introduced Claude for static source-code review of `v1.6.1` (not compiled, not tested on TV)**; flagged incomplete restore, missing settings backup, service-list overwrites, `-DisableWifi` disconnect trap, monolithic `MainActivity`, lack of tests, and missing ADB security warning |
| `2027-01-01 20:50` | **`v1.7.0`** | Full open-source hardening pass responding to Review #1: settings backup/restore, colon-list merge/remove, `eth0` guard, 6-class modular refactor, automated test suite, and security notices (4 granular commits + Release) |
| **`2027-01-01 20:58`** | **🔍 Claude Source Review #2 (Not Device-Verified)** | **Static review of `v1.7.0` plus executed 38 pure Java unit tests (all passed; no PowerShell or real TV)**; identified 6 remaining edge cases: Android 6 `adb shell` missing remote exit code, `build_and_install.ps1` backup timing, pre-modified backup detection, missing `screen_off_timeout` fallback, unverified location/`appops` readbacks, and `WRITE_SECURE_SETTINGS` documentation |
| `2027-01-01 21:07` | **`v1.7.1`** | Resolved all 6 edge cases, rebuilt & installed `v1.7.1` (`versionCode=29`) on real Sharp LC-U35T (author confirmed Android 6 remote exit capture & readbacks), and published `v1.7.1` Release |
| **`2027-01-01 21:14`** | **🔍 Claude Source Review #3 + APK Static Diff (Not Device-Verified)** | **Static review of `v1.7.1` (`607ff80`) found no new blockers and verified `v1.7.1` Release APK against source** (4 assets byte-identical; version, permissions, classes, strings & signing cert match); followed by adding an Android 6 Mock ADB end-to-end integration test suite and bilingual English-first documentation |
| `2027-01-01 22:55` | **`v1.8.0`** | Added Sharp Settings **Language selector** (English default + Traditional Chinese) & **Weather Location** (System timezone default + D-pad QWERTY keyboard for English city geocoding); applied security hardening (`escapeHtml` XSS defense, `usesCleartextTraffic="false"`, HTTPS-only, `setAllowFileAccess(false)`, 2 MB/10 MB caps), fixed `d8` command-line limit via `classes.jar`, and shipped post-`v1.7.1` Mock ADB tests & English-first docs |
| **`2027-01-01 23:33`** | **🔍 External Static Diff Review of `v1.8.0` (Not Device-Verified)** | Confirmed all `v1.8.0` security & feature claims match source; flagged remaining script-layer & UX polish items (`.gitignore` backup entry, device model guard, backup JSON injection validation, build exit codes, `-KeepApp` revocation, album art bounds cap, Photo Frame double-dimming, full `localStorage` validation, All Apps pagination, and stale README copy) |
| `2027-01-01 23:40` | **`v1.8.1`** | Resolved all 10 remaining script, security, UX & documentation items (71 PowerShell/E2E + 56 Java = 127 checks passing) and synced real TV + GitHub Release |
| `2027-01-02 01:48` | **`v1.9.0`** | Added offline SD/TV Personal Photo Frame + native `OMX.google.*` / `AudioTrack` MP3/FLAC playback, on-demand offline QR Code LAN HTTP Uploader, 8-slot usage-ranked dynamic dock, public-popularity Spotify Top 50 & SmartTube Top-Viewed Music modes, and 148 passing checks (verified on real Sharp LC-U35T) |
| **`2027-01-02 02:11`** | **🔍 Multi-AI Static Review of `v1.9.0` (Claude / Muse / ChatGPT, Not Device-Verified)** | Claude executed 77 Java tests (all passed) and identified 3 actionable hardening gaps: missing sleep-timeout restore on `onPause()`, unbounded 6-digit PIN attempts & `0.0.0.0` socket binding, and `POST /api/delete` covering pre-existing non-uploaded files |
| `2027-01-02 02:30` | **`v1.9.1`** | Resolved all 3 review findings with real-TV verification: finite sleep-timeout restore on `onPause()`, single-LAN-IP socket binding + 5-strike PIN lockout (`HTTP 429` + immediate shutdown), QR-upload-only delete whitelist (`HTTP 403` for pre-existing files), and 155 passing checks (71 PowerShell/E2E + 84 Java) |

---

## [v1.9.1] — 2027-01-02 02:30 (`versionCode=33`)

Addresses all 3 security and lifecycle findings raised during the `v1.9.0` multi-AI static reviews, each verified step-by-step on real Sharp LC-U35T hardware:

- **Restore finite sleep timeout on leaving Sharp Home (`PowerController.onActivityPause`)**:
  - Persists the TV's original finite `SCREEN_OFF_TIMEOUT` and `sleep_timeout` (falling back to Android TV's 20-minute `1,200,000 ms` default if already infinite or `10 s` via `SharpHomeLogic.sanitizeBackgroundScreenTimeoutMs` / `resolveBackgroundSleepTimeoutMs`).
  - Restores both finite timeouts on `MainActivity.onPause()` (except during transient Photo Frame music handoffs and active Auto Power-Off countdowns) so idling in SmartTube or HDMI still sleeps; re-applies Sharp Home foreground timers on `onResume()`.
  - *Real-TV verified*: Foreground `2147483647 / -1` → SmartTube (`onPause`) `1200000 / 1200000` → Home (`onResume`) `2147483647 / -1`.
- **PIN 5-strike brute-force lockout & single-LAN-IP socket binding (`LocalUploadServer.java`)**:
  - Changed `ServerSocket` binding from wildcard `0.0.0.0` to the single detected LAN IPv4 address (`new ServerSocket(p, 16, InetAddress.getByName(ip))`), verified via `netstat` (`::ffff:<LAN_IP>:8765 LISTEN`).
  - Added `failedAuthCount` with 250 ms failure backoff and hard lockout at **5 consecutive wrong PIN attempts**: returns `HTTP 429 Too Many Requests`, immediately calls `stopServer()`, and pushes `onUploadServerLockedOut()` to close the TV QR modal with a warning toast.
  - *Real-TV verified*: 4 wrong PINs → `403`, 5th → `429` + immediate shutdown, 6th request (even with the formerly valid PIN) fails to connect and `LISTEN` socket disappears.
- **Strict QR-upload-only delete whitelist (`qr_uploaded_files.txt`)**:
  - Tracks canonical paths of files saved via `LocalUploadServer` in app-private storage (`SharpHomeLogic.isPathAllowedForQrDelete`).
  - `/api/info` marks pre-existing SD/camera photos `deletable: false`; `POST /api/delete` blocks deleting any file not uploaded by the QR uploader with `HTTP 403 DELETE_PROTECTED_FILE`.
  - *Real-TV verified*: Pre-existing SD photos return `deletable=False` and `HTTP 403` on delete; newly QR-uploaded test file returns `deletable=True` and `HTTP 200` on delete.
- **Transparent documentation & expanded tests**:
  - Added clear trusted-home-LAN cleartext HTTP notice in both QR modal and READMEs, plus best-effort disclaimer for SmartTube UI automation.
  - Added 7 new Java unit assertions covering sleep timeout sanitization, PIN lockout threshold, and delete whitelist enforcement (**71 PowerShell / Mock ADB E2E + 84 Java = 155 passing checks**).

---

## [v1.9.0] — 2027-01-02 01:48 (`versionCode=32`)

### Offline Personal Photos & Native Local MP3/FLAC Engine
- **`LocalMediaRepository.java`**: Scans mounted portable SD/USB drives (`/storage/<UUID>/Pictures`, `DCIM`, `Music`, `MP3`, app-specific external media dirs) and internal shared storage; maintains a shuffled non-repeating photo queue, normalizes personal photos to 1080p `RGB_565` JPEG inside app cache, and serves them safely over `https://local.sharphome/` without enabling `WebSettings.setAllowFileAccess(true)`.
- **`LocalAudioPlayer.java`**: Replaced Android `MediaPlayer` (`NuPlayer`) — which picked MediaTek MT5890's silent `OMX.MTK.AUDIO.DECODER.DSPMP3` codec — with a pure native **`MediaExtractor` + `MediaCodec` (preferring `OMX.google.*` software decoders) + `AudioTrack`** 16-bit PCM engine. Verified on Sharp LC-U35T: **0.67 s offline startup, 2% CPU, 632 MB free RAM, 0 audio underruns**, integrated with a cyan `Local MP3` Mini Media Card (`⏮ Prev` / `⏸ Pause` / `⏭ Next` / `⏹ Stop`) and `AudioFocus`.

### On-Demand Offline QR Code & PIN-Protected LAN HTTP Uploader
- **`QrCodeGenerator.java`**: Zero-dependency offline ISO/IEC 18004 QR Code encoder (Byte mode, ECC Level M, Version 3-M `29×29` / Version 4-M `33×33`, 8-mask penalty evaluation, crisp inline SVG with 4-module quiet zone).
- **`LocalUploadServer.java`**: Temporary LAN HTTP/1.1 server (port `8765`, auto-fallback `8766..8775`) started **only** when opening the QR Upload modal and stopped immediately on close, `onPause`, `onDestroy`, or 15-minute idle timeout. Enforces a fresh 6-digit `SecureRandom` PIN (`constantTimeEquals`), filename traversal sanitization (`SharpHomeLogic.sanitizeUploadFilename`), extension allowlist, 8 KB streaming writes (30 MB/file cap, 20 MB free-space reserve), portable SD card priority, live TV count refresh, and safe scoped file deletion.

### Smart 8-Slot Dynamic Dock & Public-Popularity Online Music
- **8-Slot Usage-Ranked Dock**: Replaced default Netflix slot with `QR Upload` and expanded the dock to 8 buttons: top 5 slots dynamically rank by launch frequency (`SmartTube`, `QR Upload`, `Spotify`, `TV / Input`, `Photo Frame`, plus any app launched from *All Apps*), while the last 3 slots stay fixed (`All Apps`, `Sharp Settings`, `Clean RAM`).
- **Photo & Music Source Selectors**: Sharp Settings now provides **Photo Frame Photos** (`Mixed (Default)` / `Local (SD/TV)` / `Online`) and **Photo Frame Music** (`Mixed (Default)` / `Local MP3` / `Spotify (Top 50)` / `SmartTube (Top Views)` / `Off`) with live detected file counts.
- **Public Online Popularity Selection**:
  - **Spotify (Top 50)**: Uses Spotify Global Top 50 (`spotify:playlist:37i9dQZEVXbMDoHDwVN2tF:play`) when starting fresh (real TV verified: 8.5 s startup, 1% CPU, 619 MB free RAM).
  - **SmartTube (Top Views)**: Reuses the last logged-in SmartTube account (zero hardcoded emails/credentials), navigates to the *Music* topic tab during a 28-second opt-in window in `HomeGuardService`, parses public YouTube view counts (`SharpHomeLogic.parseViewCountFromText`), and starts the highest-viewed music track in the background (real TV verified: auto-picked a 16.93M-view track, 0 underruns, 491 MB free RAM).

### Permissions, Restore Parity & Tests
- Added `READ_EXTERNAL_STORAGE` and `WRITE_EXTERNAL_STORAGE` grants to `build_and_install.ps1` and `03_enable_sharp_home.ps1`, plus matching `pm revoke` cleanup under `99_restore_sharp_tv.ps1 -KeepApp` (verified in Mock ADB E2E).
- Expanded test suite to **71 PowerShell / Mock ADB E2E + 77 Java unit assertions = 148 passing checks** (adding local media, filename sanitization, constant-time token compare, QR V3/V4 invariants, and view-count parser tests).

---

## [v1.8.1] — 2027-01-01 23:40 (`versionCode=31`)

### Script-Layer Security & Build Integrity
- **`.gitignore` backup protection**: Added `scripts/backup_original_settings.json` and `*backup_original_settings*.json` so local TV snapshots are never accidentally committed.
- **Target device/API guard**: Added `Test-TargetDeviceCompatible` / `Assert-TargetDeviceCompatible` (`ro.product.model` matches `LC-U35T` and `ro.build.version.sdk == 23`) to `02`, `03`, and `build_and_install.ps1`; non-matching devices abort with zero changes unless `-Force` is explicitly passed.
- **Backup JSON injection defense**: `99_restore_sharp_tv.ps1` now validates every restored setting key (`^(global|system|secure)/[a-zA-Z0-9_]+$`), package name (`^[a-zA-Z0-9_]+(\.[a-zA-Z0-9_]+)+$`), and `appops` mode (`allow|ignore|deny|default`), rejecting tampered entries and incrementing the failure count.
- **Complete `-KeepApp` cleanup**: `99_restore_sharp_tv.ps1 -KeepApp` now revokes `WRITE_SECURE_SETTINGS`, resets `WRITE_SETTINGS` to `default`, and calls `am force-stop`; `BootReceiver.java` checks `enabled_accessibility_services` via `SharpHomeLogic.isServiceEnabledInColonList` so it stays completely inert after reboot without needing privileged `pm disable` (which Android 6 non-root `uid=2000` rejects).
- **Complete build tool exit-code checks**: Added `$LASTEXITCODE` checks for `aapt2 compile`, `aapt2 link`, `zipalign`, `keytool`, `apksigner sign`, and `apksigner verify` in `launcher/build_and_install.ps1`.

### App Hardening & UI Polish
- **Bounded album art decoding**: `MediaSessionMonitor.downloadSmallBitmap()` now caps downloads at **3 MB** and uses `inJustDecodeBounds` + `computeInSampleSize` (`RGB_565`) to prevent OOM on oversized cover images.
- **Single-source Photo Frame dimming**: Removed `WindowManager.LayoutParams.screenBrightness` override in `PowerController.java`; visual dimming is now controlled solely by the WebView `.frame-dimmer` overlay to avoid double-dimming on hardware that honors backlight brightness.
- **Full `localStorage` validation & All Apps pagination**: `index.html` validates types/bounds for every persisted setting field and paginates the All Apps modal (4×4 = 16 per page with `Page X/Y` indicator).
- **Documentation accuracy & expanded tests**: Fixed stale README assertions/location copy and separated post-`v1.7.1` commits (`9b0b19d`, `98bea85`) from the `v1.7.1` (`607ff80`) tag summary. Added 10 unit assertions + 3 Mock ADB integration tests + 4 Java `BootReceiver` guard assertions bringing the suite to **71 PowerShell/E2E + 56 Java = 127 passing checks**.

---

## [v1.8.0] — 2027-01-01 22:55 (`versionCode=30`)

### New Features
- **Bilingual Launcher UI (English Default + Traditional Chinese)**: Added *Language / 語系* to Sharp Home Settings (`English` default, instant switch to `繁體中文` across clock/date, RAM summary, weather, mini media card, dock, modals, toasts, and auto power-off countdown).
- **Dynamic Weather Location Setting**:
  - **System Default**: Resolves default city automatically from the Android system timezone (`SharpHomeLogic.resolveDefaultLocationFromTimeZone`, 30+ major IANA zones plus automatic geocoding fallback for unknown zones) with zero GPS permissions and zero third-party IP geo lookups.
  - **Custom English City Input**: Pressing OK on *Weather Location* opens a D-pad-friendly **QWERTY on-screen keyboard** (also supports physical keyboards) with one-click *Use System* and *Search & Save*, resolving coordinates via Open-Meteo Geocoding API (`geocoding-api.open-meteo.com`) over TLSv1.2.

### Security Hardening & Build Reliability
- **DOM XSS & WebView Lock-down**: Added `escapeHtml()` for all dynamic `innerHTML` renders (installed app labels, custom city names), disabled `setAllowFileAccess(false)` and `setAllowContentAccess(false)`, and blocked non-`file:///android_asset/` top-level WebView navigation.
- **Strict HTTPS-Only & Bounded Downloads**: Set `android:usesCleartextTraffic="false"`, enforced `https://` across initial requests, redirects, and album art downloads (`SharpHomeLogic.isHttpsUrl`), and added hard caps of 2 MB (API JSON) and 10 MB (wallpaper images) in `SslHelper`.
- **Fixed Windows `d8.bat` 8191-char command-line limit**: `launcher/build_and_install.ps1` now cleans `build/obj` and packs compiled classes into a single `build/classes.jar` before invoking `d8`.
- **Expanded Tests**: Added 14 new Java unit tests covering timezone presets, city query sanitization, Open-Meteo URL builders, and HTTPS-only checks (52 Java + 58 PowerShell/Mock ADB = 110 passing checks).

---

## [v1.7.1] — 2027-01-01 21:07 (`versionCode=29` | Addresses Claude Source Review #2 at `20:58`)

Addresses all 6 edge cases from **Claude Source Review #2 (`2027-01-01 20:58`, static review, not device-verified)** and ships matching `Sharp Home v1.7.1` APK:

- **Fixed Android 6 `adb shell` missing remote exit code**: Android 6 (ADB shell v1) always returns local exit code `0` even when remote commands fail. Updated `scripts/lib/adb_common.ps1` to append `; echo __ADB_RC=$?` and parse the real remote exit code via `Parse-AdbShellRcOutput` (confirmed on Sharp LC-U35T: `false` yields `adbExit=0` yet `remoteExit=1, success=False`).
- **Fixed backup timing in `launcher/build_and_install.ps1`**: Now calls `Save-TvSettingsBackupIfMissing` (sharing `scripts/backup_original_settings.json` with `02`/`03`) **before** installing or launching Sharp Home so original sleep timeouts are captured first.
- **Added pre-modified backup detection & `-UseStockDefaults`**: `Save-TvSettingsBackupIfMissing` flags `suspectedPreModified: true` when typical prior-optimization markers are already present; `99_restore_sharp_tv.ps1` adds `-UseStockDefaults` for TVs tuned by older versions.
- **Added `screen_off_timeout=1200000` (20 min) to stock fallback**: Prevents TVs restored without a backup file from remaining stuck at infinite screen timeout.
- **Added readback verification for location & `appops`**: Introduced `Set-LocationProvidersVerified` (`Test-LocationProvidersEqual`, order-insensitive) and `Set-AppOpVerified` across `02`, `03`, and `99`; mismatches now count as failures.
- **Aligned test suite & added transparent permissions table**: Split secret scanning into accurate checks (keystores, tokens/keys, hardcoded RFC1918 IPs in runnable code) and documented all elevated permissions including `WRITE_SECURE_SETTINGS` in `README.md`.
- *(Post-`v1.7.1` commits `9b0b19d` & `98bea85`, first released in `v1.8.0`)*: Added Android 6 Mock ADB end-to-end simulator (`tests/mock_adb.cmd` / `tests/mock_adb.ps1`) and English-first bilingual documentation (`README.md` / `README.zh-TW.md`, `CHANGELOG.md` / `CHANGELOG.zh-TW.md`).

---

## [v1.7.0] — 2027-01-01 20:50 (`versionCode=28` | Addresses Claude Source Review #1 at `20:20`)

> **Review Milestone**: Starting `2027-01-01 20:20`, Claude performed a static source-code review (not device-verified) of `v1.6.1`. This release addresses every script safety, reversibility, modularity, and testing gap raised:

### Script Safety & True Reversible Restore
- Added shared `scripts/lib/adb_common.ps1` with strict error checks, readback verification (`Set-TvSettingVerified`), and PowerShell 5.1 ADB daemon stderr handling.
- Added pre-modification settings & `appops` backup to `backup_original_settings.json` (created once, preserved across re-runs).
- Updated `99_restore_sharp_tv.ps1` to restore exact backed-up values (deleting keys originally `null`), remove only Sharp Home entries from colon-separated service lists, and uninstall `tw.rock.sharphome` by default (optional `-KeepApp`).
- Added wired `eth0` interface verification before `-DisableWifi` executes, aborting with zero changes if connected over Wi-Fi.
- Switched `location_providers_allowed` to Android 6 `+provider` / `-provider` syntax (verified on Sharp LC-U35T).

### Modular Refactor (`MainActivity.java` 1,557 lines → 6 focused classes)
- Split into `SslHelper.java`, `WallpaperRepository.java`, `MediaSessionMonitor.java`, `PowerController.java`, zero-Android-dependency `SharpHomeLogic.java`, and slim `MainActivity.java`.

### Automated Tests & Documentation
- Added `tests/run_tests.ps1` and `tests/java/SharpHomeLogicTest.java` (38 pure Java unit tests).
- Removed overstated "zero-risk / 100% reversible" claims, documented restore boundaries, and added a prominent warning to disable port 5555 Network ADB after setup.

---

## [v1.6.2] — 2027-01-01 20:10 (`versionCode=27`)
- Fixed Auto Power-Off entering Google Backdrop screensaver (`Dreaming`) instead of true hardware sleep (`Asleep`) by declaring/granting `WRITE_SECURE_SETTINGS` and writing `screensaver_enabled=0`, `sleep_timeout=10000`, and `screen_off_timeout=10000` on sleep, then restoring on resume.

## [v1.6.1] — 2027-01-01 19:52 (`versionCode=26` | Baseline for Claude Source Review #1)
- Added third-tier offline cached wallpaper slideshow (up to 10 cached 1080p JPEGs) and tightened image HTTP timeouts (6s connect / 8s read).

## [v1.6.0] — 2027-01-01 19:20 (`versionCode=25`)
- Added dedicated **Sharp Settings** modal (Photo Frame idle timer default 5 min, Auto Power-Off default 30 min, Photo Frame brightness default 20%, slideshow interval default 30s, auto-Spotify toggle, instant preview, TV Settings shortcut) and 15-second pre-standby countdown.

## [v1.5.0 – v1.5.2] — 2027-01-01 18:30 – 19:00 (`versionCode=22 – 24`)
- Added automatic **Photo Frame Mode** (hides dock, dims screen, 30s wallpaper rotation, numpad `9` preview, auto-launches Spotify playlist when silent and polls `AudioManager.isMusicActive()` before returning via `HomeGuardService`).
- Updated **⚡ Clean RAM** to also stop active media playback and dismiss the mini media card.

## [v1.4.0 – v1.4.4] — 2027-01-01 17:45 – 18:15 (`versionCode=17 – 21`)
- Officially named **Sharp Home**; added `MediaBridgeService` and embedded bottom-left **Mini Media Card** supporting both Spotify (green dot) and SmartTube ExoPlayer (`METADATA_KEY_DISPLAY_*`, red dot).
- Added background decode throttling, 1080p wallpaper preference during audio playback, silent ghost-playing recovery, and cross-app automatic background audio stop when switching media apps.

## [v1.3.0 – v1.3.5] — 2026-12-30 23:45 – 2027-01-01 17:34 (`versionCode=11 – 16`)
- Fixed cold-boot and standby-wake getting covered by Sharp's HDMI/TV `SmartCentralActivity` (`BootReceiver` + 25s guard window + `ACTION_SCREEN_ON` + manual TV launch pass-through).
- Redesigned right-side 7-day weather rail to ultra-slim `98px` dark styling; added numpad `0`–`5` theme preview keys.
- Expanded Wallhaven queries to high-volume `ratios=landscape` keyword pools with 24-item shuffled queues and persistent 200-ID deduplication.

## [v1.0.0 – v1.2.6] — 2026-12-30 19:00 – 21:20 (`versionCode=1 – 10`)
- Initial Gradle-free build toolchain (`javac` + `aapt2` + `d8` + `apksigner`), 22 bundled public root CAs (`isrgrootx1.pem`, `globalsign_r4.der`, `gts_roots.pem` with `#` comments stripped for Android 6 Conscrypt), zero-ghosting Mali GPU UI, Wallhaven random wallpapers with 1080p downsampling and 10-file LRU cache, one-click RAM cleaner, non-root `BootReceiver` + `HomeGuardService`, and first public GitHub Release (`v1.2.6`).

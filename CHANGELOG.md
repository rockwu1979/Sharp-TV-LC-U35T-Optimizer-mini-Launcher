> **Language / 語言**: **English (Default)** | [繁體中文（台灣）](CHANGELOG.zh-TW.md)

# Changelog

Complete release history for **Sharp TV LC-U35T Optimizer & Sharp Home (`tw.rock.sharphome`)** from `v1.0.0` through `v1.7.1`, with UTC+8 timestamps and the **external AI static source-code review (Claude, not device-verified)** timeline.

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
| `2027-01-01 22:55` | **`v1.8.0`** | Added Sharp Settings **Language selector** (English default + Traditional Chinese) & **Weather Location** (System timezone default + D-pad QWERTY keyboard for English city geocoding); applied full security hardening (`escapeHtml` XSS defense, `usesCleartextTraffic="false"`, HTTPS-only, `setAllowFileAccess(false)`, download caps) and fixed `d8` command-line limit via `classes.jar` |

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
- **Added Android 6 Mock ADB end-to-end integration tests & English-first bilingual docs**: Created `tests/mock_adb.cmd` and `tests/mock_adb.ps1` faithfully simulating Android 6 (`adb shell` local exit always `0`, failure only via `__ADB_RC`, `location_providers_allowed` accepting only `+`/`-`). `tests/run_tests.ps1` now runs full `initial → install → 02 -DisableWifi → repeat 02 (backup unchanged) → 03 → 99` restore parity plus Wi-Fi abort and remote-failure cases (58 PowerShell/E2E + 38 Java = 96 checks passing). Added English-first `README.md` / `CHANGELOG.md` alongside `README.zh-TW.md` / `CHANGELOG.zh-TW.md` and a transparent permissions table.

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

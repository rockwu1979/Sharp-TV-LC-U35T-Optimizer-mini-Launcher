> **Language / 語言**: **English (Default)** | [繁體中文（台灣）](README.zh-TW.md)

# Sharp LC-U35T (Android TV 6.0.1) Optimizer & Sharp Home Mini-Launcher

A complete **non-root** diagnostics, performance tuning, SmartTube optimization, and custom ultra-lightweight **Sharp Home (`tw.rock.sharphome` v1.9.1)** TV launcher suite built specifically for legacy **Sharp 4K Android TV (`LC-U35T`, Android TV 6.0.1 / MediaTek MT5890 / 1.31 GB RAM)**.

All system adjustments run over ADB without root. Before modifying any setting, the optimization, enablement, and build/install scripts snapshot your TV's existing settings into `scripts/backup_original_settings.json` so [scripts/99_restore_sharp_tv.ps1](scripts/99_restore_sharp_tv.ps1) can restore recorded values and uninstall the launcher cleanly (see [Restore & Reversibility Boundaries](#restore--reversibility-boundaries)).

> **Pre-built APK Download**: Grab the latest signed `sharp_home.apk` (~132 KB) from [GitHub Releases](https://github.com/rockwu1979/Sharp-TV-LC-U35T-Optimizer-mini-Launcher/releases/latest). Full version history: [CHANGELOG.md](CHANGELOG.md) | [繁體中文更新紀錄](CHANGELOG.zh-TW.md).

> [!CAUTION]
> **Security Notice (Read First)**: The Sharp LC-U35T Android security patch level is frozen at **2018-08-05**. After completing optimization, installation, and verification, **turn OFF Network Debugging / USB Debugging (TCP port 5555)** under **TV Settings → Developer Options** so unauthorized devices on your LAN cannot access ADB.

---

## Live TV Screenshots

| Personal SD Photo + Offline Local MP3 Card (v1.9.0) | Sharp Home Settings Modal (11 Options, v1.9.0) |
| :---: | :---: |
| ![Local Photo & MP3 Card](docs/screenshots/home_v190_local_mp3.png) | ![Sharp Home Settings](docs/screenshots/home_v190_settings.png) |

| Photo Frame Mode (Hidden Dock + Dimmed + 30s Slideshow + Music) | Embedded Spotify Mini Media Card (Sunset) |
| :---: | :---: |
| ![Photo Frame Mode](docs/screenshots/home_v150_photoframe.png) | ![Spotify Mini Media Card](docs/screenshots/home_v140_spotify_card.png) |

---

## Hardware Profile & Bottleneck Diagnosis

| Component | Observed Specs / Bottlenecks |
| :--- | :--- |
| TV Model | Sharp `LC-U35T` (Android TV 6.0.1 / API 23 / Security Patch `2018-08-05`) |
| SoC | MediaTek `MT5890` (Quad-core ARMv7 **32-bit**: 2× Cortex-A17 + 2× Cortex-A7) |
| Memory | **1.31 GB** usable RAM (`1370620 kB`) + 283 MB ZRAM |
| Display / WebView | Physical 1920×1080 (`lcd_density=320`, WebView logical CSS viewport `960×540`) |
| Hardware Video Decode | MediaTek decoder ceiling `1,105,920 blocks/s` (~34 fps max at 4K; **1080p 60fps AVC** is the sweet spot) |
| Expired Root CA Store | `/system/etc/security/cacerts/` dates back to 2018, missing Let's Encrypt (`ISRG Root X1`) and Google Trust Services (`GTS Root R1–R4`), causing modern HTTPS weather/wallpaper APIs to fail with `ERR_CERT_AUTHORITY_INVALID` |

---

## Four-Stage Optimization Workflow

### Stage 1: ADB Connection & Read-Only Health Check
1. On the TV, open **Settings → About → press Build Number 7 times** to unlock Developer Options, then enable **Network Debugging / USB Debugging**.
2. Run the read-only diagnostics script to capture hardware, memory, codec, and service telemetry:
   ```powershell
   .\scripts\01_collect_health_check.ps1 -TvIp <TV_LAN_IP>
   ```

### Stage 2: Reversible System Tuning (with Auto-Backup & Wired `eth0` Guard)
Run the optimization script. Before changing any value, it saves a snapshot to `scripts/backup_original_settings.json` and verifies every write via readback (including Android 6 remote exit-code extraction via `; echo __ADB_RC=$?`).

If your TV uses wired Ethernet (`eth0`), pass `-DisableWifi` to stop background Wi-Fi scanning every 15 seconds. The script checks `ip addr show eth0` first and **aborts with zero changes** if the target IP is not bound to an active `UP` wired `eth0` interface:
```powershell
.\scripts\02_optimize_sharp_tv.ps1 -TvIp <TV_LAN_IP> -DisableWifi
```
Key optimizations:
- Disables background Wi-Fi / BLE scanning and unused TV location providers (using Android 6 `location_providers_allowed -gps` / `-network` syntax with readback verification).
- Speeds up window and transition animation scales to `0.5x`.
- Disables haptic feedback, lockscreen/DTMF sounds, error reporting, and package verifier overhead.
- Applies `appops set <pkg> WAKE_LOCK ignore` (verified via readback) to idle system packages.
- *(Optional, manual on TV UI)* Under **TV Settings → Apps → System Apps**, uninstall updates and **Disable** discontinued or memory-heavy preloaded apps (Google Play Music, Movies, Games, Feedback, legacy YouTube).
  > **Android 6.0.1 Warning**: Android 6 lacks `cmd package install-existing`. **Never** run `pm uninstall --user 0` on system apps; always use the native TV Settings **Disable** button plus `appops`.

### Stage 3: SmartTube (`armeabi-v7a`) Tuning for MT5890
After installing **SmartTube Stable (`org.smarttube.stable`, `armeabi-v7a` 32-bit)**, apply these settings to eliminate ANR freezes, mid-stream buffering lag, SABR read errors, and silent playback at faster speeds:

| Setting Path | Recommended Value | Technical Reason |
| :--- | :--- | :--- |
| Video Format Preset | **1080p 60fps AVC** | Far lower MT5890 load and faster startup than 4K VP9 |
| Developer Options → Prefer AVC over VP9 | **ON** | Avoids unstable legacy VP9 decoder fallback |
| Developer Options → Tunneled Playback | **OFF** | Tunneled mode deadlocks `MediaCodec.createByCodecName` on video switches (ANR) and forces `DIRECT\|HW_AV_SYNC` audio tracks that mute speed-changed playback; disabling restores `MIXER` audio |
| Video Buffer Size | **High** | Eliminates mid-stream stalls over wired Ethernet |
| General → Network → Network Engine | **Cronet** | Replaces OkHttp and resolves SABR stream read errors |
| General → Background Playback | **Audio Only (on Home)** | Keeps audio/podcasts playing on Sharp Home's mini media card when pressing Home |
| User Interface → Card Previews | **Disabled** | Reduces RAM spikes and frame drops on 1.31 GB RAM |
| Auto Frame Rate (AFR) | **OFF** | Prevents black-screen flicker and A/V desync between clips |

### Stage 4: Sharp Home Mini-Launcher (`tw.rock.sharphome` v1.9.1)

A ~132 KB custom Android TV launcher ([launcher/](launcher/)) tailored for 1.31 GB RAM and Android 6.0.1:

#### Key Features
- **Offline Personal Photo Frame & Native Local MP3/FLAC Player (`LocalMediaRepository` + `LocalAudioPlayer`)**:
  - Discovers personal photos (`JPG`/`PNG`/`WEBP`) and audio tracks (`MP3`/`M4A`/`FLAC`/`OGG`/`WAV`) across mounted portable SD/USB drives (`/storage/<UUID>/`) and internal storage. Personal photos are normalized to 1080p `RGB_565` JPEG inside app cache and served via `https://local.sharphome/` while keeping `setAllowFileAccess(false)`.
  - Pure native **`MediaExtractor` + `MediaCodec` (preferring `OMX.google.*` software decoders) + `AudioTrack`** engine bypasses MediaTek MT5890's silent `OMX.MTK.AUDIO.DECODER.DSPMP3` DSP codec, delivering **0.67 s offline startup, ~2% CPU, and 0 audio underruns** with full Mini Media Card integration (cyan `Local MP3` dot + `⏹ Stop`).
  - Configurable **Photo Source** (`Mixed (Default)` / `Local (SD/TV)` / `Online`) and **Music Source** (`Mixed (Default)` / `Local MP3` / `Spotify (Top 50)` / `SmartTube (Top Views)` / `Off`) inside Sharp Settings, with live detected file counts.
- **On-Demand Offline QR Code & LAN HTTP Uploader (`QrCodeGenerator` + `LocalUploadServer`)**:
  - Zero-dependency offline ISO/IEC 18004 QR Code encoder (Version 3-M / 4-M crisp SVG) paired with a temporary LAN HTTP server bound exclusively to the single detected LAN IPv4 interface (port `8765`, fresh 6-digit random PIN embedded in QR URL, constant-time token check, **automatic server shutdown & HTTP 429 lockout after 5 consecutive failed PIN attempts**).
  - Lets any phone or computer on a **trusted home LAN** upload multiple photos & MP3/FLAC tracks directly to the TV's SD card (or internal fallback) via 8 KB streaming writes (30 MB/file cap, 20 MB free-space reserve, filename sanitization), **restricts deletion strictly to files uploaded via this QR uploader** (pre-existing camera/SD files return `403`), and stops the port immediately when closing the modal, leaving Home, or after 15 minutes idle. *(Uses cleartext HTTP for browser convenience on local networks — do not enable on public or untrusted Wi-Fi.)*
- **Smart 8-Slot Dynamic Dock**:
  - First 5 slots automatically rank by usage frequency (`SmartTube`, `QR Upload`, `Spotify`, `TV / Input`, `Photo Frame`, plus any app launched from *All Apps*); last 3 slots remain fixed (`All Apps`, `Sharp Settings`, `Clean RAM`).
- **Public Popularity Online Music Modes (Spotify Top 50 & SmartTube Top-Viewed Music)**:
  - **Spotify (Top 50)**: resumes an active Spotify session or launches Spotify Global Top 50 (`spotify:playlist:37i9dQZEVXbMDoHDwVN2tF:play`) and returns seamlessly to Photo Frame once audio starts.
  - **SmartTube (Top Views)** *(best-effort)*: reuses your last logged-in SmartTube account (zero hardcoded credentials), navigates to the **Music** topic tab during a 28-second opt-in window, parses public YouTube view counts (`萬`/`億`/`K`/`M`/`views`), and starts the highest-viewed track in the background. *(Relies on SmartTube's current Leanback UI node IDs/layout; if a future SmartTube update changes its UI, switch to Local MP3 or Spotify Top 50.)*
- **Bilingual UI (English Default + Traditional Chinese Switch)** & **Dynamic Weather Location**:
  - Defaults to **English** UI with instant switching to **Traditional Chinese (`繁體中文`)** in Sharp Settings (no restart required).
  - **System Default Location** resolves your city automatically from the Android system timezone (zero GPS/location permissions, zero IP sharing with third-party geo services).
  - **Custom English City Search**: Press OK on *Weather Location* in Sharp Settings to type any city in English via the built-in D-pad **QWERTY on-screen keyboard** (or physical USB/Bluetooth keyboard); resolves live coordinates via Open-Meteo Geocoding API over TLSv1.2.
- **Hardened Security & Proper TLSv1.2 Verification (`SslHelper`)**:
  - Bundles 22 public root CAs (Let's Encrypt `isrgrootx1.pem`, GlobalSign `globalsign_r4.der`, Google Trust Services `gts_roots.pem`) with strict HTTPS-only enforcement (`usesCleartextTraffic="false"`, redirect HTTPS validation) and 2 MB / 10 MB download size caps.
  - WebView locks down `setAllowFileAccess(false)`, `setAllowContentAccess(false)`, blocks external top-level navigation, and escapes dynamic HTML strings against DOM XSS.
- **Slim Dark Right-Side 7-Day Weather Panel + Open Landscape View**:
  - Fetches live weather & 7-day forecast from [Open-Meteo API](https://open-meteo.com/) for your system timezone city or any custom English city configured under **Sharp Settings → Weather Location**.
  - Compact `98px` muted dark right rail leaves maximum uncluttered space for scenic photography.
- **Dynamic Context Wallpapers + Three-Tier Offline Fallback (`WallpaperRepository`)**:
  - Pulls random landscape photos from the public **Wallhaven API** with a 24-image shuffled pool and persistent 200-ID deduplication across reboots.
  - **Three-tier resilience**: Wallhaven → curated Pexels fallback → **offline rotation through up to 10 cached 1080p JPEGs** on disk when internet is unavailable.
  - Automatically adapts across 5 contexts: 🌧️ Rain (priority), 🌅 Dawn/Sunrise, 🌇 Sunset/Dusk, 🌃 World City Nightscapes, 🏞️ Daytime Landscapes.
- **Embedded Mini Media Card (`MediaSessionMonitor` + `MediaBridgeService`)**:
  - Displays album art / video thumbnail, title, artist/channel, live progress bar, and 4 remote controls for **Spotify** (green dot) and **SmartTube** (red dot); hides completely when idle.
  - **Auto-mutes previous player** when launching a different media app, and **⚡ Clean RAM** also stops active playback and clears the card.
  - Mitigates legacy TV audio stutter via background thread priority, 1080p-preferred wallpaper selection during playback, 220ms UI throttling, and Spotify TV silent "ghost-playing" detection/recovery.
- **Photo Frame Mode, True Hardware Auto Power-Off & Dedicated Settings (`PowerController`)**:
  - Built-in **Sharp Settings** modal configures idle Photo Frame timer (default 5 min), Auto Power-Off timer (default 30 min), Photo Frame brightness (default 20%, 10%–100%), slideshow interval (default 30s), auto-start Spotify playlist toggle, instant preview, and quick link to Android TV Settings.
  - On Auto Power-Off, sets `screensaver_enabled=0`, `sleep_timeout=10000`, and `screen_off_timeout=10000` so the TV enters true hardware standby (`Asleep`) rather than Google Backdrop (`Dreaming`). When leaving Sharp Home (`onPause`) for another app or HDMI input, automatically restores a finite sleep timeout (saved original value or 20-minute default) so idling in other apps still sleeps instead of staying awake indefinitely.
- **Zero-Ghosting Mali GPU UI & Non-Root Home/Boot Guard**:
  - Removes CSS blur and slide transitions for crisp, ghost-free D-pad navigation.
  - `BootReceiver` + `HomeGuardService` handle cold-boot takeover protection against Sharp's `SmartCentralActivity`, standby wake return, and instant physical `KEYCODE_HOME` interception, while letting manual "TV / Input" launches pass through.

#### Modular Project Layout
```text
sharp-tv-optimizer/
├── launcher/
│   ├── AndroidManifest.xml
│   ├── build_and_install.ps1              # Gradle-free build, v1+v2 sign, auto-backup & service-merge install
│   ├── assets/                            # index.html + 22 bundled public root CAs
│   └── src/tw/rock/sharphome/
│       ├── MainActivity.java              # Activity lifecycle, WebView, remote keys & thin TvBridge
│       ├── SslHelper.java                 # 22 bundled public root CAs & TLSv1.2 HTTP transport
│       ├── WallpaperRepository.java       # Wallhaven pools, 1080p normalization, 10-file LRU & offline cache
│       ├── LocalMediaRepository.java      # Portable SD/USB & internal photo/audio discovery & writable target routing
│       ├── LocalAudioPlayer.java          # Native MediaExtractor + OMX.google MediaCodec + AudioTrack PCM engine
│       ├── QrCodeGenerator.java           # Zero-dependency offline ISO/IEC 18004 QR encoder (V3-M/V4-M SVG)
│       ├── LocalUploadServer.java         # On-demand PIN-protected LAN HTTP uploader & media manager
│       ├── MediaSessionMonitor.java       # Spotify/SmartTube sessions, ghost-play recovery & cross-app stop
│       ├── PowerController.java           # Photo Frame brightness, multi-source audio & hardware standby
│       ├── SharpHomeLogic.java            # Zero-Android-dependency pure Java logic (directly unit-tested)
│       ├── HomeGuardService.java          # AccessibilityService for Home key, boot guard & opt-in SmartTube Music
│       ├── BootReceiver.java              # Boot broadcast receiver (gated on HomeGuardService)
│       └── MediaBridgeService.java        # NotificationListenerService bridge for MediaSession access
├── scripts/
│   ├── lib/adb_common.ps1                 # Android 6 __ADB_RC exit capture, verified readbacks, eth0 guard & backup
│   ├── 01_collect_health_check.ps1        # Read-only TV diagnostics
│   ├── 02_optimize_sharp_tv.ps1           # Auto-backup + verified tuning (with -DisableWifi eth0 guard)
│   ├── 03_enable_sharp_home.ps1           # Non-destructive colon-list service merge & permission grants
│   ├── benchmark_ram.ps1                  # Reproducible cold-boot RAM benchmark (Stock vs Sharp Home + Clean RAM rebound)
│   └── 99_restore_sharp_tv.ps1            # Restores backed-up values, removes only Sharp Home entries & uninstalls app
├── tests/
│   ├── run_tests.ps1                      # 5-suite runner: AST, helpers, Java tests, secret scan & Mock ADB E2E (79 checks)
│   ├── mock_adb.cmd / mock_adb.ps1        # Android 6 simulator (shell local exit=0, __ADB_RC, +/- location syntax)
│   └── java/SharpHomeLogicTest.java       # Pure Java unit tests (84 assertions)
├── CHANGELOG.md / CHANGELOG.zh-TW.md      # Full bilingual changelog (v1.0.0 – v1.9.1)
└── README.md / README.zh-TW.md            # English (default) & Traditional Chinese documentation
```

#### Permissions & Transparency

To provide instant physical Home-key capture, background media controls, and true hardware standby on non-root Android TV 6.0.1, Sharp Home uses the following elevated permissions strictly for local TV control (zero telemetry or external upload):

| Permission / Service | Purpose & Source File | How to Revoke / Restore |
| :--- | :--- | :--- |
| **`WRITE_SECURE_SETTINGS`** | **Elevated system permission** used exclusively in [PowerController.java](launcher/src/tw/rock/sharphome/PowerController.java) when Auto Power-Off fires to write `screensaver_enabled=0` and `sleep_timeout=10000` (preventing Android TV Backdrop screensaver so the TV enters true hardware sleep) and restore `sleep_timeout=-1` on resume. Optional if you do not use Auto Power-Off. | Uninstalled by default via `99_restore_sharp_tv.ps1`, or run `pm revoke tw.rock.sharphome android.permission.WRITE_SECURE_SETTINGS` |
| **`WRITE_SETTINGS`** (`appops`) | Used exclusively in [PowerController.java](launcher/src/tw/rock/sharphome/PowerController.java) to update `screen_off_timeout` during Auto Power-Off and restore on resume. | Uninstall or `appops set tw.rock.sharphome WRITE_SETTINGS default` |
| **`BIND_ACCESSIBILITY_SERVICE`** (`HomeGuardService`) | Used in [HomeGuardService.java](launcher/src/tw/rock/sharphome/HomeGuardService.java) for: (1) instant `KEYCODE_HOME` capture & boot/wake return over Sharp's HDMI overlay, and (2) **only during a 28-second opt-in window** when Photo Frame launches *SmartTube (Top Views)*, reading SmartTube's own UI (`packageNames` scoped strictly to Leanback, Sharp TV, and SmartTube) to confirm the last-selected account, select the *Music* tab, and click the highest-viewed music card. Inactive during normal manual use; never inspects other apps or credentials. | `99_restore_sharp_tv.ps1` removes only Sharp Home from the colon-separated list, preserving other services |
| **`READ_EXTERNAL_STORAGE` & `WRITE_EXTERNAL_STORAGE`** | Used exclusively in [LocalMediaRepository.java](launcher/src/tw/rock/sharphome/LocalMediaRepository.java) and [LocalUploadServer.java](launcher/src/tw/rock/sharphome/LocalUploadServer.java) to scan personal SD/TV photos & audio tracks for offline Photo Frame playback and save/delete files uploaded via the PIN-protected QR Upload modal. | Uninstalled by default via `99_restore_sharp_tv.ps1`, or automatically revoked with `pm revoke` under `-KeepApp` |
| **`BIND_NOTIFICATION_LISTENER_SERVICE`** (`MediaBridgeService`) | Used solely so `MediaSessionManager` grants access to active media metadata & transport controls; does not read general notifications. | `99_restore_sharp_tv.ps1` removes only Sharp Home from the list, keeping stock Leanback services intact |
| **`KILL_BACKGROUND_PROCESSES`** | Triggered only on manual **⚡ Clean RAM** or when switching between different media apps; protects all system, Sharp, and MediaTek core packages. | User-initiated only |

#### Remote Control Shortcuts
- **`◀` `▶`**: Navigate　｜　**`●` OK**: Launch / Confirm
- **`▲`**: Focus Mini Media Card when audio is active (or manually refresh weather when idle)
- **`▼`**: Fetch a new random wallpaper immediately
- **Number Keys**: `1` Night ｜ `2` Rain ｜ `3` Sunrise ｜ `4` Sunset ｜ `5` Daytime ｜ `0` Auto Context ｜ **`9` Instant Photo Frame Preview**

#### Build, Install & Automated Testing (No Android Studio / No Gradle)
Requires only **OpenJDK 17** and **Android SDK (`platforms/android-34` + `build-tools/34.0.0`)**:
```powershell
# 1. Run full automated test suite (no TV required: 79 PowerShell/Mock ADB E2E + 84 Java = 163 checks)
.\tests\run_tests.ps1

# 2. Build, sign (v1+v2), backup settings, install & merge services safely
.\launcher\build_and_install.ps1 -TvIp <TV_LAN_IP> -JdkPath "<JDK17_PATH>" -SdkPath "<ANDROID_SDK_PATH>"

# Or, after manually installing the pre-built Release APK:
.\scripts\03_enable_sharp_home.ps1 -TvIp <TV_LAN_IP>
```

> After verifying everything works, turn OFF **Network Debugging / USB Debugging (port 5555)** in TV Developer Options.

---

## Measured RAM Benchmarks (SHARP LC-U35T, 1338 MB Total RAM)

All measurements below are read directly from `/proc/meminfo` on a real Sharp `LC-U35T` using the same formula as Sharp Home: **`Available RAM = floor((MemFree + Buffers + Cached) / 1024)` MB**. You can reproduce the cold-boot comparison on your own TV (exports raw CSV for Google Sheets + Markdown median summary):

```powershell
.\scripts\benchmark_ram.ps1 -TvIp <TV_LAN_IP>
```

### 1. Historical Pre-Launcher Baselines (Single Live-TV Snapshots)

| Date (UTC+8) | System State | Available RAM | zRAM Swap Used | Notes |
| :--- | :--- | :---: | :---: | :--- |
| **2026-12-27 00:23** | **Unoptimized Stock Factory Baseline** (uptime 7d 11h; Wi-Fi, legacy 3rd-party apps & stock services active) | **460 MB** | **149 / 283 MB (53%)** | Initial pre-optimization health check; zRAM over half full |
| **2026-12-30 18:29** | **Initial Pre-Launcher Diagnostic** (early tuning only, before Sharp Home; uptime 3d 15h; Leanback + SmartTube + Spotify resident) | **513 MB** | **82 / 283 MB (29%)** | Baseline taken immediately before fine-tuning & Sharp Home development |

### 2. Cold-Boot 3-Run Median Comparison (2027-01-02, All Groups Post-`02_optimize`)

Each group performed **3 cold reboots** (`sys.boot_completed=1`), sampling at `+1`, `+5`, and `+30` minutes:

| Time After Boot | Stock Leanback<br>(Static Idle, 3 runs) | Sharp Home (Music = Off)<br>(Photo Frame 30s 1080p Slideshow after 5m, 3 runs) | Sharp Home (Music = SmartTube)<br>(Photo Frame + Background SmartTube after 5m, 3 runs) | Delta<br>(Sharp Silent vs Stock) |
| :--- | :---: | :---: | :---: | :---: |
| **`+1 min`** (Home Idle) | **576 MB** (561–593)<br>Swap 2 MB · 262 procs | **590 MB** (578–599)<br>Swap 3 MB · 259 procs | **578 MB** (575–607)<br>Swap 3 MB · 258 procs | **+14 MB** |
| **`+5 min`** (Pre-Frame) | **578 MB** (564–593)<br>Swap 2 MB · 259 procs | **589 MB** (582–589)<br>Swap 3 MB · 256 procs | **575 MB** (573–598)<br>Swap 3 MB · 255 procs | **+11 MB** |
| **`+30 min`** (Steady) | **606 MB** (549–614)<br>Swap 2 MB · 257 procs | **509 MB** (475–515)<br>Swap 10 MB · 254 procs | **319 MB** (303–405)<br>Swap 47 MB · 257 procs | **-97 MB** *(note)* |

> **Honest Workload Analysis**:
> - **Pure Home Idle (`+1m` / `+5m`)**: Sharp Home matches or slightly beats Stock Leanback (**+11 to +14 MB**, fewer processes) while adding live 7-day weather, dynamic wallpapers, media controls, and zero ad rails.
> - **30-Minute Steady State (`+30m`)**: Stock Leanback remains completely static, whereas Sharp Home's Photo Frame automatically fetches and renders a new 1080p wallpaper every 30 seconds (~50 image swaps in 25 min), causing Chromium WebView's image cache to settle ~80 MB lower (**509 MB**, Swap 10 MB). When background **SmartTube** streaming is also active, SmartTube consumes ~190 MB extra (**319 MB**, Swap 47 MB)—compared to **~632 MB** measured with Sharp Home's built-in offline `LocalAudioPlayer` MP3 engine.

### 3. Clean RAM Release & `+5 min` Rebound Verification

Triggered via real D-pad input (`BACK → LEFT → OK`) on Sharp Home after 30 minutes of uptime:

| Test Mode | Before Clean | Immediately After Clean | +5 min After Clean | Net Retained at +5 min |
| :--- | :---: | :---: | :---: | :---: |
| **Sharp Home (Music = Off)** | **509 MB** (254 procs) | **688 MB** (+179 MB, 245 procs) | **661 MB** (-27 MB rebound, 244 procs) | **+152 MB (85% retained)** |
| **Sharp Home (Music = SmartTube)** | **406 MB** (257 procs) | **681 MB** (+275 MB, 247 procs) | **573 MB** (-108 MB *) | **+167 MB (61% retained)** |

> \* In the clean silent run, **85% (+152 MB)** of reclaimed RAM stayed free after 5 minutes (background apps did not immediately reclaim it). In the SmartTube run, the 5-minute checkpoint coincided with Photo Frame auto-relaunching SmartTube (`org.smarttube.stable/.PlaybackActivity`), yet still retained **+167 MB** net free RAM.

---

## Restore & Reversibility Boundaries

Run the restore script to revert settings from `scripts/backup_original_settings.json`, remove **only Sharp Home's own entries** from accessibility and notification listener lists (preserving all third-party services), and **uninstall `tw.rock.sharphome` by default** (pass `-KeepApp` if you want to keep the APK installed):
```powershell
.\scripts\99_restore_sharp_tv.ps1 -TvIp <TV_LAN_IP>

# If the TV had already been modified by an older script before creating a backup
# (backup JSON flags suspectedPreModified=true), force Android TV stock defaults (incl. screen_off_timeout=1200000):
.\scripts\99_restore_sharp_tv.ps1 -TvIp <TV_LAN_IP> -UseStockDefaults
```

**Reversibility Boundaries**:
- **Automatically & verifiably restored**: All `global` / `system` / `secure` keys, `location_providers_allowed` (`+`/`-` readback-verified), `appops` (readback-verified), Sharp Home services, and the `tw.rock.sharphome` package itself. `02`, `03`, and `build_and_install.ps1` share the same `scripts/backup_original_settings.json` and back up before making changes or launching the app.
- **Pre-modified backup detection**: If a backup is created on a TV that already exhibits optimization or Sharp Home changes (e.g., `0.5` animation scale or `screen_off_timeout=2147483647`), the JSON records `"suspectedPreModified": true` with a warning so you can audit the file or use `-UseStockDefaults`.
- **Manual steps required**:
  1. Any preloaded system apps manually disabled in TV Settings → Apps must be re-enabled in the TV Settings UI.
  2. If `backup_original_settings.json` is missing, the script falls back to Android TV standard defaults (including `screen_off_timeout=1200000`) and prints a clear warning.

#### Recommended Real-TV Verification Procedure (for TVs previously tuned by older versions)
1. Snapshot current state via `adb shell settings list global`, `system`, and `secure`.
2. Run `.\scripts\99_restore_sharp_tv.ps1 -TvIp <TV_LAN_IP> -UseStockDefaults`.
3. **Rename any existing `scripts\backup_original_settings.json`** so the next step creates a fresh backup instead of reusing the old one.
4. Install `sharp_home.apk` (`adb install -r sharp_home.apk`).
5. Run `02_optimize_sharp_tv.ps1` → `03_enable_sharp_home.ps1` → `99_restore_sharp_tv.ps1`.
6. Confirm backed-up fields match before/after Step 5, `99` exits with 0 failures, and Sharp Home no longer launches after reboot (then reinstall `sharp_home.apk` when ready).

---

## Changelog Summary

See **[CHANGELOG.md](CHANGELOG.md)** ([繁體中文版](CHANGELOG.zh-TW.md)) for the full version breakdown and UTC+8 timeline (including **Claude static source-code reviews — not device-verified — starting `2027-01-01 20:20`**):

- **v1.9.1 (`2027-01-02 02:30`)**: Security & sleep hardening following multi-AI review of `v1.9.0`: restored finite `screen_off_timeout` & `sleep_timeout` (saved original or 20 min default) on `MainActivity.onPause()` so idling in SmartTube/HDMI still sleeps; bound `LocalUploadServer` exclusively to the single LAN IPv4 interface; added 5-strike PIN lockout (`HTTP 429` + immediate server shutdown & TV modal close); restricted `POST /api/delete` strictly to files recorded in the QR uploader manifest (pre-existing camera/SD photos return `403`); documented trusted-LAN HTTP scope & SmartTube best-effort behavior; expanded tests to **71 PowerShell/E2E + 84 Java = 155 passing checks** (all 3 fixes live-verified on Sharp LC-U35T).
- **v1.9.0 (`2027-01-02 01:48`)**: Added **Offline Personal Photo Frame & Local MP3/FLAC playback** (`LocalMediaRepository` + native `MediaExtractor`/`OMX.google.*`/`AudioTrack` PCM engine bypassing MT5890's silent DSPMP3 codec, 0.67s startup / 2% CPU), **On-demand Offline QR Code & PIN-protected LAN HTTP Uploader** (`QrCodeGenerator` + `LocalUploadServer`), **Smart 8-Slot Dynamic Dock** (top 5 ranked by usage + fixed `All Apps`, `Sharp Settings`, `Clean RAM`), **Photo & Music Source selectors** (`Mixed` / `Local` / `Spotify Top 50` / `SmartTube Top Views` / `Off` using public online view counts), `READ/WRITE_EXTERNAL_STORAGE` grant & `-KeepApp` revoke, and expanded tests (71 PowerShell/E2E + 77 Java = 148 passing checks).
- **v1.8.1 (`2027-01-01 23:40`)**: Added `*backup_original_settings*.json` to `.gitignore`, target device/API guard (`LC-U35T` / API 23, override with `-Force`), strict allowlist validation on restored backup JSON keys/packages/modes, exit-code checks on every `build_and_install.ps1` step, full `-KeepApp` cleanup (revokes `WRITE_SECURE_SETTINGS`, resets `WRITE_SETTINGS`, stops app, and gates `BootReceiver` on `HomeGuardService`), 3 MB + `inJustDecodeBounds` album art cap, single-source Photo Frame dimming (eliminates double-dimming), full `localStorage` validation, 4×4 paginated All Apps modal, and expanded Mock ADB tests (71 PowerShell/E2E + 56 Java = 127 passing checks).
- **v1.8.0 (`2027-01-01 22:55`)**: Added **Language selector** (English default, Traditional Chinese switchable) and **Weather Location setting** (System timezone default + D-pad QWERTY keyboard for English cities); applied security hardening (`escapeHtml`, `usesCleartextTraffic="false"`, HTTPS-only, `setAllowFileAccess(false)`, 2 MB / 10 MB caps), fixed `d8` command-line limit via `classes.jar`, and bundled post-`v1.7.1` Mock ADB E2E tests and English-first bilingual docs into the release.
- **v1.7.1 (`2027-01-01 21:07`)**: Android 6 remote exit-code capture (`__ADB_RC=$?`), pre-launch backup in `build_and_install.ps1`, pre-modified backup detection & `-UseStockDefaults`, `screen_off_timeout=1200000` fallback, readback verification for location & `appops`, and transparent permissions table. *(Note: Mock ADB E2E tests and English-first README were committed to `main` after the `v1.7.1` tag and first shipped in `v1.8.0`.)*
- **v1.7.0 (`2027-01-01 20:50`)**: First major open-source hardening pass following Claude's initial source-code review (`20:20`): automatic settings backup/restore, non-destructive service-list merge, wired `eth0` guard for `-DisableWifi`, Android 6 `+`/`-` location syntax, modular split of `MainActivity.java` into 6 classes, automated tests, and security notices.
- **v1.6.0 – v1.6.2 (`2027-01-01 19:20 – 20:10`)**: Sharp Home Settings modal, offline 10-image cache slideshow fallback, and true hardware standby via `WRITE_SECURE_SETTINGS`.
- **v1.5.0 – v1.5.2 (`2027-01-01 18:30 – 19:00`)**: Idle Photo Frame mode with automatic Spotify start-and-return polling and RAM-clean media card clearing.
- **v1.4.0 – v1.4.4 (`2027-01-01 17:45 – 18:15`)**: Renamed to Sharp Home; added embedded Mini Media Card (Spotify + SmartTube), ghost-playing recovery, and cross-app auto-mute.
- **v1.3.0 – v1.3.5 (`2026-12-30 23:45 – 2027-01-01 17:34`)**: High-volume landscape wallpaper pools with 200-ID deduplication, numpad `0`–`5` previews, `98px` slim dark right weather rail, and cold-boot / standby-wake HDMI guard fix.
- **v1.0.0 – v1.2.6 (`2026-12-30 19:00 – 21:20`)**: Bundled 22 public root CAs for Android 6 HTTPS, zero-ghosting Mali GPU UI, Wallhaven API + 1080p downsampling cache, one-click RAM cleaner, and non-root boot/Home guard.

---

## License

Released under the [MIT License](LICENSE).

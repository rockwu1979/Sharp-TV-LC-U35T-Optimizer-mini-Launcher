> **Language / 語言**：[English (Default)](README.md) | **繁體中文（台灣）**

# Sharp LC-U35T（Android TV 6.0.1）老舊智慧電視深度優化與 Sharp Home 精簡首頁

這是一套針對 **Sharp 4K 智慧電視（型號 `LC-U35T`，Android TV 6.0.1 / MediaTek MT5890 / 1.31 GB RAM）** 的完整系統健檢、效能微調、SmartTube 最佳化，以及專屬 **「Sharp Home（`tw.rock.sharphome` v1.9.1）」** 精簡首頁的開源專案。

所有系統調整皆在 **免 Root（Non-Root）** 環境下透過 ADB 完成；優化與啟用腳本在修改前會自動將電視原本的設定快照至 `backup_original_settings.json`，並可透過 [scripts/99_restore_sharp_tv.ps1](scripts/99_restore_sharp_tv.ps1) 讀回備份還原系統設定與移除 App（詳細還原邊界請見下方 [還原原廠狀態與邊界說明](#還原原廠狀態與邊界說明)）。

> **免編譯直接下載安裝**：前往 [Releases 頁面](https://github.com/rockwu1979/Sharp-TV-LC-U35T-Optimizer-mini-Launcher/releases/latest) 下載最新簽名好的 `sharp_home.apk`（約 132 KB）。完整版本演進請見 [CHANGELOG.zh-TW.md](CHANGELOG.zh-TW.md)（[English Changelog](CHANGELOG.md)）。

> [!CAUTION]
> **重要安全提醒（必讀）**：Sharp LC-U35T 的 Android 系統安全性修補停留在 **2018-08-05**。完成優化、安裝並確認一切運作正常後，**務必回到電視「設定 → 開發人員選項」關閉「網路偵錯 / USB 偵錯（5555 埠）」**，避免同區網內未授權的裝置透過 ADB 存取您的電視。

---

## 實機畫面預覽

| SD 卡個人相片＋離線本機 MP3 迷你播放卡（v1.9.0） | Sharp Home 專屬設定頁面（11 項設定，v1.9.0） |
| :---: | :---: |
| ![個人相片與本機 MP3 播放卡](docs/screenshots/home_v190_local_mp3.png) | ![Sharp Home 設定頁面](docs/screenshots/home_v190_settings.png) |

| 電子相框模式（隱藏程式列＋調暗＋30 秒換圖＋背景音樂） | Spotify 內嵌迷你播放卡（夕陽晚霞） |
| :---: | :---: |
| ![電子相框模式](docs/screenshots/home_v150_photoframe.png) | ![Spotify 內嵌迷你播放卡](docs/screenshots/home_v140_spotify_card.png) |

---

## 硬體規格與瓶頸診斷

| 項目 | 實測規格 / 瓶頸發現 |
| :--- | :--- |
| 電視型號 | Sharp `LC-U35T`（Android TV 6.0.1 / API 23 / 安全性修補 2018-08-05） |
| 處理器 SoC | MediaTek `MT5890`（4 核心 ARMv7 **32-bit**：2× Cortex-A17 + 2× Cortex-A7） |
| 實體記憶體 | 可用 RAM 僅 **1.31 GB**（`1370620 kB`）+ 283 MB ZRAM |
| 螢幕與渲染 | 物理 1920×1080（`lcd_density=320`，WebView CSS 邏輯解析度 `960×540`） |
| 影片硬解上限 | MediaTek 硬解器上限為 `1,105,920 blocks/s`（4K 僅達 ~34fps；1080p 60fps AVC 最穩） |
| 憑證過期問題 | 系統 `/system/etc/security/cacerts/` 停留在 2018 年，缺少 Let's Encrypt (`ISRG Root X1`) 與 Google Trust Services (`GTS Root R1~R4`)，導致現代天氣與圖庫 HTTPS 連線報 `ERR_CERT_AUTHORITY_INVALID` |

---

## 完整優化流程（四階段）

### 階段一：ADB 連線與系統唯讀健檢
1. 電視進入 **設定 → 關於 → 連續按 7 次版本號碼** 開啟開發人員選項，再啟用 **網路偵錯 / USB 偵錯**。
2. 執行唯讀健檢腳本蒐集硬體、記憶體、編碼器與常駐服務狀態：
   ```powershell
   .\scripts\01_collect_health_check.ps1 -TvIp <電視區網IP>
   ```

### 階段二：底層系統瘦身與自動備份效能微調
執行系統優化腳本（腳本會在改動前自動備份原值至 `backup_original_settings.json`，並於每項設定寫入後讀回驗證；若確認電視走有線網路 `eth0`，可加上 `-DisableWifi` 停止背景每 15 秒空掃 Wi-Fi，腳本會先驗證該 IP 確為啟用中的 `eth0`，若誤用於 Wi-Fi 連線將自動中止不改動任何設定）：
```powershell
.\scripts\02_optimize_sharp_tv.ps1 -TvIp <電視區網IP> -DisableWifi
```
主要優化項目：
- 關閉背景 Wi-Fi / BLE 掃描與電視無用的定位服務（使用 Android 6 正統 `location_providers_allowed -gps` / `-network` 語法並讀回驗證）。
- 系統介面與視窗轉場動畫加速為 `0.5x`。
- 關閉按鍵觸控回饋、鎖屏／撥號音效、錯誤回報與安裝驗證器以減少背景喚醒。
- 使用 `appops set <pkg> WAKE_LOCK ignore` 限制閒置系統服務背景喚醒。
- （選用，需於電視手動操作）透過電視原生 **設定 → 應用程式 → 系統應用程式**「解除安裝更新 → 停用」已停服或吃記憶體的預載 App（Google Play 音樂、電影、遊戲、意見回饋、舊版 YouTube）。
  > **Android 6.0.1 重要提醒**：Android 6 沒有 `cmd package install-existing`，請**勿**對系統 App 執行 `pm uninstall --user 0`，否則無法單獨還原；請一律使用原生設定「停用」搭配 `appops`。

### 階段三：SmartTube（`armeabi-v7a`）針對 MT5890 硬體微調
安裝 **SmartTube Stable (`org.smarttube.stable`, `armeabi-v7a` 32-bit)** 後，依 MT5890 硬解與音軌實測特性套用以下設定，可同時改善 **當機 ANR、卡頓 lag、SABR 讀取異常與倍速播放無聲音**：

| 設定路徑 | 建議值 | 實測技術原因 |
| :--- | :--- | :--- |
| 影片格式預設 | **1080p 60fps AVC** | MT5890 硬解 1080p AVC 負載遠低於 4K VP9，起播最穩定 |
| 開發人員選項 → 偏好 AVC 大過 VP9 | **開啟** | 避開老舊 VP9 軟／硬解切換不穩問題 |
| 開發人員選項 → 隧道式播放 | **關閉** | 隧道模式在 MT5890 換片易死鎖 `MediaCodec.createByCodecName` 導致 ANR，且鎖死 `DIRECT\|HW_AV_SYNC` 音軌造成倍速播放無聲音；關閉後回歸 `MIXER` 音軌 |
| 影片緩衝區大小 | **高** | 搭配有線網路降低中段轉圈 lag |
| 一般 → 網路設定 → 網路引擎 | **Cronet** | 取代 OkHttp，改善 SABR 串流讀取異常 |
| 一般 → 背景播放 | **只有聲音 (按首頁鍵)** | 播音樂／Podcast 時按 Home 鍵退回 Sharp Home 持續背景出聲並顯示迷你播放卡 |
| 使用者介面 → 卡片預覽 | **停用** | 降低 1.31 GB RAM 滑動卡片時的記憶體尖峰與掉幀 |
| 自動幀率切換 (AFR) | **關閉** | 避免換片黑屏閃爍與音畫同步異常 |

### 階段四：打造並部署專屬「Sharp Home」(`tw.rock.sharphome` v1.9.1)

專為老舊 Android TV 6.0.1 與 1.31 GB RAM 量身打造的極輕量電視首頁 App（[launcher/](launcher/)，約 132 KB）：

#### 核心特色
- **本機 SD 卡／電視個人相片輪播＋原生離線 MP3/FLAC 播放器（`LocalMediaRepository` ＋ `LocalAudioPlayer`）**：
  - 自動掃描外接可攜式 SD/USB（`/storage/<UUID>/`）與電視內建儲存的個人相片（`JPG`/`PNG`/`WEBP`）與音樂（`MP3`/`M4A`/`FLAC`/`OGG`/`WAV`）；個人相片以 1080p `RGB_565` 輸出至快取並透過 `https://local.sharphome/` 安全提供（維持 `setAllowFileAccess(false)`）。
  - 採用純原生 **`MediaExtractor` ＋ `MediaCodec`（優先選用 `OMX.google.*` 軟體解碼器）＋ `AudioTrack`** 直接輸出 16-bit PCM，徹底避開 MediaTek MT5890 原廠 `OMX.MTK.AUDIO.DECODER.DSPMP3` 無聲陷阱，實測 **0.67 秒離線開播、CPU 僅 2%、零斷音**，並整合青藍色 `本機 MP3` 迷你播放卡（含 `⏹ 停止` 鍵）。
  - 設定選單支援 **相框圖片來源**（`混播（預設）`／`內建（SD/電視）`／`網路`）與 **相框背景音樂**（`混播（預設）`／`內建 MP3`／`Spotify（熱門榜）`／`SmartTube（最高點播）`／`關閉`），即時顯示偵測到的本機相片與曲目數。
- **隨開即用離線 QR Code ＋區網 HTTP 手機上傳功能（`QrCodeGenerator` ＋ `LocalUploadServer`）**：
  - 內建零第三方依賴之 ISO/IEC 18004 離線 QR Code 產生器（Version 3-M / 4-M 銳利向量 SVG），點選程式列「掃碼上傳」才暫時開啟並**僅綁定單一區網 IPv4 介面**之 HTTP 伺服器（預設 `8765` 埠），每次隨機產生 6 位數安全 PIN（常數時間比對，**連續錯誤 5 次立即回傳 `HTTP 429` 並自動關閉伺服器與電視視窗**）。
  - 適用**受信任的家庭區網**：手機或電腦免裝 App 掃碼即可多選上傳相片與 MP3/FLAC（8 KB 串流寫入零 OOM、單檔上限 30 MB、優先寫入外接 SD 卡、保留 20 MB 緩衝），**刪除權限嚴格限定僅能刪除本 QR 功能上傳之檔案**（原本相機／SD 卡既有相片一律回傳 `403` 保護），關閉彈窗、離開首頁或閒置 15 分鐘立即關埠。*（採明文 HTTP 以便瀏覽器零設定使用，請勿於公共或不可信任 Wi-Fi 開啟。）*
- **8 格智慧動態程式列**：
  - 前 5 格依使用次數自動往前推送（預設 `SmartTube`、`掃碼上傳`、`Spotify`、`電視 / 訊號源`、`電子相框`，從「所有應用程式」開啟的第三方 App 也會自動參與排序）；後 3 格固定為 `所有應用程式` ＋ `Sharp 設定` ＋ `清理背景程式`。
- **公開網路點播熱門曲目模式（Spotify 熱門榜 ＋ SmartTube 最高點播音樂）**：
  - **Spotify（熱門榜）**：無暫停中既有工作階段時，自動播放 **Spotify Global Top 50** 全球網路最高點播榜，出聲後自動退回電子相框。
  - **SmartTube（最高點播）** *（最佳努力機制）*：直接沿用上次登入帳戶（絕不硬寫任何個人帳號），於電子相框觸發後的 28 秒限時視窗內自動切至「音樂」題材分頁，解析畫面上各張卡片的 YouTube 公開觀看次數（`萬`/`億`/`K`/`M`/`views`），自動點播觀看數最高的音樂影片並在背景播放。*（依賴 SmartTube 現行介面元件結構，若日後 SmartTube 改版導致無效，可改用內建 MP3 或 Spotify 熱門榜。）*
- **雙語介面（預設英文＋繁體中文即時切換）與動態天氣地區設定**：
  - 預設採 **英文版（English）**，可在「Sharp 設定」中即時切換為 **繁體中文**（全介面立即生效、免重開）。
  - **預設系統內定位置**：透過 Android 系統時區自動對應城市與座標（零定位權限、不外洩 IP）。
  - **自訂英文城市名稱**：在地區設定按確定鍵開啟遙控器友善的 **QWERTY 螢幕鍵盤**（同時支援外接鍵盤），輸入任一英文城市名（如 `Kaohsiung`、`Tokyo`、`London`）即透過 Open-Meteo Geocoding API 解析座標並更新當地天氣。
- **全面安全強化與正統 TLSv1.2 憑證驗證（`SslHelper`）**：
  - 內嵌官方公開根憑證共 22 張，全域禁止明文 HTTP（`usesCleartextTraffic="false"`、跨重導向強制 HTTPS-only），並設 2 MB / 10 MB 下載大小硬上限。
  - WebView 關閉 `setAllowFileAccess(false)` 與 `setAllowContentAccess(false)`、封鎖外部頂層跳轉，並以 `escapeHtml()` 防護 DOM XSS。
- **超纖細暗色系右側一週天氣預報＋大面積風景留白**：
  - 直連免費 [Open-Meteo API](https://open-meteo.com/) 顯示系統時區預設城市，或於 **Sharp 設定 → 地區設定** 透過螢幕鍵盤自訂全球任一英文城市的即時天氣與 7 天預報。
  - 右側採 `98px` 超纖細低調霧暗色系直列延伸至程式列上方。
- **萬張級情境自動動態背景圖＋三層容錯離線輪播**：
  - 由 `WallpaperRepository` 串接 **Wallhaven 公開寬螢幕免費圖庫 API**（`categories=100&purity=100&ratios=landscape&atleast=1920x1080&sorting=random`），內建 24 張洗牌佇列與跨重開 200 張歷史去重。
  - **三層容錯保底**：Wallhaven → Pexels 備援圖庫 → **本機已快取 10 張 1080p 圖離線輪播**。
  - 依天氣與時間自動切換 5 大情境：🌧️ 下雨優先、🌅 凌晨日出、🌇 下午黃昏、🌃 晚上世界夜景、🏞️ 白天晴朗。
- **左下角內嵌「迷你媒體播放卡」（Spotify ＋ SmartTube 雙支援）**：
  - 由 `MediaSessionMonitor` 搭配 `MediaBridgeService` 監聽 Android `MediaSession`，背景播放時自動浮出專輯封面／影片縮圖、標題、歌手／頻道、即時進度條與 4 顆遙控器控制鍵（Spotify 綠點／SmartTube 紅點）；沒播時完全隱藏。
  - **跨 App 自動靜音切換**：從首頁開啟不同影音 App 時，自動停止並清理原本背景播放程式；按 **「⚡ 清理背景程式」** 亦可一鍵停止音樂並清除小卡釋放 RAM。
  - 內建背景圖片降優先權、播音樂時跳過 4K 重壓縮、狀態節流與「假播放靜音」偵測喚醒。
- **電子相框模式＋真正硬體休眠自動關機＋專屬設定頁**：
  - 由 `PowerController` 管理亮度、螢幕常亮與自動待機；點選底部 **「Sharp 設定」** 可自訂自動進入電子相框時間（預設 5 分鐘）、自動關機待機時間（預設 30 分鐘）、相框亮度（預設 20%）、換圖間隔（預設 30 秒）、無音樂自動播 Spotify 開關，並可一鍵前往原廠系統設定。
  - 自動關機觸發時會同步設 `screensaver_enabled=0`、`sleep_timeout=10000` 與 `screen_off_timeout=10000`，確保電視進入真正硬體待機（`Asleep`）而非 Google Backdrop 螢幕保護程式（`Dreaming`）；而當您**離開 Sharp Home（`onPause`）切往其他 App 或 HDMI 訊號源**時，會自動寫回有限休眠時間（原值或預設 20 分鐘），避免看劇睡著導致電視整晚常亮。
- **零殘影操作與免 Root 開機／待機自動導向**：
  - 移除高斯模糊與位移動畫，左右連按零殘影。
  - `BootReceiver` + `HomeGuardService` 處理冷開機防 Sharp HDMI/TV 蓋過、遙控器待機喚醒回首頁、實體 Home 鍵 0 秒瞬回首頁，主動點選「電視 / 訊號源」則自動放行。

#### 模組化專案結構
```text
sharp-tv-optimizer/
├── launcher/
│   ├── AndroidManifest.xml
│   ├── build_and_install.ps1              # 免 Android Studio 建置、簽名與安全合併安裝腳本
│   ├── assets/                            # index.html 與 22 張官方公開根憑證
│   └── src/tw/rock/sharphome/
│       ├── MainActivity.java              # Activity 生命週期、WebView、遙控器按鍵與薄型 TvBridge
│       ├── SslHelper.java                 # 22 張內嵌公開根憑證與 TLSv1.2 HTTP 傳輸
│       ├── WallpaperRepository.java       # Wallhaven 隨機池、1080p 降採樣、10 張 LRU 快取與離線輪播
│       ├── LocalMediaRepository.java      # 外接 SD/USB 與內建相片／音訊掃描與可寫目標路由
│       ├── LocalAudioPlayer.java          # 原生 MediaExtractor + OMX.google 軟解 + AudioTrack PCM 播放器
│       ├── QrCodeGenerator.java           # 零依賴離線 ISO/IEC 18004 QR Code 產生器（V3-M/V4-M SVG）
│       ├── LocalUploadServer.java         # 隨開隨關 PIN 保護區網 HTTP 上傳與媒體管理伺服器
│       ├── MediaSessionMonitor.java       # Spotify/SmartTube 雙支援、假播放偵測與跨 App 靜音
│       ├── PowerController.java           # 電子相框亮度、多來源背景音樂與硬體休眠自動關機
│       ├── SharpHomeLogic.java            # 零 Android 相依純 Java 核心邏輯（可供 JDK 直接單測）
│       ├── HomeGuardService.java          # 無障礙服務：Home 鍵瞬回、開機守護與限時 SmartTube 音樂引導
│       ├── BootReceiver.java              # 開機廣播接收器（受 HomeGuardService 狀態閘門保護）
│       └── MediaBridgeService.java        # 通知監聽器橋接 MediaSession
├── scripts/
│   ├── lib/adb_common.ps1                 # 共用嚴格 ADB 檢查、讀回驗證、冒號清單增刪、eth0 防呆與備份
│   ├── 01_collect_health_check.ps1        # 唯讀系統健檢
│   ├── 02_optimize_sharp_tv.ps1           # 自動備份＋系統微調（含 -DisableWifi 有線防呆）
│   ├── 03_enable_sharp_home.ps1           # 安全合併啟用 Sharp Home 服務與權限
│   ├── benchmark_ram.ps1                  # 可重複執行冷開機記憶體對照與 Clean RAM 回彈測試腳本
│   └── 99_restore_sharp_tv.ps1            # 讀回原值備份、移除自己服務並預設解除安裝 Sharp Home
├── tests/
│   ├── run_tests.ps1                      # PowerShell AST、adb_common 單測、Java 單測、安全掃描與 Mock ADB 整合測試（79 項）
│   ├── mock_adb.cmd / mock_adb.ps1        # Android 6 行為模擬器（shell 本地 exit=0、__ADB_RC、定位 +/- 語法）
│   └── java/SharpHomeLogicTest.java       # SharpHomeLogic 與 QrCodeGenerator 純 Java 單元測試（84 項斷言）
├── CHANGELOG.md / CHANGELOG.zh-TW.md      # v1.0.0 ～ v1.9.1 雙語完整版本更新細項
└── README.md / README.zh-TW.md            # 英文優先預設首頁與繁體中文完整說明
```

#### 權限清單與用途透明說明

Sharp Home 為了在免 Root 的 Android TV 6.0.1 上實現「實體 Home 鍵瞬回」、「背景播放小卡」與「自動關機真正硬體休眠」，會請求以下較高權限；所有權限皆只用於本機電視控制、絕不回傳任何外部伺服器，且還原時可完整撤銷：

| 權限／服務 | 用途與對應原始碼 | 還原與撤銷方式 |
| :--- | :--- | :--- |
| **`WRITE_SECURE_SETTINGS`** | **較高系統權限**，僅在 [PowerController.java](launcher/src/tw/rock/sharphome/PowerController.java) 中於「自動關機」觸發時寫入 `screensaver_enabled=0` 與 `sleep_timeout=10000`（避開 Android TV 跳進 Google Backdrop 螢幕保護程式，改為真正硬體休眠），並於下次喚醒時恢復 `sleep_timeout=-1`。若不需要自動關機功能，可略過 `pm grant` 不授權。 | 執行 `99_restore_sharp_tv.ps1` 預設會解除安裝 App，或手動執行 `pm revoke tw.rock.sharphome android.permission.WRITE_SECURE_SETTINGS` |
| **`WRITE_SETTINGS`** (`appops`) | 僅在 [PowerController.java](launcher/src/tw/rock/sharphome/PowerController.java) 中調整 `screen_off_timeout` 配合自動關機與喚醒恢復。 | 解除安裝或 `appops set tw.rock.sharphome WRITE_SETTINGS default` |
| **`BIND_ACCESSIBILITY_SERVICE`** (`HomeGuardService`) | 在 [HomeGuardService.java](launcher/src/tw/rock/sharphome/HomeGuardService.java) 中僅用於：(1) 攔截實體 `KEYCODE_HOME` 與開機／喚醒回首頁；(2) **僅在電子相框主動選擇 `SmartTube（最高點播）` 後的 28 秒限時視窗內**（`packageNames` 嚴格限定 Leanback、Sharp TV 與 SmartTube）確認上次登入帳戶、切換「音樂」分頁並點選公開觀看數最高的音樂卡片。平時手動使用完全不介入，絕不讀取其他 App 或密碼。 | `99_restore_sharp_tv.ps1` 只從冒號清單移除自身項目，保留其他無障礙服務 |
| **`READ_EXTERNAL_STORAGE` 與 `WRITE_EXTERNAL_STORAGE`** | 僅在 [LocalMediaRepository.java](launcher/src/tw/rock/sharphome/LocalMediaRepository.java) 與 [LocalUploadServer.java](launcher/src/tw/rock/sharphome/LocalUploadServer.java) 中用於掃描 SD 卡／電視個人相片與音樂供離線電子相框輪播，以及寫入／刪除經 PIN 驗證之區網 QR 上傳檔案。 | 執行 `99_restore_sharp_tv.ps1` 預設解除安裝，加 `-KeepApp` 亦會自動 `pm revoke` 雙雙撤銷 |
| **`BIND_NOTIFICATION_LISTENER_SERVICE`** (`MediaBridgeService`) | 僅用於向系統 `MediaSessionManager` 取得目前正在播放的媒體資訊（歌名、進度、控制按鈕），不讀取一般通知內容。 | `99_restore_sharp_tv.ps1` 只從冒號清單移除自身項目，保留原廠通知服務 |
| **`KILL_BACKGROUND_PROCESSES`** | 僅在按下「⚡ 清理背景程式」或切換不同影音 App 時清理非核心背景 App，保護所有系統、Sharp 與 MediaTek 核心套件。 | 僅在使用者操作時觸發 |

#### 遙控器操作一覽
- **`◀` `▶`**：選擇項目　｜　**`●` 確定**：開啟／執行
- **`▲`**：播音樂時焦點上移至迷你播放卡（無音樂時手動更新天氣）
- **`▼`**：立刻從免費圖庫隨機換一張背景圖
- **數字鍵快捷預覽**：`1` 夜景 ｜ `2` 雨天 ｜ `3` 日出 ｜ `4` 黃昏 ｜ `5` 白天 ｜ `0` 恢復自動 ｜ **`9` 立即預覽電子相框模式**

#### 自行編譯、安裝與自動化測試（免 Android Studio / 免 Gradle）
只需 **OpenJDK 17** 與 **Android SDK (`platforms/android-34` + `build-tools/34.0.0`)**：
```powershell
# 1. 執行自動化測試套件（無需連接電視：79 項 PowerShell/Mock ADB E2E + 84 項 Java = 163 項）
.\tests\run_tests.ps1

# 2. 編譯、簽名、安裝並以安全合併方式授權所有服務
.\launcher\build_and_install.ps1 -TvIp <電視區網IP> -JdkPath "<JDK17路徑>" -SdkPath "<AndroidSDK路徑>"

# 若為下載 Release APK 手動安裝，接著執行此腳本一鍵合併啟用所有服務與權限：
.\scripts\03_enable_sharp_home.ps1 -TvIp <電視區網IP>
```

> 完成設定與確認運作正常後，請務必回到電視開發人員選項關閉 **網路偵錯 / USB 偵錯（5555 埠）**。

---

## 實機記憶體基準測試（SHARP LC-U35T，總 RAM `1338 MB`）

以下數據皆直接取自 Sharp `LC-U35T` 實機 `/proc/meminfo`，統一採用與 Sharp Home App 一致的公式：**`可用 RAM = floor((MemFree + Buffers + Cached) / 1024)` MB**。您可在自家電視執行以下腳本重現冷開機對照（會產出可匯入 Google Sheets 的原始 CSV 與 Markdown 中位數摘要）：

```powershell
.\scripts\benchmark_ram.ps1 -TvIp <電視區網IP>
```

### 1. 歷史首次系統狀態基準（優化前／Sharp Home 開發前單次快照）

| 紀錄日期（UTC+8） | 當時系統狀態 | 可用 RAM | zRAM Swap 已用 | 說明 |
| :--- | :--- | :---: | :---: | :--- |
| **2026-12-27 00:23** | **完全未優化原廠首次健檢**（連開 7 天 11 小時，含 Wi-Fi／舊第三方 App／原廠常駐服務） | **460 MB** | **149 / 283 MB（53%）** | 未做任何優化前的系統原狀，zRAM 壓縮過半 |
| **2026-12-30 18:29** | **首次深度診斷**（初期優化後、Sharp Home 出現前；連開 3 天 15 小時，Leanback + SmartTube + Spotify 駐留） | **513 MB** | **82 / 283 MB（29%）** | 開始 fine-tune 與自製 Launcher 前的實機基準 |

### 2. 冷開機 3 輪中位數對照（2027-01-02，各組皆已套用 `02_optimize` 優化）

每組皆執行 **3 次完整冷開機**（待 `sys.boot_completed=1`），於開機後 `+1`、`+5`、`+30` 分鐘採樣取中位數（Median）：

| 開機後時間 | 原廠桌面 Stock Leanback<br>（純靜止待機，3 輪） | Sharp Home（音樂關閉）<br>（5 分鐘後每 30 秒換 1080p 相框，3 輪） | Sharp Home（音樂＝SmartTube）<br>（5 分鐘後相框＋背景 SmartTube，3 輪） | 差值<br>（Sharp 靜音 vs 原廠） |
| :--- | :---: | :---: | :---: | :---: |
| **`+1 min`**（首頁待機） | **576 MB**（561–593）<br>Swap 2 MB · 262 procs | **590 MB**（578–599）<br>Swap 3 MB · 259 procs | **578 MB**（575–607）<br>Swap 3 MB · 258 procs | **+14 MB** |
| **`+5 min`**（相框啟動前） | **578 MB**（564–593）<br>Swap 2 MB · 259 procs | **589 MB**（582–589）<br>Swap 3 MB · 256 procs | **575 MB**（573–598）<br>Swap 3 MB · 255 procs | **+11 MB** |
| **`+30 min`**（穩態） | **606 MB**（549–614）<br>Swap 2 MB · 257 procs | **509 MB**（475–515）<br>Swap 10 MB · 254 procs | **319 MB**（303–405）<br>Swap 47 MB · 257 procs | **-97 MB**（※） |

> ※ **誠實工作負載解讀**：
> - **純首頁待機（`+1m`、`+5m`）**：Sharp Home 與原廠 Leanback 打平且略優（**+11 ~ +14 MB**，常駐程序略少），同時提供即時 7 天天氣、動態桌布與零廣告推薦列。
> - **30 分鐘穩態（`+30m`）**：原廠桌面全程完全靜止，而 Sharp Home 在 `+5m` 進入電子相框後**每 30 秒自動抓圖並渲染一張 1080p 新桌布（25 分鐘累計換圖約 50 次）**，WebView 圖片快取自然增長約 ~80 MB（穩態 **509 MB**，Swap 10 MB）；若同時於背景串流 **SmartTube**，SmartTube 會再多占 ~190 MB（降至 **319 MB**，Swap 47 MB）——對比內建原生離線 MP3 引擎（`LocalAudioPlayer`）實測約 **632 MB**，具體呈現離線軟解的記憶體優勢。

### 3. Clean RAM 清理與 `+5 min` 回彈實測

於 Sharp Home 運作滿 30 分鐘後，透過真實遙控器按鍵（`BACK → LEFT → OK`）觸發「清理背景程式」並觀察 5 分鐘後是否回彈：

| 測試模式 | 清理前 (`before_clean`) | 清理後 (`after_clean`) | 清理後 5 分鐘 (`after_5m`) | 5 分鐘淨保留釋放量 |
| :--- | :---: | :---: | :---: | :---: |
| **Sharp Home（音樂關閉）** | **509 MB**（254 procs） | **688 MB**（+179 MB，245 procs） | **661 MB**（僅回彈 -27 MB，244 procs） | **+152 MB（保留率 85%）** |
| **Sharp Home（音樂＝SmartTube）** | **406 MB**（257 procs） | **681 MB**（+275 MB，247 procs） | **573 MB**（-108 MB ※） | **+167 MB（保留率 61%）** |

> ※ 純淨狀態下清理 5 分鐘後仍有 **85%（+152 MB）** 釋放量穩定留存，背景程式並未立刻把記憶體吃回去；SmartTube 組則因剛好第 5 分鐘又觸發電子相框自動重開 SmartTube（`org.smarttube.stable/.PlaybackActivity`），但仍維持 **+167 MB** 淨增。

---

## 還原原廠狀態與邊界說明

執行還原腳本即可依據備份檔案 `backup_original_settings.json` 還原系統設定、從無障礙與通知監聽清單中**僅移除 Sharp Home 自己那兩項**（保留其他第三方服務），並**預設解除安裝 `tw.rock.sharphome`**（若希望保留 App 僅還原設定，可加上 `-KeepApp`）：
```powershell
.\scripts\99_restore_sharp_tv.ps1 -TvIp <電視區網IP>

# 若電視在建立備份前曾跑過舊版腳本（備份檔標記 suspectedPreModified=true），
# 可改用 -UseStockDefaults 強制套用 Android TV 標準預設值（含 screen_off_timeout=1200000）：
.\scripts\99_restore_sharp_tv.ps1 -TvIp <電視區網IP> -UseStockDefaults
```

**還原邊界說明**：
- **可自動精準還原**：所有由 `02_optimize_sharp_tv.ps1`、`03_enable_sharp_home.ps1` 與 `launcher/build_and_install.ps1` 修改的 `global` / `system` / `secure` 設定、定位（`+provider/-provider` 讀回比對）、`appops`（讀回比對）、`Sharp Home` 服務與 App 本身。三支腳本皆共用同一份 `scripts/backup_original_settings.json`，並會在安裝或修改前優先建立備份。
- **已修改狀態備份偵測**：若首次建立備份時偵測到電視已套用過舊版優化（例如動畫倍率已為 `0.5` 或 `screen_off_timeout=2147483647`），備份檔會自動標記 `"suspectedPreModified": true` 並提醒「非原廠值」，可手動核對 JSON 或使用 `-UseStockDefaults`。
- **需手動處理的項目**：
  1. 若您在階段二透過電視原生「設定 → 應用程式」手動停用了預載系統 App（如 Google Play 電影／音樂），需於電視設定介面手動重新「啟用」。
  2. 若 `backup_original_settings.json` 遺失（例如在不同電腦執行還原），腳本會改用 Android TV 標準預設值（含 `screen_off_timeout=1200000`）還原並明確提示警告。

#### 完整實機驗收建議步驟（適用曾跑過舊版腳本的電視）
1. 先執行 `adb shell settings list global`、`system`、`secure` 各存一份現況備查。
2. 執行 `.\scripts\99_restore_sharp_tv.ps1 -TvIp <電視區網IP> -UseStockDefaults` 將設定重置為標準預設值。
3. **將既有的 `scripts\backup_original_settings.json` 改名保存**（避免沿用舊備份而不建新備份）。
4. 安裝 `sharp_home.apk`（`adb install -r sharp_home.apk`）。
5. 依序執行 `02_optimize_sharp_tv.ps1` → `03_enable_sharp_home.ps1` → `99_restore_sharp_tv.ps1`。
6. 比對第 5 步前後的 `settings list` 與備份欄位一致、`99` 回報 0 項失敗、且重開機後不再出現 Sharp Home（確認完成後再重新安裝即可）。

---

## 版本更新紀錄（摘要）

完整版本號細項與真實時間戳（含 **2027-01-01 20:20 導入 Claude 原始碼審查（未實機驗證）** 之完整迭代歷程）請參閱 **[CHANGELOG.zh-TW.md](CHANGELOG.zh-TW.md)**（[English](CHANGELOG.md)）：

- **v1.9.1（2027-01-02 02:30）**：回應 `v1.9.0` 多方靜態審查補強 3 項安全與休眠邊界：離開首頁（`onPause`）自動寫回有限休眠時間（原值或 20 分鐘預設）防看 SmartTube/HDMI 睡著常亮；`LocalUploadServer` 改綁單一區網 IPv4 介面並新增 **PIN 連續錯 5 次立即回傳 `429` 關埠鎖定**；`POST /api/delete` 改以私有上傳清單白名單保護既有相片／音樂（非 QR 上傳檔一律回 `403`）；補齊受信任家庭區網警示與 SmartTube 最佳努力說明，測試擴充至 **71 項 PowerShell/E2E + 84 項 Java = 155 項全過**（3 項修復皆於 Sharp LC-U35T 實機驗收通過）。
- **v1.9.0（2027-01-02 01:48）**：新增 **本機 SD 卡／電視個人相片輪播與原生離線 MP3/FLAC 播放**（`LocalMediaRepository` ＋ `MediaExtractor`/`OMX.google.*`/`AudioTrack` PCM 引擎，避開 MT5890 `DSPMP3` 無聲問題，實測 0.67 秒起播／2% CPU）、**隨開即用離線 QR Code ＋ PIN 保護區網 HTTP 手機上傳**（`QrCodeGenerator` ＋ `LocalUploadServer`）、**8 格智慧動態程式列**（前 5 格依使用次數自動前推＋固定 `所有應用程式`、`Sharp 設定`、`清理背景程式`）、**電子相框相片與音樂來源選單**（`混播`／`內建`／`Spotify 熱門榜`／`SmartTube 最高點播`／`關閉`，以公開網路點播數挑選熱門曲目）、`READ/WRITE_EXTERNAL_STORAGE` 授權與 `-KeepApp` 撤銷，全套測試擴充至 71 項 PowerShell/E2E + 77 項 Java = 148 項全過。
- **v1.8.1（2027-01-01 23:40）**：補齊 `.gitignore` 忽略備份檔、腳本執行前裝置型號／API 23 防呆（支援 `-Force`）、還原備份 JSON 嚴格白名單防命令注入、`build_and_install.ps1` 全流程工具退出碼檢查、`99 -KeepApp` 完整撤權＋停止 App 並讓 `BootReceiver` 於無障礙服務移除後自動靜默不啟動、媒體封面 3 MB＋`inJustDecodeBounds` 降採樣防 OOM、電子相框單一亮度控制（消除雙重變暗）、前端設定全欄位型別範圍驗證與 All Apps 4×4 自動分頁（71 項 PowerShell/E2E + 56 項 Java = 127 項全過）。
- **v1.8.0（2027-01-01 22:55）**：Sharp 設定選單新增 **語系切換（預設英文、可選繁體中文）** 與 **地區設定（預設系統時區內定位置＋遙控器 QWERTY 螢幕鍵盤輸入英文城市名）**；套用安全強化（`escapeHtml()` 防 DOM XSS、全域禁明文 HTTP、HTTPS-only、`setAllowFileAccess(false)`、2 MB / 10 MB 下載上限），修復 Windows `d8` 命令列上限，並納入 `v1.7.1` 之後補上的 Mock ADB 測試與雙語文件。
- **v1.7.1（2027-01-01 21:07｜回應 Claude `20:58` 第二輪原始碼審查）**：修復 Android 6 `adb shell` 不回傳遠端退出碼盲區（`__ADB_RC=$?`）、`build_and_install.ps1` 改於安裝啟動前先備份、新增已修改備份偵測與 `-UseStockDefaults`、無備份 fallback 補齊 `screen_off_timeout`、定位／`appops` 讀回比對驗證與權限透明說明。*（註：Mock ADB 整合測試與英文優先 README 係於 `v1.7.1` tag 之後提交至 `main`，並隨 `v1.8.0` 正式發佈。）*
- **v1.7.0（2027-01-01 20:50｜回應 Claude `20:20` 首次原始碼審查起點）**：腳本全面加入修改前原值備份與精準還原、服務清單單項增刪、`-DisableWifi` 有線 `eth0` 防呆、Android 6 `+provider/-provider` 定位語法；`MainActivity.java` 重構拆分為 6 個專責模組；新增 PowerShell + Java 自動化測試套件與安全提醒。
- **v1.6.0 – v1.6.2（2027-01-01 19:20 – 20:10）**：新增 **Sharp Home 專屬設定頁面**、外網中斷本機快取風景離線輪播，以及透過 `WRITE_SECURE_SETTINGS` 關閉 Backdrop 螢幕保護程式達成真正硬體休眠自動關機（`v1.6.1` 為 Claude 首次審查基準版）。
- **v1.5.0 – v1.5.2（2027-01-01 18:30 – 19:00）**：新增 **電子相框模式**（隱藏程式列、調暗、30 秒換圖、無音樂自動啟動 Spotify 並輪詢 `isMusicActive()` 出聲後返回相框，數字鍵 `9` 預覽）與清理背景同步清除小卡。
- **v1.4.0 – v1.4.4（2027-01-01 17:45 – 18:15）**：正式更名為 **Sharp Home**；新增左下角 **迷你媒體播放卡**（Spotify 綠點＋SmartTube 紅點）、假播放靜音偵測喚醒與跨 App 自動靜音切換。
- **v1.3.0 – v1.3.5（2026-12-30 23:45 – 2027-01-01 17:34）**：萬張級寬螢幕隨機圖庫池＋24 張洗牌＋200 張歷史去重、數字鍵 `0`～`5` 預覽、`98px` 超纖細暗色系右側一週天氣欄，並修復冷開機與待機喚醒停在 HDMI 畫面的問題。
- **v1.0.0 – v1.2.6（2026-12-30 19:00 – 21:20）**：內嵌 22 張公開根憑證解決 Android 6 HTTPS 過期問題、消除 Mali GPU 殘影、串接 Wallhaven 免費圖庫與 1080p 降採樣快取、新增一鍵清理背景程式與免 Root 開機／Home 鍵守護，首版公開發佈。

---

## 授權

本專案採用 [MIT License](LICENSE) 開源釋出。

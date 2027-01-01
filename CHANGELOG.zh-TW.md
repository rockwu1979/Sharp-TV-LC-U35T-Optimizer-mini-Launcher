> **Language / 語言**：[English (Default)](CHANGELOG.md) | **繁體中文（台灣）**

# 版本更新紀錄（Changelog）

本文件完整記錄 **Sharp TV LC-U35T Optimizer & Sharp Home（`tw.rock.sharphome`）** 自初版 `v1.0.0` 至 `v1.9.1` 的每一個版本更新細項、真實時間戳（UTC+8 台灣時間）與 **外部 AI 原始碼審查（Claude，未實機驗證）** 歷程。

## 開發與外部原始碼審查時間軸總覽（UTC+8）

| 時間戳（UTC+8） | 階段 / 版本 | 關鍵里程碑 |
| :--- | :--- | :--- |
| `2026-12-30` (`21:20` 發佈) | `v1.0.0` – `v1.2.6` | 系統健檢與調校、內嵌 22 張根憑證、Wallhaven 隨機圖庫、零殘影首頁與免 Root Home 鍵守護，首次公開發佈 `v1.2.6` |
| `2026-12-31 00:29` | `v1.3.0` – `v1.3.4` | 萬張級寬螢幕隨機池＋200 張去重、數字鍵 `0`～`5` 預覽、`98px` 超纖細暗色右側天氣欄 |
| `2027-01-01 17:34` | `v1.3.5` | 修復冷開機與待機喚醒停在 Sharp HDMI／傳統電視畫面 |
| `2027-01-01 19:52` | `v1.4.0` – `v1.6.1` | 更名 Sharp Home、迷你媒體播放卡（Spotify/SmartTube）、電子相框模式、專屬設定頁與離線快取輪播 |
| `2027-01-01 20:10` | `v1.6.2` | 實機修正自動關機改用 `WRITE_SECURE_SETTINGS` 關閉 Backdrop 螢幕保護程式，實現真正硬體休眠 |
| **`2027-01-01 20:20`** | **🔍 Claude 原始碼審查（未實機驗證）起點** | **開始導入 Claude 針對 `v1.6.1` 進行靜態原始碼審查（未編譯、未實機驗證）**，揪出還原不完整、未備份原值、覆寫他項服務、`-DisableWifi` 斷線陷阱、單一大檔、缺測試與安全提醒等問題 |
| `2027-01-01 20:50` | **`v1.7.0`** | 對應首次審查全面重構：原值備份還原、冒號清單增刪、`eth0` 防呆、拆分為 6 個模組、自動化測試與安全提醒（4 筆細粒度 Commits + Release） |
| **`2027-01-01 20:58`** | **🔍 Claude 第二輪原始碼審查（未實機驗證）** | **Claude 靜態審查 `v1.7.0` 並實跑 38 項 Java 純邏輯單測全過（未實機、未跑 PowerShell）**，進一步指出 Android 6 `adb shell` 退出碼盲區、安裝前備份時機、已修改備份偵測、fallback 漏 `screen_off_timeout` 與權限透明說明等 6 項邊界細節 |
| `2027-01-01 21:07` | **`v1.7.1`** | 對應第二輪審查完成全部 6 項腳本、測試與文件補強，同步更新實機 `v1.7.1` (`versionCode=29`) 並由作者於 Sharp LC-U35T 實機確認 Android 6 遠端退出碼與讀回比對生效 |
| **`2027-01-01 21:14`** | **🔍 Claude 第三輪原始碼審查＋APK 靜態比對（未實機驗證）** | **Claude 靜態審查 `v1.7.1`（`607ff80`）確認無新阻擋問題，並下載比對 `v1.7.1` Release APK 與原始碼**（4 個 assets 逐位元組吻合、版本／權限／類別／字串／簽章均一致；隨後補上 Android 6 Mock ADB 端對端整合測試與雙語英文優先文件） |
| `2027-01-01 22:55` | **`v1.8.0`** | Sharp 設定新增 **語系切換（預設英文＋繁體中文）** 與 **地區設定（系統內定＋遙控器 QWERTY 螢幕鍵盤輸入英文城市名）**；完成安全強化（`escapeHtml` 防 DOM XSS、全域禁明文 HTTP、HTTPS-only、`setAllowFileAccess(false)`、2 MB/10 MB 下載上限），透過 `classes.jar` 解決 `d8` 長度限制，並納入 `v1.7.1` 後補上的 Mock ADB 測試與雙語文件 |
| **`2027-01-01 23:33`** | **🔍 外部靜態 Diff 審查 `v1.8.0`（未實機驗證）** | 逐檔核實 `v1.8.0` 宣稱之安全修復全部屬實無灌水；指出剩餘 10 項腳本層與 UI 細節（`.gitignore`、裝置型號防呆、備份 JSON 防注入、build 退出碼、`-KeepApp` 撤權、封面圖上限、亮度雙套、設定型別驗證、All Apps 分頁與 README 舊文案） |
| `2027-01-01 23:40` | **`v1.8.1`** | 一次修補全部 10 項剩餘腳本安全、UI 與文件細節（71 項 PowerShell/E2E + 56 項 Java = 127 項全過），同步更新實機與 GitHub Release |
| `2027-01-02 01:48` | **`v1.9.0`** | 新增本機 SD/電視個人相片輪播＋原生 `OMX.google.*`/`AudioTrack` 離線 MP3/FLAC 播放、隨開即用離線 QR 掃碼區網 HTTP 上傳、8 格智慧動態程式列、Spotify 熱門榜與 SmartTube 公開觀看數最高音樂模式，實機三模式效能驗證與 148 項測試全過 |
| **`2027-01-02 02:11`** | **🔍 多方靜態審查 `v1.9.0`（Claude / Muse / ChatGPT，未實機驗證）** | Claude 實跑 77 項 Java 單測全過，三方共同指出 3 項關鍵邊界：`onPause` 離開首頁後未恢復休眠逾時、6 位數 PIN 無錯誤次數限制且綁定 `0.0.0.0`、刪除 API 涵蓋非本功能上傳之既有相片 |
| `2027-01-02 02:30` | **`v1.9.1`** | 逐項修補全部 3 項審查發現並於 Sharp LC-U35T 實機驗收通過：`onPause` 恢復有限休眠、單一區網 IP 綁定＋PIN 錯 5 次即關埠（`HTTP 429`）、刪除權限嚴格限定 QR 上傳白名單（原圖回 `403`），全套 155 項測試全過（71 PowerShell/E2E + 84 Java） |

---

## [v1.9.1] — 2027-01-02 02:30（`versionCode=33`）

逐項修補 `v1.9.0` 多方靜態審查指出的 3 項安全性與生命週期邊界，且每一項皆於 Sharp LC-U35T 實機讀回與 HTTP 攻防驗收通過：

- **離開首頁自動恢復有限休眠逾時（`PowerController.onActivityPause`）**：
  - 首次啟動時記錄並持久化系統原本有限的 `SCREEN_OFF_TIMEOUT` 與 `sleep_timeout`（若原值已是 `MAX_VALUE` 或 `10s`，透過 `SharpHomeLogic.sanitizeBackgroundScreenTimeoutMs` / `resolveBackgroundSleepTimeoutMs` 安全回退為 Android TV 預設 20 分鐘 `1,200,000 ms`）。
  - 於 `MainActivity.onPause()` 離開首頁（排除電子相框跳轉音樂返回與自動關機進行中）自動寫回有限休眠時間，避免切去 SmartTube 或 HDMI 睡著螢幕整晚常亮；回到 `onResume()` 時重新接管。
  - *實機驗收*：前景 `2147483647 / -1` → 切進 SmartTube `1200000 / 1200000` → 回首頁 `2147483647 / -1`。
- **PIN 連續錯 5 次立即關埠鎖定＋單一區網介面綁定（`LocalUploadServer.java`）**：
  - 將 `ServerSocket` 由萬用 `0.0.0.0` 改為只綁定偵測到的單一區網 IPv4 位址（實機 `netstat` 確認為 `::ffff:<LAN_IP>:8765 LISTEN`）。
  - 加入失敗計數器與 250ms 退避延遲，**連續錯 5 次立即回傳 `HTTP 429 Too Many Requests`、關閉伺服器埠號**，並通知電視前端自動關閉 QR 彈窗與跳警示 Toast。
  - *實機驗收*：錯 PIN 第 1～4 次回 `403`、第 5 次回 `429` 並立即停止伺服器、第 6 次（即使帶原正確 PIN）無法連線且 `LISTEN` 埠號完全消失。
- **刪除範圍嚴格限定 QR 本功能上傳檔案（`qr_uploaded_files.txt`）**：
  - 於 App 私有目錄記錄經由 `LocalUploadServer` 上傳之檔案 `canonicalPath`（透過 `SharpHomeLogic.isPathAllowedForQrDelete` 驗證）。
  - `/api/info` 對既有的相機／SD 卡相片標記 `deletable: false`，強制打 `POST /api/delete` 試刪非本功能上傳之檔案一律回傳 **`HTTP 403 DELETE_PROTECTED_FILE`**。
  - *實機驗收*：原有 SD 卡 3 張相片皆 `deletable=False` 且刪原圖回 `403`；新由 QR 上傳之測試檔標 `deletable=True` 且刪除回 `200`。
- **透明文件與測試擴充**：
  - 於 QR 彈窗與中英文 README 明載「僅限受信任家庭區網（明文 HTTP）」警示與 SmartTube 介面自動化最佳努力（best-effort）說明。
  - 新增 7 項 Java 單元測試（休眠正規化、PIN 鎖定門檻、刪除白名單），全套測試達 **71 項 PowerShell / Mock ADB + 84 項 Java = 155 項全過**。

---

## [v1.9.0] — 2027-01-02 01:48（`versionCode=32`）

### 本機 SD 卡／電視個人相片與原生離線 MP3/FLAC 引擎
- **`LocalMediaRepository.java`**：自動掃描外接可攜式 SD/USB（`/storage/<UUID>/Pictures`、`DCIM`、`Music`、`MP3` 及外接 App 專屬媒體目錄）與內建儲存空間；內建不重複洗牌佇列，將個人相片轉存為 1080p `RGB_565` JPEG 快取並透過 `https://local.sharphome/` 安全提供（維持 `setAllowFileAccess(false)`）。
- **`LocalAudioPlayer.java`**：因 Sharp LC-U35T（MediaTek MT5890）原生 `MediaPlayer`（`NuPlayer`）會優先選到無聲的 `OMX.MTK.AUDIO.DECODER.DSPMP3` 硬解而無音訊輸出，改寫為純原生 **`MediaExtractor` ＋ `MediaCodec`（強制優先 `OMX.google.*` 軟體解碼器）＋ `AudioTrack`** 16-bit PCM 播放引擎。實機驗證：**0.67 秒離線開播、CPU 僅 2%、可用 RAM 632 MB、零斷音**，並整合青藍色 `本機 MP3` 迷你播放卡（支援上一首／暫停／下一首／`⏹ 停止`）與 `AudioFocus`。

### 隨開即用離線 QR Code ＋ PIN 保護區網 HTTP 上傳
- **`QrCodeGenerator.java`**：零外部依賴之純 Java 離線 ISO/IEC 18004 QR Code 產生器（Byte mode、ECC Level M、Version 3-M `29×29` / Version 4-M `33×33`、8 組遮罩懲罰分自動挑選，輸出含 4-module 留白的銳利 SVG）。
- **`LocalUploadServer.java`**：僅在開啟 QR 上傳彈窗時啟動區網 HTTP/1.1 伺服器（預設 `8765` 埠），關閉彈窗、`onPause`、`onDestroy` 或閒置 15 分鐘即刻停止並釋放埠號。每次開啟以 `SecureRandom` 產生 6 位數安全 PIN（常數時間比對）、檔名防目錄穿越（`SharpHomeLogic.sanitizeUploadFilename`）、副檔名白名單、8 KB 串流寫入（單檔上限 30 MB、保留 20 MB 緩衝）、優先寫入外接 SD 卡，實機手機掃碼成功上傳日文 MP3（11.7 MB）與無損 FLAC（20.7 MB）並支援線上刪除。

### 8 格智慧動態程式列與公開網路點播熱門音樂
- **8 格動態程式列**：移除預設 Netflix 槽位並擴充為 8 格——前 5 格依使用次數自動往前推送（預設 `SmartTube`、`掃碼上傳`、`Spotify`、`電視 / 訊號源`、`電子相框`，從「所有應用程式」開啟的其他 App 亦會自動晉升排序），後 3 格固定為 `所有應用程式` ＋ `Sharp 設定` ＋ `清理背景程式`。
- **電子相框相片與音樂來源選單**：Sharp 設定新增 **相框圖片來源**（`混播（預設）`／`內建（SD/電視）`／`網路`）與 **相框背景音樂**（`混播（預設）`／`內建 MP3`／`Spotify（熱門榜）`／`SmartTube（最高點播）`／`關閉`），開啟設定時即時顯示偵測到的本機檔案數量。
- **依公開網路點播次數挑選曲目**：
  - **Spotify（熱門榜）**：無暫停中工作階段時自動播 **Spotify Global Top 50** 全球熱門榜（實機驗證：8.5 秒出聲返回相框、CPU 1%、可用 RAM 619 MB）。
  - **SmartTube（最高點播）**：沿用上次登入帳戶（絕不硬寫任何個人帳號），於電子相框主動啟動後的 28 秒限時視窗內透過 `HomeGuardService` 切至「音樂」題材分頁，以 `SharpHomeLogic.parseViewCountFromText` 解析畫面上各卡片之 YouTube 公開觀看次數並自動點播最高觀看數曲目（實機驗證：自動挑中 1,693 萬次觀看熱門音樂、背景穩定播放零斷音、可用 RAM 491 MB）。

### 權限可逆性與測試擴充
- 於 `build_and_install.ps1` 與 `03_enable_sharp_home.ps1` 補齊 `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE` 授權，並於 `99_restore_sharp_tv.ps1 -KeepApp` 同步撤銷（已納入 Mock ADB 端對端測試驗證）。
- 全套自動化測試擴充至 **71 項 PowerShell / Mock ADB + 77 項 Java 單測 = 148 項全過**（新增本機媒體、上傳檔名清理、常數時間比對、QR V3/V4 規範結構與觀看數解析測試）。

---

## [v1.8.1] — 2027-01-01 23:40（`versionCode=31`）

### 腳本層安全補完與建置可靠性
- **`.gitignore` 保護本機備份檔**：加入 `scripts/backup_original_settings.json` 與 `*backup_original_settings*.json`，防止誤提交個人電視備份。
- **裝置型號與 Android API 防呆**：於 `scripts/lib/adb_common.ps1` 新增 `Test-TargetDeviceCompatible` / `Assert-TargetDeviceCompatible`，`02`、`03` 與 `build_and_install.ps1` 執行前檢查是否為 `LC-U35T` / API 23，非目標機型預設中止（零改動），需明確加上 `-Force` 才繼續。
- **備份 JSON 命令注入防禦**：`99_restore_sharp_tv.ps1` 讀取備份檔時對每筆設定鍵名、套件名與 `appops` mode 做嚴格白名單驗證，遭竄改的非法鍵值將被拒絕並計入失敗。
- **`99 -KeepApp` 徹底清理**：保留 App 時同步執行 `pm revoke` 撤銷 `WRITE_SECURE_SETTINGS`、`appops` 還原 `WRITE_SETTINGS` 為 `default` 並執行 `am force-stop`；`BootReceiver.java` 改於開機時檢查 `enabled_accessibility_services` 是否仍包含 `HomeGuardService`，一旦移除即自動靜默不啟動（完美相容 Android 6 免 Root `uid=2000` 無法執行 `pm disable` 的系統限制）。
- **補齊 `build_and_install.ps1` 全流程退出碼檢查**：`aapt2 compile`、`aapt2 link`、`zipalign`、`keytool`、`apksigner sign`、`apksigner verify` 皆補上 `$LASTEXITCODE` 檢查，杜絕假成功。

### App 強化與介面打磨
- **媒體封面圖下載上限與降採樣**：`MediaSessionMonitor.downloadSmallBitmap()` 加上 **3 MB** 串流硬上限與 `inJustDecodeBounds` + `computeInSampleSize`（`RGB_565`）降採樣，防超大封面圖 OOM。
- **電子相框亮度單一來源**：移除 `PowerController.java` 對 `WindowManager.LayoutParams.screenBrightness` 的調整，統一由 CSS `.frame-dimmer` 控制視覺亮度，避免在支援背光調整的裝置上雙重變暗。
- **前端設定全欄位驗證與 All Apps 分頁**：`index.html` 的 `loadUserSettings()` 逐欄驗證型別與白名單範圍；「所有應用程式」彈窗改為 4×4（每頁 16 個、顯示 `第 X/Y 頁`）自動分頁，不再裁切第 17 個以後的 App。
- **文件清理與測試擴充**：清除 README 舊斷言數／舊座標文案並校正 `v1.7.1` 版本歸屬；新增 10 項純函式測試、3 組 Mock ADB 整合案例與 4 項 Java `BootReceiver` 閘門單測，全套測試達 **71 項 PowerShell/E2E + 56 項 Java = 127 項全過**。

---

## [v1.8.0] — 2027-01-01 22:55（`versionCode=30`）

### 新增功能
- **雙語介面（預設英文＋繁體中文即時切換）**：在 Sharp Home 設定新增「語系 / Language」選項，預設採英文版（`English`），可即時切換為繁體中文（`繁體中文`），全介面含時間日期、可用 RAM、即時與 7 天天氣、迷你播放卡、程式列、設定頁與自動關機倒數立即生效。
- **動態天氣地區設定（系統內定＋自訂英文城市名）**：
  - **預設系統內定位置**：依 Android 系統時區自動解析預設城市與座標（內建 30+ 常見時區，未知時區自動擷取城市名解析），零定位權限、不外洩 IP。
  - **英文城市名稱輸入**：在地區設定按確定鍵開啟遙控器友善的 **QWERTY 螢幕鍵盤**（同時支援外接鍵盤），一鍵可切換「用系統內定」或「搜尋並儲存」，透過 Open-Meteo Geocoding API 走 TLSv1.2 即時解析並切換當地天氣。

### 安全性強化與建置穩定性
- **DOM XSS 防護與 WebView 沙箱收緊**：於 `index.html` 加入 `escapeHtml()` 跳脫所有動態 `innerHTML` 字串（含第三方 App 名稱與自訂城市名）；於 `MainActivity` 關閉 `setAllowFileAccess(false)`、`setAllowContentAccess(false)` 並封鎖非 `file:///android_asset/` 的外部頂層導覽。
- **嚴格 HTTPS-only 與下載大小上限**：`AndroidManifest.xml` 改為 `android:usesCleartextTraffic="false"`；`SslHelper` 與 `MediaSessionMonitor` 全線強制僅允許 `https://`（含 redirect 跳轉檢查），並設 2 MB（API 文字）與 10 MB（背景圖片）下載上限防止記憶體／磁碟耗盡。
- **修復 Windows `d8.bat` 8191 字元命令列上限**：`launcher/build_and_install.ps1` 改於編譯前清空 `build/obj` 並打包單一 `build/classes.jar` 交給 `d8`。
- **擴充單元測試**：`SharpHomeLogicTest.java` 新增 14 項時區預設地區、城市清理、動態 Open-Meteo URL 與 HTTPS-only 測試（52 項 Java + 58 項 PowerShell/Mock ADB = 110 項全過）。

---

## [v1.7.1] — 2027-01-01 21:07（`versionCode=29`｜回應 Claude 第二輪原始碼審查 `20:58`）

針對 **2027-01-01 20:58 Claude 第二輪原始碼審查（未實機驗證）** 指出的 6 項邊界細節進行精準補強，並同步重新編譯發佈 `Sharp Home v1.7.1` APK（與 `main` 原始碼一致）：

- **修復 Android 6 `adb shell` 不回傳遠端退出碼的盲區**：Android 6（ADB shell v1）不會將遠端指令的失敗碼傳回本機 `$LASTEXITCODE`；在 `scripts/lib/adb_common.ps1` 改以 `; echo __ADB_RC=$?` 搭配 `Parse-AdbShellRcOutput` 擷取真實遠端退出碼，任何遠端非 0 失敗都會被可靠捕獲（實機確認：`false` 時 `adbExit=0` 但 `remoteExit=1, success=False`）。
- **修復 `launcher/build_and_install.ps1` 備份時機漏洞**：改在安裝與啟動 Sharp Home **之前**先呼叫 `Save-TvSettingsBackupIfMissing`（與 `02`/`03` 共用 `scripts/backup_original_settings.json`），避免 App 一啟動就先改寫 `screen_off_timeout` 與 `sleep_timeout` 導致備份不到原值。
- **新增「已修改狀態備份」偵測與 `-UseStockDefaults` 還原模式**：建立備份時若偵測到典型舊版優化痕跡（如動畫倍率 `0.5`、`screen_off_timeout=2147483647` 或已含 `tw.rock.sharphome` 服務），會在 JSON 標記 `suspectedPreModified: true` 與「非原廠值」警示；`99_restore_sharp_tv.ps1` 新增 `-UseStockDefaults` 開關供曾跑過舊版的電視強制回歸 Android TV 標準預設值。
- **補齊無備份檔 fallback 的 `screen_off_timeout`**：無備份檔或使用 `-UseStockDefaults` 還原時，補上 `system/screen_off_timeout=1200000`（20 分鐘），不再停留在永不休眠。
- **定位與 `appops` 全部補上讀回比對驗證**：新增 `Set-LocationProvidersVerified`（`Test-LocationProvidersEqual` 順序無關比對）與 `Set-AppOpVerified`，優化、啟用與還原皆讀回比對，不符直接計入失敗。
- **對齊安全掃描與補齊權限透明說明**：將敏感掃描拆為金鑰檔、Token／私鑰與可執行碼硬編碼內網 IP 三項名實相符的檢查，並於 `README.md` 新增權限清單表格完整交代 `WRITE_SECURE_SETTINGS` 等高權限用途。
- *（`v1.7.1` tag 之後的提交 `9b0b19d`、`98bea85`，隨 `v1.8.0` 正式發佈）*：新增 Android 6 Mock ADB 模擬器（`tests/mock_adb.cmd` / `tests/mock_adb.ps1`）與英文優先雙語文件（`README.md` / `README.zh-TW.md`、`CHANGELOG.md` / `CHANGELOG.zh-TW.md`）。

---

## [v1.7.0] — 2027-01-01 20:50（`versionCode=28`｜回應 Claude 首次原始碼審查 `20:20`）

> **審查節點**：自 **2027-01-01 20:20** 起導入 Claude 對 `v1.6.1` 進行靜態原始碼審查（未實機驗證）；本版針對審查指出的所有腳本安全性、還原完整性、程式碼可維護性與測試覆蓋率缺口進行全面開源品質升級：

### 腳本安全化與真正可逆還原
- **新增共用函式庫 `scripts/lib/adb_common.ps1`**：統一實作嚴格錯誤檢查（檢查 `$LASTEXITCODE` 與 Android 例外關鍵字）、設定寫入後讀回驗證（`Set-TvSettingVerified`）、PowerShell 5.1 ADB daemon stderr 相容處理。
- **修改前自動備份原值**：`02_optimize_sharp_tv.ps1` 與 `03_enable_sharp_home.ps1` 在修改任何設定前，先將電視原始 `global`/`system`/`secure` 設定與 `appops` 快照至 `backup_original_settings.json`（僅首次建立，避免重複執行覆蓋原值）。
- **精準還原原本設定值**：`99_restore_sharp_tv.ps1` 改為讀取 `backup_original_settings.json` 逐項寫回原值（原本為 `null` 則執行 `settings delete`），不再寫死假定預設值，並修正過去將 `screen_off_timeout` 還原為 `2147483647` 的缺陷。
- **服務清單單項合併與移除**：啟用或還原 `enabled_accessibility_services` 與 `enabled_notification_listeners` 時，改以冒號分隔清單精準增刪 Sharp Home 自己的服務項目，不再覆寫或清空使用者其他無障礙與通知監聽服務。
- **還原腳本預設解除安裝 Sharp Home**：`99_restore_sharp_tv.ps1` 預設自動解除安裝 `tw.rock.sharphome`（確保重開機不再由 `BootReceiver` 拉起），並提供 `-KeepApp` 參數供只想停用服務的使用者選用。
- **`-DisableWifi` 有線 `eth0` 強制防呆**：執行 `02_optimize_sharp_tv.ps1 -DisableWifi` 前，先檢查電視 `ip addr show eth0` 確認介面為 `UP` 且目標 `-TvIp` 確為有線網卡 IP；若為 Wi-Fi 連線則於修改任何設定前立即中止，避免斷線失聯。
- **修正 Android 6 `location_providers_allowed` 寫法**：改用 Android 6 正統 `+provider` / `-provider` 語法（如 `-gps`、`-network`），並於 Sharp LC-U35T 實機以 `settings get` 讀回驗證生效。

### 模組化重構（`MainActivity.java` 1,557 行 → 6 個職責單一類別）
- **`SslHelper.java`**：獨立封裝 22 張官方公開根憑證載入、TLSv1.2 `SSLSocketFactory`、HTTP 連線與檔案下載重導向處理。
- **`WallpaperRepository.java`**：獨立管理 Wallhaven 隨機圖庫池、24 張洗牌佇列、200 張歷史去重、1080p JPEG 降採樣壓縮、10 張快取修剪、Pexels 備援與離線本機輪播。
- **`MediaSessionMonitor.java`**：獨立管理 `MediaSessionManager`、`MediaController`、Spotify／SmartTube（ExoPlayer `DISPLAY_*`）欄位解析、專輯封面非同步快取、220ms 狀態節流、假播放靜音偵測與跨 App 自動停止播放。
- **`PowerController.java`**：獨立管理電子相框亮度與 `FLAG_KEEP_SCREEN_ON`、無音樂自動啟動 Spotify 並輪詢 `isMusicActive()` 返回、自動關機硬體休眠與喚醒恢復永不休眠。
- **`SharpHomeLogic.java`**：抽離零 Android 相依的純 Java 核心邏輯（白名單檔名路徑穿越防禦、亮度夾限、LRU 去重、降採樣倍率、核心套件保護、`/proc/meminfo` 解析、假播放判定、進度條內插），可直接於標準 JDK 執行單元測試。
- **`MainActivity.java`**：瘦身為專責 Activity 生命週期、WebView 建立與 `shouldInterceptRequest` 攔截、遙控器按鍵分派與薄型 `TvBridge`。

### 自動化測試與文件
- **新增自動化測試套件 `tests/run_tests.ps1` ＋ `tests/java/SharpHomeLogicTest.java`**：不需 Android Studio 或實機即可執行 PowerShell AST 語法檢查、`adb_common.ps1` 單元測試與 38 項 Java 純邏輯單元測試。
- **更新 `README.md` 與新增完整 `CHANGELOG.md`**：移除「100% 可逆 / 零風險」誇張宣稱，明確標註還原邊界，並新增醒目安全提醒（Android 6 安全性修補停留在 2018 年，設定完成後務必關閉 5555 網路 ADB 偵錯）。

---

## [v1.6.2] — 2027-01-01 20:10（`versionCode=27`）

- **修復自動關機變成進入 Google Backdrop 螢幕保護程式（`Dreaming`）的問題**：
  - 根因：Android TV 系統預設 `screensaver_enabled=1` 且 `sleep_timeout=-1`，僅調整 `screen_off_timeout` 會觸發螢幕保護程式而非硬體休眠。
  - 解法：於 `AndroidManifest.xml` 宣告 `WRITE_SECURE_SETTINGS`（由安裝／啟用腳本透過 `pm grant` 授權），自動關機觸發時同步寫入 `screensaver_enabled=0`、`sleep_timeout=10000` 與 `screen_off_timeout=10000`，確保進入真正硬體休眠（`Asleep`）；下次喚醒進入 `MainActivity` 時自動恢復 `sleep_timeout=-1` 與 `screen_off_timeout=2147483647`。

---

## [v1.6.1] — 2027-01-01 19:52（`versionCode=26`｜Claude 首次原始碼審查基準版）

- **新增第三層離線快取輪播保底機制**：當外網短暫中斷或路由器時間鎖開啟導致 Wallhaven 與 Pexels 無法連線時，自動輪播本機已快取的最多 10 張 1080p 風景圖，並標示「🖼️ 本機快取風景（離線輪播）」。
- **縮短背景圖片連線超時**：將圖片連線／讀取超時調整為 6 秒／8 秒，避免網路不通時長時間阻塞背景執行緒或影響音樂流暢度。
- 同步發佈 GitHub `v1.6.1` Release（此版本亦為 **2027-01-01 20:20 Claude 首次靜態原始碼審查** 之評估基準）。

---

## [v1.6.0] — 2027-01-01 19:20（`versionCode=25`）

- **新增「Sharp 設定」專屬設定彈窗頁面**（遙控器上下左右即可調整，零殘影暗色系介面）：
  - 自動進入電子相框時間：關閉 / 1 / 3 / **5（預設）** / 10 / 15 / 30 分鐘。
  - 無操作自動關機待機時間：關閉 / 10 / 15 / **30（預設）** / 60 / 90 / 120 分鐘。
  - 電子相框畫面亮度：10% ～ 100%（**預設 20%**）。
  - 電子相框換圖間隔：15 / **30（預設）** / 60 / 120 秒。
  - 無音樂時自動啟動 Spotify 放鬆歌單開關（預設開啟）。
  - 內建「立即預覽電子相框模式」與「前往 Android TV 原廠系統設定」快捷入口。
- **新增自動省電關機倒數流程**：達自動關機時間前 15 秒顯示倒數提示（按任意鍵取消），時間到自動停止音樂、清理背景程式、切純黑並觸發硬體待機。

---

## [v1.5.2] — 2027-01-01 19:00（`versionCode=24`）

- **修復按數字鍵 `9` 進入相框自動開 Spotify 後未能跳回 Sharp Home 的問題**：改為每 1.2 秒輪詢 `AudioManager.isMusicActive()`，待偵測實際音訊輸出（且至少經過 3 秒，最長等待 18 秒）後再穩等 1.5 秒，透過 `HomeGuardService.bringSharpHomeToFront()` 拉回 Sharp Home 並加上 1.7 秒保險重試。
- **調暗電子相框預設亮度**：支援將畫面亮度調降至最低 10%（後於 `v1.6.0` 開放 10%～100% 自訂，預設 20%）。

---

## [v1.5.1] — 2027-01-01 18:45（`versionCode=23`）

- **強化「⚡ 清理背景程式」按鈕**：點擊清理背景程式時，同步停止並清除左下角迷你媒體播放卡與背景音樂進程。

---

## [v1.5.0] — 2027-01-01 18:30（`versionCode=22`）

- **新增自動電子相框模式**：連續 5 分鐘無任何遙控器操作時自動進入（數字鍵 `9` 可立即預覽），自動隱藏底部程式列、降亮、每 30 秒換圖；無音樂時自動透過 `spotify:playlist:37i9dQZF1DX4WYpdgoIcn6:play` 啟動 Spotify 放鬆歌單並返回相框；按任意鍵立即恢復 100% 亮度與程式列。

---

## [v1.4.4] — 2027-01-01 18:15（`versionCode=21`）

- **新增跨 App 切換自動靜音機制**：從 Sharp Home 開啟不同影音 App 時自動停止並清理前一個背景媒體播放程式，避免雙重音訊重疊。

---

## [v1.4.3] — 2027-01-01 18:05（`versionCode=20`）

- **新增 SmartTube 背景音訊播放支援**：適配 ExoPlayer `METADATA_KEY_DISPLAY_TITLE` / `DISPLAY_SUBTITLE` / `DISPLAY_ICON` 欄位，迷你播放卡依來源顯示專屬識別點（Spotify 綠點、SmartTube 紅點）。

---

## [v1.4.2] — 2027-01-01 17:55（`versionCode=19`）

- **修復返回首頁小卡偶發無聲（假播放）問題**：背景抓圖降為 `THREAD_PRIORITY_BACKGROUND`、播歌時避開 4K 解碼、新增 220ms 狀態節流與 `AudioManager.isMusicActive()` 假播放偵測自動喚醒。
- **全面正式定名為「Sharp Home」**。

---

## [v1.4.0 – v1.4.1] — 2027-01-01 17:45（`versionCode=17 – 18`）

- **新增 `MediaBridgeService.java` 與左下角內嵌「迷你媒體播放卡」**：透過輕量 `NotificationListenerService` 監聽 `MediaSession`，顯示專輯封面、歌名、歌手、即時進度條與 4 顆遙控器控制鍵。

---

## [v1.3.5] — 2027-01-01 17:34（`versionCode=16`）

- **修復電視冷重開機與待機喚醒停留在 HDMI／傳統電視畫面（`SmartCentralActivity`）的問題**：於 `BootReceiver` 與 `HomeGuardService` 加入冷開機 25 秒保護視窗、`ACTION_SCREEN_ON` 廣播監聽與主動點「電視 / 訊號源」放行標記；同步發佈 `v1.3.5` Release。

---

## [v1.3.3 – v1.3.4] — 2026-12-31 00:29（`versionCode=14 – 15`）

- **右側一週天氣欄極致瘦身與暗色系重設計**：縮窄為 `98px` 低調霧暗色系並拉長至程式列上方；同步發佈 `v1.3.4` Release。

---

## [v1.3.1 – v1.3.2] — 2026-12-31 00:10（`versionCode=12 – 13`）

- **將一週天氣預報由底部移至畫面右側**，並新增遙控器數字鍵 `0`～`5` 情境預覽快捷鍵。

---

## [v1.3.0] — 2026-12-30 23:45（`versionCode=11`）

- **大幅擴充隨機圖庫多樣性**：改用 `ratios=landscape` 高容量關鍵字池、每主題 24 張洗牌佇列與 `SharedPreferences` 持久化 200 張歷史去重。

---

## [v1.2.5 – v1.2.6] — 2026-12-30 21:20（`versionCode=9 – 10`）

- **新增免 Root 開機與 Home 鍵導向守護（`BootReceiver` + `HomeGuardService`）**，首次公開發佈至 GitHub 與 `v1.2.6` Release。

---

## [v1.2.2 – v1.2.4] — 2026-12-30 20:50（`versionCode=6 – 8`）

- **移除第三方 `tvOS Launcher`**；最底部精簡為單行三欄排版（左操作提示｜中圖庫地點主題｜右名稱版本年月日）。

---

## [v1.2.0 – v1.2.1] — 2026-12-30 20:20（`versionCode=4 – 5`）

- **底部第 7 顆改為「⚡ 清理背景程式」**；串接 Wallhaven 免費圖庫 API，補齊 GlobalSign `globalsign_r4.der` 與移除 `#` 註解的 Google Trust Services `gts_roots.pem`（共 22 張官方根憑證），並實作 1080p JPEG 降採樣與 10 張磁碟 LRU 快取上限。

---

## [v1.1.0 – v1.1.1] — 2026-12-30 19:40（`versionCode=2 – 3`）

- **消除 Mali GPU 左右連按殘影**（移除高斯模糊與位移動畫）；縮小天氣欄位增加留白並加入 5 大時間／天氣情境動態背景圖。

---

## [v1.0.0] — 2026-12-30 19:00（`versionCode=1`）

- **首版自研精簡電視首頁誕生（免 Gradle／免 Android Studio）**：內嵌 Let's Encrypt `ISRG Root X1` 根憑證直連 Open-Meteo API 顯示本地時間與高雄市 7 天預報，同步完成 Sharp LC-U35T 底層健檢、系統調校與 SmartTube MT5890 最佳化方案。

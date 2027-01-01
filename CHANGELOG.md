# 版本更新紀錄（Changelog）

本文件完整記錄 **Sharp TV LC-U35T Optimizer & Sharp Home（`tw.rock.sharphome`）** 自初版 `v1.0.0` 至 `v1.7.1` 的每一個版本更新細項、真實時間戳（UTC+8 台灣時間）與 **外部 Code Review（Claude）驗證歷程**。

## 開發與外部驗證時間軸總覽（UTC+8）

| 時間戳（UTC+8） | 階段 / 版本 | 關鍵里程碑 |
| :--- | :--- | :--- |
| `2026-12-30` (`21:20` 發佈) | `v1.0.0` – `v1.2.6` | 系統健檢與調校、內嵌 22 張根憑證、Wallhaven 隨機圖庫、零殘影首頁與免 Root Home 鍵守護，首次公開發佈 `v1.2.6` |
| `2026-12-31 00:29` | `v1.3.0` – `v1.3.4` | 萬張級寬螢幕隨機池＋200 張去重、數字鍵 `0`～`5` 預覽、`98px` 超纖細暗色右側天氣欄 |
| `2027-01-01 17:34` | `v1.3.5` | 修復冷開機與待機喚醒停在 Sharp HDMI／傳統電視畫面 |
| `2027-01-01 19:52` | `v1.4.0` – `v1.6.1` | 更名 Sharp Home、迷你媒體播放卡（Spotify/SmartTube）、電子相框模式、專屬設定頁與離線快取輪播 |
| `2027-01-01 20:10` | `v1.6.2` | 實機修正自動關機改用 `WRITE_SECURE_SETTINGS` 關閉 Backdrop 螢幕保護程式，實現真正硬體休眠 |
| **`2027-01-01 20:20`** | **🔍 Claude 首次驗證（起點）** | **開始導入 Claude 針對 `v1.6.1` 原始碼進行公開開源品質審查（Code Review）**，揪出還原不完整、未備份原值、覆寫他項服務、`-DisableWifi` 斷線陷阱、單一大檔、缺測試與安全提醒等問題 |
| `2027-01-01 20:50` | **`v1.7.0`** | 對應首次 Claude 審查全面重構：原值備份還原、冒號清單增刪、`eth0` 防呆、拆分為 6 個模組、自動化測試與安全提醒（4 筆細粒度 Commits + Release） |
| **`2027-01-01 20:58`** | **🔍 Claude 第二次複驗** | **Claude 對 `v1.7.0` 複驗並實跑 38 項 Java 單元測試全過**，進一步抓出 Android 6 `adb shell` 退出碼盲區、安裝前備份時機、已修改備份偵測、fallback 漏 `screen_off_timeout` 與權限透明說明等 6 項邊界細節 |
| `2027-01-01 21:07` | **`v1.7.1`** | 對應第二次複驗完成全部 6 項腳本、測試（75 項全過）與文件補強，同步更新實機 `v1.7.1` (`versionCode=29`) 並於 Sharp LC-U35T 證實 Android 6 遠端退出碼與讀回比對生效 |

---

## [v1.7.1] — 2027-01-01 21:07（`versionCode=29`｜回應 Claude 第二次複驗 `20:58`）

針對 **2027-01-01 20:58 Claude 第二次 Code Review 複驗** 指出的 6 項邊界細節進行精準補強，並同步重新編譯發佈 `Sharp Home v1.7.1` APK（與 `main` 原始碼完全一致）：

- **修復 Android 6 `adb shell` 不回傳遠端退出碼的盲區**：Android 6（ADB shell v1）不會將遠端指令的失敗碼傳回本機 `$LASTEXITCODE`；在 `scripts/lib/adb_common.ps1` 改以 `; echo __ADB_RC=$?` 搭配 `Parse-AdbShellRcOutput` 擷取真實遠端退出碼，任何遠端非 0 失敗都會被可靠捕獲（實機驗證：`false` 時 `adbExit=0` 但 `remoteExit=1, success=False`）。
- **修復 `launcher/build_and_install.ps1` 備份時機漏洞**：改在安裝與啟動 Sharp Home **之前**先呼叫 `Save-TvSettingsBackupIfMissing`（與 `02`/`03` 共用 `scripts/backup_original_settings.json`），避免 App 一啟動就先改寫 `screen_off_timeout` 與 `sleep_timeout` 導致備份不到原值。
- **新增「已修改狀態備份」偵測與 `-UseStockDefaults` 還原模式**：建立備份時若偵測到典型舊版優化痕跡（如動畫倍率 `0.5`、`screen_off_timeout=2147483647` 或已含 `tw.rock.sharphome` 服務），會在 JSON 標記 `suspectedPreModified: true` 與「非原廠值」警示；`99_restore_sharp_tv.ps1` 新增 `-UseStockDefaults` 開關供曾跑過舊版的電視強制回歸 Android TV 標準預設值。
- **補齊無備份檔 fallback 的 `screen_off_timeout`**：無備份檔或使用 `-UseStockDefaults` 還原時，補上 `system/screen_off_timeout=1200000`（20 分鐘），不再停留在永不休眠。
- **定位與 `appops` 全部補上讀回比對驗證**：新增 `Set-LocationProvidersVerified`（`Test-LocationProvidersEqual` 順序無關比對）與 `Set-AppOpVerified`，優化、啟用與還原皆讀回比對，不符直接計入失敗。
- **對齊測試命名、補強單元測試與補齊權限透明說明**：`tests/run_tests.ps1` 將安全掃描拆為名實相符的三項（金鑰檔、Token／私鑰、可執行碼硬編碼 RFC1918 內網 IP），並新增 Android 6 退出碼解析、定位比對、已修改備份偵測與腳本合約測試（共 37 項 PowerShell + 38 項 Java = 75 項全過）；`README.md` 新增權限清單表格完整交代 `WRITE_SECURE_SETTINGS` 等權限用途與撤銷方式。

---

## [v1.7.0] — 2027-01-01 20:50（`versionCode=28`｜回應 Claude 首次審查 `20:20`）

> **驗證節點**：自 **2027-01-01 20:20** 起導入 Claude 對 `v1.6.1` 原始碼進行獨立 Code Review；本版針對審查指出的所有腳本安全性、還原完整性、程式碼可維護性與測試覆蓋率缺口進行全面開源品質升級：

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

## [v1.6.1] — 2027-01-01 19:52（`versionCode=26`｜Claude 首次審查基準版）

- **新增第三層離線快取輪播保底機制**：當外網短暫中斷或路由器時間鎖開啟導致 Wallhaven 與 Pexels 無法連線時，自動輪播本機已快取的最多 10 張 1080p 風景圖，並標示「🖼️ 本機快取風景（離線輪播）」。
- **縮短背景圖片連線超時**：將圖片連線／讀取超時調整為 6 秒／8 秒，避免網路不通時長時間阻塞背景執行緒或影響音樂流暢度。
- 同步發佈 GitHub `v1.6.1` Release（此版本亦為 **2027-01-01 20:20 Claude 首次 Code Review** 之評估基準）。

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

- **修復按數字鍵 `9` 進入相框自動開 Spotify 後未能跳回 Sharp Home 的問題**：
  - 根因：固定延遲 6 秒在電視冷啟動 Spotify 時過短，尚未播歌就觸發返回。
  - 解法：改為每 1.2 秒輪詢 `AudioManager.isMusicActive()`，待偵測實際音訊輸出（且至少經過 3 秒，最長等待 18 秒）後再穩等 1.5 秒，透過 `HomeGuardService.bringSharpHomeToFront()` 拉回 Sharp Home 並加上 1.7 秒保險重試。
- **調暗電子相框預設亮度**：支援將畫面亮度調降至最低 10%（後於 `v1.6.0` 開放 10%～100% 自訂，預設 20%）。

---

## [v1.5.1] — 2027-01-01 18:45（`versionCode=23`）

- **強化「⚡ 清理背景程式」按鈕**：點擊清理背景程式時，同步停止並清除左下角迷你媒體播放卡與背景音樂進程，避免清理完背景後仍有殘留小卡或音樂繼續出聲。

---

## [v1.5.0] — 2027-01-01 18:30（`versionCode=22`）

- **新增自動電子相框模式**：
  - 連續 5 分鐘無任何遙控器操作時自動進入（亦可按遙控器數字鍵 `9` 立即預覽）。
  - 自動隱藏底部程式列與播放控制鍵、套用暗化遮罩與螢幕亮度調整、每 30 秒自動從圖庫更換風景背景圖。
  - 若當時沒有音樂播放，自動透過 `spotify:playlist:37i9dQZF1DX4WYpdgoIcn6:play` 啟動 Spotify 放鬆歌單並自動返回相框模式；已有音樂則無縫續播。
  - 按下遙控器任意鍵立即退出相框並恢復 100% 亮度與程式列。

---

## [v1.4.4] — 2027-01-01 18:15（`versionCode=21`）

- **新增跨 App 切換自動靜音機制**：從 Sharp Home 開啟另一個影音 App 時（例如背景正播放 Spotify 時改開 SmartTube，或反之），自動對前一個媒體 App 送出 `pause()` / `stop()` 並於 400ms 後清理其背景行程，徹底解決兩個 App 同時出聲互相干擾的問題。

---

## [v1.4.3] — 2027-01-01 18:05（`versionCode=20`）

- **新增 SmartTube 背景音訊播放支援**：
  - 適配 SmartTube（ExoPlayer `MediaSessionConnector`）將影片標題、頻道名與縮圖置於 `METADATA_KEY_DISPLAY_TITLE` / `DISPLAY_SUBTITLE` / `DISPLAY_ICON` 與 `MediaDescription` 的欄位特性。
  - 迷你播放卡依來源顯示專屬識別點（Spotify 綠點、SmartTube 紅點），搭配 SmartTube「背景播放：只有聲音（按首頁鍵）」設定即可退回首頁續播音樂或 Podcast。

---

## [v1.4.2] — 2027-01-01 17:55（`versionCode=19`）

- **修復返回首頁小卡偶發無聲（假播放）問題**：
  - 背景抓圖執行緒優先級降為 `THREAD_PRIORITY_BACKGROUND`。
  - 播歌時優先挑選原生 1080p 且檔案較小的背景圖，避開 4K 解碼與重壓縮搶占 MT5890 CPU。
  - 新增 220ms `MediaController` 狀態更新節流，減少 WebView 重繪。
  - 新增 `AudioManager.isMusicActive()` 假播放偵測：當 MediaSession 顯示 `PLAYING` 超過 3 秒但系統音軌無聲（Sharp `TvCoreView` 搶焦點造成）時，自動補送 `play()` 喚醒。
- **全面正式定名為「Sharp Home」**：將底部與介面名稱由「Sharp 精簡首頁」更新為「Sharp Home」。

---

## [v1.4.0 – v1.4.1] — 2027-01-01 17:45（`versionCode=17 – 18`）

- **新增 `MediaBridgeService.java` 與左下角內嵌「迷你媒體播放卡」**：
  - 透過輕量 `NotificationListenerService` 取得系統 `MediaSessionManager` 授權。
  - 首次實作 Spotify 背景播放於 Sharp Home 空白處顯示專輯封面、歌名、歌手、即時進度條與「上一首 / 播放暫停 / 下一首 / 全螢幕」4 顆遙控器控制按鈕（按 `▲` 切焦點控制）；無媒體播放時完全隱藏，保留純淨風景畫面。

---

## [v1.3.5] — 2027-01-01 17:34（`versionCode=16`）

- **修復電視冷重開機與待機喚醒停留在 HDMI／傳統電視畫面（`SmartCentralActivity`）的問題**：
  - 根因：① 覆蓋安裝 APK 後 Android 6 會重置無障礙服務綁定；② Sharp 原廠系統會在開機後段主動啟動 `SmartCentralActivity` 蓋過首頁；③ 遙控器電源鍵待機喚醒不發 `BOOT_COMPLETED`，只發 `ACTION_SCREEN_ON`。
  - 解法：在 `BootReceiver` 與 `HomeGuardService` 加入冷開機 25 秒保護視窗、`ACTION_SCREEN_ON` 廣播監聽，以及使用者主動點選「電視 / 訊號源」時的放行標記（`markUserOpenedTv()`），避免誤踢回首頁。
  - 同步發佈 GitHub `v1.3.5` Release。

---

## [v1.3.3 – v1.3.4] — 2026-12-31 00:29（`versionCode=14 – 15`）

- **右側一週天氣欄極致瘦身與暗色系重設計**：
  - 將右側 7 天預報欄寬度由原版再縮窄 1/3 至 `98px`，並向下拉長至底部程式列上方，色調改為低調霧暗系，大幅增加中央風景圖留白比例。
  - 同步發佈 GitHub `v1.3.4` Release。

---

## [v1.3.1 – v1.3.2] — 2026-12-31 00:10（`versionCode=12 – 13`）

- **將一週天氣預報由底部移至畫面右側**：與右上角即時氣溫對齊成垂直資訊帶，釋放下方完整橫向視野。
- **新增遙控器數字鍵情境預覽快捷鍵**：`1` 夜景、`2` 雨天、`3` 日出、`4` 黃昏、`5` 白天、`0` 恢復自動情境，方便即時測試五大背景主題。

---

## [v1.3.0] — 2026-12-30 23:45（`versionCode=11`）

- **大幅擴充隨機圖庫多樣性，解決背景圖總是重複固定幾張的問題**：
  - 根因：原本 3 字複合查詢（如 `london night skyline`）搭配 `ratios=16x9` 在 Wallhaven 全站僅命中 1～2 張。
  - 解法：放寬為 `ratios=landscape` 搭配高容量情境關鍵字池（各主題 2,100 ～ 34,800+ 張可選）、建立每主題 24 張記憶體洗牌佇列，並透過 `SharedPreferences` 持久化最近 200 張圖片 ID 跨重開去重。

---

## [v1.2.5 – v1.2.6] — 2026-12-30 21:20（`versionCode=9 – 10`）

- **新增免 Root 開機與 Home 鍵導向守護**：新增 `BootReceiver.java` 與 `HomeGuardService.java`（無障礙服務），實現實體遙控器 `KEYCODE_HOME` 0 秒攔截瞬回首頁。
- **首次完整整理腳本與原始碼並發佈至 GitHub**：建立 `v1.2.6` 公開 Release 並附上免編譯 `sharp_home.apk`。

---

## [v1.2.2 – v1.2.4] — 2026-12-30 20:50（`versionCode=6 – 8`）

- **移除第三方 `tvOS Launcher`**，全面改由自研極輕量首頁接手。
- **最底部單行三欄排版精簡**：整合為左「操作提示」、中「目前圖庫地點與主題」、右「程式名稱＋版本號＋年月日」，整齊不遮擋風景圖。

---

## [v1.2.0 – v1.2.1] — 2026-12-30 20:20（`versionCode=4 – 5`）

- **底部第 7 顆改為「⚡ 清理背景程式」**：一鍵清理非核心背景 App 並即時顯示釋放前後可用 RAM（`/proc/meminfo`）；原手動換圖改由遙控器 `▼` 鍵觸發。
- **串接 Wallhaven 免費公開圖庫 API 亂數抓圖**：
  - 補齊 GlobalSign `globalsign_r4.der` 與移除註解行後的 Google Trust Services `gts_roots.pem`（共 22 張官方公開根憑證），修正 Android 6 Conscrypt 解析含 `#` 註解 PEM 失敗問題。
  - 實作 1080p JPEG 降採樣壓縮（`RGB_565` + 縮放）與最多 10 張磁碟 LRU 快取上限，保護 1.31 GB 老電視記憶體與儲存空間。

---

## [v1.1.0 – v1.1.1] — 2026-12-30 19:40（`versionCode=2 – 3`）

- **消除 Mali GPU 左右連按殘影**：移除 CSS 高斯模糊（`backdrop-filter`）與位移動畫（`transform` transition），實現零殘影快速切換焦點。
- **縮小天氣欄位增加留白**，並首度加入 **5 大時間／天氣情境動態背景圖**（雨天優先、凌晨日出、下午黃昏、晚上世界城市夜景、白天晴朗風景）。

---

## [v1.0.0] — 2026-12-30 19:00（`versionCode=1`）

- **首版自研精簡電視首頁誕生（免 Gradle、免 Android Studio、純 JDK + `aapt2`/`d8`/`apksigner` 建置）**：
  - 針對 Android TV 6.0.1（2018 舊系統憑證庫）內嵌 Let's Encrypt `ISRG Root X1` 根憑證，以正統 TLSv1.2 驗證直連 Open-Meteo API，顯示本地時間、高雄市即時天氣與 7 天預報。
  - 同步完成 Sharp LC-U35T 底層 ADB 系統健檢、系統瘦身調校，以及針對 MT5890 硬解瓶頸的 SmartTube 1080p 60fps AVC + Cronet + 關閉隧道模式最佳化方案。

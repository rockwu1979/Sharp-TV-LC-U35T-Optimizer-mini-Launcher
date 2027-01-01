# Sharp LC-U35T（Android TV 6.0.1）老舊智慧電視深度優化與 Sharp Home 精簡首頁

這是一套針對 **Sharp 4K 智慧電視（型號 `LC-U35T`，Android TV 6.0.1 / MediaTek MT5890 / 1.31 GB RAM）** 的完整系統健檢、效能微調、SmartTube 最佳化，以及專屬 **「Sharp Home（`tw.rock.sharphome` v1.6.1）」** 精簡首頁的實戰開源專案。

所有調整皆在 **免 Root（Non-Root）** 環境下透過 ADB 完成，且 **100% 可逆**，隨時可透過 [scripts/99_restore_sharp_tv.ps1](scripts/99_restore_sharp_tv.ps1) 一鍵恢復原廠狀態。

> **免編譯直接下載安裝**：前往 [Releases 頁面](https://github.com/rockwu1979/Sharp-TV-LC-U35T-Optimizer-mini-Launcher/releases/latest) 下載最新簽名好的 `sharp_home.apk`（僅約 81 KB）。

---

## 實機畫面預覽

| Spotify 內嵌迷你播放卡（夕陽晚霞） | Sharp Home 專屬設定頁面 |
| :---: | :---: |
| ![Spotify 內嵌迷你播放卡](docs/screenshots/home_v140_spotify_card.png) | ![Sharp Home 設定頁面](docs/screenshots/home_v160_settings.png) |

| 電子相框模式（隱藏程式列＋調暗＋30 秒換圖＋背景音樂） | 超纖細暗色系右側一週天氣欄（世界城市夜景） |
| :---: | :---: |
| ![電子相框模式](docs/screenshots/home_v150_photoframe.png) | ![世界城市夜景](docs/screenshots/home_v134_live.png) |

---

## 硬體規格與瓶頸診斷

| 項目 | 實測規格 / 瓶頸發現 |
| :--- | :--- |
| 電視型號 | Sharp `LC-U35T`（Android TV 6.0.1 / API 23 / 安全性修補 2018-08-05） |
| 處理器 SoC | MediaTek `MT5890`（4 核心 ARMv7 **32-bit**：2× Cortex-A17 + 2× Cortex-A7） |
| 實體記憶體 | 可用 RAM 僅 **1.31 GB**（`1370620 kB`）+ 283 MB ZRAM |
| 螢幕與渲染 | 物理 1920×1080（`lcd_density=320`，WebView CSS 邏輯解析度 `960×540`） |
| 影片硬解上限 | MediaTek 硬解器上限為 `1,105,920 blocks/s`（4K 僅達 ~34fps；1080p 60fps AVC 最穩） |
| 憑證過期問題 | 系統 `/system/etc/security/cacerts/` 停留在 2018 年，缺少 Let's Encrypt (`ISRG Root X1`) 與 Google Trust Services (`GTS Root R1~R4`)，導致現代天氣與圖庫 HTTPS 連線全數報 `ERR_CERT_AUTHORITY_INVALID` |

---

## 完整優化流程（四階段）

### 階段一：ADB 連線與系統唯讀健檢
1. 電視進入 **設定 → 關於 → 連續按 7 次版本號碼** 開啟開發人員選項，再啟用 **網路偵錯 / USB 偵錯**。
2. 執行唯讀健檢腳本蒐集硬體、記憶體、編碼器與常駐服務狀態：
   ```powershell
   .\scripts\01_collect_health_check.ps1 -TvIp <電視區網IP>
   ```

### 階段二：底層系統瘦身與 100% 可逆效能微調
執行系統優化腳本（若電視使用有線網路 `eth0`，建議加上 `-DisableWifi` 徹底停止背景每 15 秒空掃 Wi-Fi）：
```powershell
.\scripts\02_optimize_sharp_tv.ps1 -TvIp <電視區網IP> -DisableWifi
```
主要優化項目：
- 關閉背景 Wi-Fi / BLE 掃描與電視無用的定位服務（`location_providers_allowed` 清空）。
- 系統介面與視窗轉場動畫加速為 `0.5x`。
- 關閉按鍵觸控回饋、鎖屏／撥號音效、錯誤回報與安裝驗證器以減少背景喚醒。
- 使用 `appops set <pkg> WAKE_LOCK ignore` 限制閒置系統服務背景喚醒。
- 透過電視原生 **設定 → 應用程式 → 系統應用程式**「解除安裝更新 → 停用」已停服或吃記憶體的預載 App（Google Play 音樂、電影、遊戲、意見回饋、舊版 YouTube）。
  > **Android 6.0.1 重要提醒**：Android 6 沒有 `cmd package install-existing`，請**勿**對系統 App 執行 `pm uninstall --user 0`，否則無法單獨還原；請一律使用原生設定「停用」搭配 `appops`。

### 階段三：SmartTube（`armeabi-v7a`）針對 MT5890 硬體極致微調
安裝 **SmartTube Stable (`org.smarttube.stable`, `armeabi-v7a` 32-bit)** 後，依 MT5890 硬解與音軌實測特性套用以下設定，可同時解決 **當機 ANR、卡頓 lag、SABR 讀取異常與倍速播放無聲音**：

| 設定路徑 | 建議值 | 實測技術原因 |
| :--- | :--- | :--- |
| 影片格式預設 | **1080p 60fps AVC** | MT5890 硬解 1080p AVC 整機 CPU 僅約 7%（起播 ~1 秒），遠勝 4K VP9 |
| 開發人員選項 → 偏好 AVC 大過 VP9 | **開啟** | 避開老舊 VP9 軟／硬解切換不穩問題 |
| 開發人員選項 → 隧道式播放 | **關閉** | 隧道模式在 MT5890 換片易死鎖 `MediaCodec.createByCodecName` 導致 ANR，且鎖死 `DIRECT\|HW_AV_SYNC` 音軌造成倍速播放無聲音；關閉後回歸 `MIXER` 音軌，倍速播放有聲且 0 錯誤 |
| 影片緩衝區大小 | **高** | 搭配有線網路顯著消除中段轉圈 lag |
| 一般 → 網路設定 → 網路引擎 | **Cronet** | 取代 OkHttp，解決 SABR 串流讀取異常 |
| 一般 → 背景播放 | **只有聲音 (按首頁鍵)** | 播音樂／Podcast 時按 Home 鍵退回 Sharp Home 持續背景出聲並顯示迷你播放卡 |
| 使用者介面 → 卡片預覽 | **停用** | 大幅降低 1.31 GB RAM 滑動卡片時的記憶體尖峰與掉幀 |
| 自動幀率切換 (AFR) | **關閉** | 避免換片黑屏閃爍與音畫同步異常 |

### 階段四：打造並部署專屬「Sharp Home」(`tw.rock.sharphome` v1.6.1)

專為老舊 Android TV 6.0.1 與 1.31 GB RAM 量身打造的 81 KB 極輕量電視首頁 App（[launcher/](launcher/)）：

#### 核心特色
- **徹底解決 Android 6 舊憑證過期問題**：內嵌官方公開根憑證（Let's Encrypt `isrgrootx1.pem`、GlobalSign `globalsign_r4.der`、Google Trust Services `gts_roots.pem` 共 22 張），正統驗證 TLSv1.2 連線。
- **超纖細暗色系右側一週天氣預報＋85% 巨幅風景留白**：
  - 直連免費 [Open-Meteo API](https://open-meteo.com/) 顯示高雄市即時天氣與 7 天預報（修改 [MainActivity.java](launcher/src/tw/rock/sharphome/MainActivity.java) 經緯度即可切換其他城市）。
  - 右側採 **`98px` 超纖細低調霧暗色系** 直列延伸至程式列上方，不刺眼、不搶風景主體。
- **萬張級情境自動動態背景圖＋離線快取輪播**：
  - 串接 **Wallhaven 公開寬螢幕免費圖庫 API**（`categories=100&purity=100&ratios=landscape&atleast=1920x1080&sorting=random`），內建 **24 張洗牌佇列** 與 **跨重開 200 張歷史去重**。
  - **三層容錯保底**：Wallhaven → Pexels 備援圖庫 → **本機已快取 10 張高畫質圖離線輪播**（外網中斷時依然流暢換圖不卡頓）。
  - 依天氣與時間自動切換 5 大情境：🌧️ 下雨優先（2,185+ 張）、🌅 凌晨日出（2,182+ 張）、🌇 下午黃昏（9,259+ 張）、🌃 晚上世界夜景（3,704+ 張）、🏞️ 白天晴朗（34,898+ 張）。
- **左下角內嵌「迷你媒體播放卡」（Spotify ＋ SmartTube 雙支援）**：
  - 透過輕量 `MediaBridgeService` 監聽 Android `MediaSession`，背景播放時自動浮出專輯封面／影片縮圖、標題、歌手／頻道、即時進度條與 4 顆遙控器控制鍵（Spotify 綠點／SmartTube 紅點）；沒播時完全隱藏。
  - **跨 App 自動靜音切換**：從首頁開啟不同影音 App 時，自動停止並清理原本背景播放程式；按 **「⚡ 清理背景程式」** 亦可一鍵停止音樂並清除小卡釋放 RAM。
  - 針對舊電視硬體加入背景圖片降優先權、播音樂時跳過 4K 重壓縮、狀態節流與「假播放靜音」偵測喚醒。
- **電子相框模式＋自動省電關機＋專屬設定頁**：
  - 點選底部 **「Sharp 設定」** 可自訂：**自動進入電子相框時間（預設 5 分鐘）**、**自動關機待機時間（預設 30 分鐘）**、**電子相框畫面亮度（預設 20%，10%～100% 可調）**、**換圖間隔（預設 30 秒）**、**無音樂時自動啟動 Spotify 放鬆歌單（預設開啟）**，並內建一鍵前往 Android TV 原廠設定。
  - 進入電子相框時自動隱藏程式列、套用指定亮度、依設定秒數換圖；若無音樂則自動啟動 Spotify 並於偵測到出聲後自動跳回相框畫面；按任意鍵立即恢復 100% 亮度與程式列。
  - 連續無操作達自動關機時間前 15 秒顯示倒數提示，時間到自動停止音樂、切純黑並透過標準 `WRITE_SETTINGS` 觸發電視硬體休眠關機（下次開機自動恢復永不休眠）。
- **零殘影操作與免 Root 開機／待機自動導向**：
  - 專為 Mali GPU 移除高斯模糊與位移動畫，左右連按零殘影。
  - `BootReceiver` + `HomeGuardService` 處理冷開機防 Sharp HDMI/TV 蓋過、遙控器待機喚醒回首頁、實體 Home 鍵 0 秒瞬回首頁，主動點選「電視 / 訊號源」則自動放行不誤踢。

#### 遙控器操作一覽
- **`◀` `▶`**：選擇項目　｜　**`●` 確定**：開啟／執行
- **`▲`**：播音樂時焦點上移至迷你播放卡（無音樂時手動更新天氣）
- **`▼`**：立刻從免費圖庫隨機換一張背景圖
- **數字鍵快捷預覽**：`1` 夜景 ｜ `2` 雨天 ｜ `3` 日出 ｜ `4` 黃昏 ｜ `5` 白天 ｜ `0` 恢復自動 ｜ **`9` 立即預覽電子相框模式**

#### 自行編譯與安裝（免 Android Studio / 免 Gradle）
只需 **OpenJDK 17** 與 **Android SDK (`platforms/android-34` + `build-tools/34.0.0`)**：
```powershell
# 1. 編譯、簽名、安裝並自動授權所有服務
.\launcher\build_and_install.ps1 -TvIp <電視區網IP> -JdkPath "<JDK17路徑>" -SdkPath "<AndroidSDK路徑>"

# 若為下載 Release APK 手動安裝，接著執行此腳本一鍵啟用所有服務與權限：
.\scripts\03_enable_sharp_home.ps1 -TvIp <電視區網IP>
```

---

## 100% 一鍵還原原廠狀態

無論何時想恢復電視原本的系統設定與原廠 Google 桌面，只需執行：
```powershell
.\scripts\99_restore_sharp_tv.ps1 -TvIp <電視區網IP>
```

---

## 版本更新紀錄（Changelog）

- **v1.6.1**：新增外網中斷時自動輪播本機快取高畫質風景圖（三層備援機制），並縮短圖片連線超時避免干擾背景音樂。
- **v1.6.0**：新增 **Sharp Home 專屬設定頁面**（可調自動進相框時間預設 5 分鐘、自動關機預設 30 分鐘、相框亮度預設 20%、換圖間隔預設 30 秒、無音樂自動播 Spotify 開關、立即預覽相框與系統設定入口），並實作免 Root 15 秒倒數＋硬體休眠自動關機。
- **v1.5.0 – v1.5.2**：新增 **電子相框模式**（隱藏程式列、降亮、30 秒換圖、無音樂時自動啟動 Spotify 並於偵測實際出聲後自動跳回相框，數字鍵 `9` 可即時預覽）；「清理背景程式」同步停止音樂並清除播放小卡。
- **v1.4.0 – v1.4.4**：全面更名為 **Sharp Home**；新增左下角內嵌 **迷你媒體播放卡**（支援 Spotify 綠點與 SmartTube 紅點背景音訊控制）、假播放靜音偵測喚醒、音訊優先降 CPU 解碼負擔，以及切換不同 App 自動停止原背景播放程式。
- **v1.3.5**：修正 Sharp 電視冷開機與待機喚醒停留在 HDMI／傳統電視（`SmartCentralActivity`）畫面的問題。
- **v1.3.0 – v1.3.4**：萬張級寬螢幕隨機圖庫池＋24 張洗牌佇列＋跨重開 200 張去重、數字鍵 `0`～`5` 情境預覽、`98px` 超纖細霧暗右側一週天氣欄。
- **v1.2.6**：首版完整公開發佈。

---

## 授權

本專案採用 [MIT License](LICENSE) 開源釋出。

# Sharp LC-U35T（Android TV 6.0.1）老舊智慧電視深度優化與精簡首頁指南

這是一套針對 **Sharp 4K 智慧電視（型號 `LC-U35T`，Android TV 6.0.1 / MediaTek MT5890 / 1.31 GB RAM）** 的完整系統健檢、效能微調、SmartTube 最佳化，以及專屬 **「Sharp 精簡首頁（`tw.rock.sharphome` v1.3.5）」** 的實戰開源專案。

所有調整皆在 **免 Root（Non-Root）** 環境下透過 ADB 完成，且 **100% 可逆**，隨時可透過 [scripts/99_restore_sharp_tv.ps1](scripts/99_restore_sharp_tv.ps1) 一鍵恢復原廠狀態。

> **免編譯直接下載安裝**：前往 [Releases 頁面](https://github.com/rockwu1979/Sharp-TV-LC-U35T-Optimizer-mini-Launcher/releases/latest) 下載最新簽名好的 `sharp_home.apk`（僅約 61 KB）。

---

## 實機畫面預覽

| v1.3.5 最新版（黃昏海面落日＋超纖細暗色系右側天氣欄） | 世界城市夜景（隨機免費圖庫） |
| :---: | :---: |
| ![Sharp 精簡首頁 v1.3.5 黃昏實機畫面](docs/screenshots/home_v135_sunset.png) | ![Sharp 精簡首頁夜景實機畫面](docs/screenshots/home_v134_live.png) |

| 隨機免費圖庫（新加坡濱海夜景） | 一鍵清理背景程式（實測釋放 +169 MB RAM） |
| :---: | :---: |
| ![新加坡濱海夜景](docs/screenshots/home_singapore_night.png) | ![一鍵清理背景程式](docs/screenshots/home_ram_cleanup.png) |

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
| 使用者介面 → 卡片預覽 | **停用** | 大幅降低 1.31 GB RAM 滑動卡片時的記憶體尖峰與掉幀 |
| 自動幀率切換 (AFR) | **關閉** | 避免換片黑屏閃爍與音畫同步異常 |

### 階段四：打造並部署專屬「Sharp 精簡首頁」(`tw.rock.sharphome` v1.3.5)

專為老舊 Android TV 6.0.1 與 1.31 GB RAM 量身打造的 61 KB 極輕量首頁 App（[launcher/](launcher/)）：

#### 核心特色
- **徹底解決 Android 6 舊憑證過期問題**：於 `assets/` 內嵌官方公開根憑證（Let's Encrypt `isrgrootx1.pem`、GlobalSign `globalsign_r4.der`、Google Trust Services `gts_roots.pem` 共 22 張根憑證），透過自訂 `SSLContext(TLSv1.2)` 正統驗證連線，免修改系統分區、免不安全的 SSL bypass。
- **超纖細暗色系右側一週天氣預報＋85% 巨幅風景留白**：
  - 直連免費公開的 [Open-Meteo API](https://open-meteo.com/)（無需 API Key）顯示高雄市即時天氣與 7 天預報。
  - 右側採 **`98px` 超纖細低調霧暗色系** 直列展開至底部程式列上方，不刺眼、不搶風景主體。
  - 若要修改成其他城市，只需調整 [MainActivity.java](launcher/src/tw/rock/sharphome/MainActivity.java) 的 `WEATHER_URL` 經緯度與 [index.html](launcher/assets/index.html) 城市名稱即可。
- **萬張級情境自動動態背景圖（免費圖庫亂數抓取＋不重複機制）**：
  - 串接 **Wallhaven 公開寬螢幕免費圖庫 API**（`categories=100&purity=100&ratios=landscape&atleast=1920x1080&sorting=random`，免 API Key），並內建 Pexels 備援圖庫確保離線不黑屏。
  - 內建 **24 張洗牌快取佇列**（避免連按換圖觸發 API 限流）與 **`SharedPreferences` 持久化 200 張歷史去重**（跨重開機也不短期重複）。
  - 依即時天氣與本地時間自動切換 5 種情境（每 3 分鐘自動輪播）：
    - 🌧️ **下雨天（最高優先，2,185+ 張）**：雨天風景、雨中街景、雨夜燈火、細雨窗景
    - 🌅 **凌晨（05:00–07:59，2,182+ 張）**：凌晨日出、群山曙光、海岸金色日出
    - 🌇 **下午接近晚上（16:30–18:59，9,259+ 張）**：夕陽晚霞、海面落日、都會黃昏、山谷落日
    - 🌃 **晚上（19:00–04:59，3,704+ 張）**：東京、香港、紐約、巴黎、倫敦、上海與世界都會夜景
    - 🏞️ **白天晴朗（08:00–16:29，34,898+ 張）**：壯闊自然、高山湖泊、碧海海岸
  - **保護 1.31 GB RAM**：Java 端自動將高解析度原圖降採樣壓縮為 `1920×1080 JPEG` 並透過 `WebViewClient.shouldInterceptRequest` 本地串流，且自動只保留最新 10 張快取。
- **零殘影遙控器操作**：專為 Android 6 / Mali GPU 拿掉 `filter: blur` 與按鈕 `transform/transition` 補間動畫，焦點改用固定原位高對比白框，左右快速連按零殘影。
- **⚡ 一鍵清理背景程式**：Dock 最右側提供一鍵清理按鈕，透過標準 `KILL_BACKGROUND_PROCESSES` 安全釋放所有非核心背景 App 並即時刷新可用 RAM（實測釋放 `+169 MB`）。
- **免 Root 開機／待機喚醒自動進入首頁＋Home 鍵導向（零風險、100% 可逆）**：
  - 內建 `BootReceiver`（冷開機 0s / 5s / 9s 多段補切並開啟 25 秒保護視窗，防止 Sharp 原廠 `SmartCentralActivity` HDMI／傳統電視畫面後發蓋過首頁）。
  - 內建超輕量 `HomeGuardService`（僅監聽原廠桌面與 Sharp 電視訊號源，平常看影片完全休眠 0% 負擔）：自動監聽遙控器電源開機待機喚醒（`ACTION_SCREEN_ON`）直接導回精簡首頁；當您在首頁**主動點選「電視 / 訊號源」**觀看 HDMI 或傳統電視時則會自動放行，絕不誤踢。
  - 在 App 內按返回鍵可 0 秒直接回到精簡首頁；按遙控器 Home 鍵約 5 秒後（Android 6 原生 `stopAppSwitches()` 保護期結束）自動導回精簡首頁。

#### 遙控器操作一覽
- **`◀` `▶`**：選擇底部項目　｜　**`●` 確定**：開啟應用程式／執行清理
- **`▲`**：手動立即更新一週天氣
- **`▼`**：立刻從免費圖庫隨機換一張背景圖
- **數字鍵快捷預覽 5 種情境**：
  - **`1`** 夜景 ｜ **`2`** 雨天 ｜ **`3`** 日出 ｜ **`4`** 黃昏 ｜ **`5`** 白天 ｜ **`0`** 恢復自動模式

#### 自行編譯與安裝（免 Android Studio / 免 Gradle）
只需 **OpenJDK 17** 與 **Android SDK (`platforms/android-34` + `build-tools/34.0.0`)**：
```powershell
# 1. 編譯、簽名並安裝至電視
.\launcher\build_and_install.ps1 -TvIp <電視區網IP> -JdkPath "<JDK17路徑>" -SdkPath "<AndroidSDK路徑>"

# 2. 啟用開機自啟與 Home 鍵導向
.\scripts\03_enable_sharp_home.ps1 -TvIp <電視區網IP>
```

---

## 100% 一鍵還原原廠狀態

無論何時想恢復電視原本的系統設定與原廠 Google 桌面，只需執行：
```powershell
.\scripts\99_restore_sharp_tv.ps1 -TvIp <電視區網IP>
```
若曾於電視設定中手動停用系統預載 App，於 **設定 → 應用程式 → 已停用的應用程式** 重新啟用即可。

---

## 版本更新紀錄（Changelog）

- **v1.3.5**：修正 Sharp 電視冷重開機與遙控器待機喚醒後停留在 HDMI／傳統電視（`SmartCentralActivity`）畫面的問題；新增冷開機防蓋過保護視窗、`ACTION_SCREEN_ON` 待機喚醒自動回首頁、主動點選訊號源放行機制，並於建置腳本加入升級後自動重啟無障礙服務。
- **v1.3.4**：右側一週天氣欄縮窄為 `98px` 超纖細修長直列並延伸至程式列上方，全面改採低調霧暗色系，釋放超過 85% 巨幅風景視野。
- **v1.3.1**：新增遙控器數字鍵 `1`～`5` 快捷預覽五種天氣／時段情境、`0` 一鍵恢復自動模式。
- **v1.3.0**：隨機免費圖庫擴充至數萬張高容量寬螢幕池（`ratios=landscape`），加入 24 張洗牌快取佇列與跨重開 200 張歷史去重機制，徹底解決重複抽圖與限流問題。
- **v1.2.6**：首版完整公開發佈（內嵌 22 張官方公開根憑證、零殘影操作、一鍵清理背景程式、免 Root 開機與 Home 鍵導向）。

---

## 專案目錄結構

```text
sharp-tv-optimizer/
├── README.md                          # 完整流程與技術指南
├── LICENSE                            # MIT 授權條款
├── docs/screenshots/                  # 實機操作與畫面截圖
├── scripts/
│   ├── 01_collect_health_check.ps1    # 唯讀系統健檢資料蒐集
│   ├── 02_optimize_sharp_tv.ps1       # 系統底層效能優化
│   ├── 03_enable_sharp_home.ps1       # 啟用開機與 Home 鍵首頁導向
│   └── 99_restore_sharp_tv.ps1        # 100% 一鍵完整還原
└── launcher/                          # Sharp 精簡首頁 v1.3.5 原始碼
    ├── AndroidManifest.xml
    ├── build_and_install.ps1          # 參數化純 CLI 一鍵建置安裝腳本
    ├── assets/                        # 前端介面與公開根憑證
    ├── res/xml/                       # 無障礙 Home 鍵導向設定
    └── src/tw/rock/sharphome/         # MainActivity / BootReceiver / HomeGuardService
```

## 授權

本專案採用 [MIT License](LICENSE) 開源釋出。

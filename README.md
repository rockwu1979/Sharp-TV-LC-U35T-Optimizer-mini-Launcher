# Sharp LC-U35T（Android TV 6.0.1）老舊智慧電視深度優化與精簡首頁指南

這是一套針對 **Sharp 4K 智慧電視（型號 `LC-U35T`，Android TV 6.0.1 / MediaTek MT5890 / 1.31 GB RAM）** 的完整系統健檢、效能微調、SmartTube 最佳化，以及專屬 **「Sharp 精簡首頁（`tw.rock.sharphome`）」** 的實戰開源專案。

所有調整皆在 **免 Root（Non-Root）** 環境下透過 ADB 完成，且 **100% 可逆**，隨時可透過 [scripts/99_restore_sharp_tv.ps1](scripts/99_restore_sharp_tv.ps1) 一鍵恢復原廠狀態。

---

## 實機畫面預覽

| 新加坡濱海夜景（隨機免費圖庫） | 倫敦城市夜景（隨機免費圖庫） |
| :---: | :---: |
| ![新加坡濱海夜景](docs/screenshots/home_singapore_night.png) | ![倫敦夜景](docs/screenshots/home_london_night.png) |

| 一鍵清理背景程式（實測釋放 +169 MB RAM） |
| :---: |
| ![一鍵清理背景程式](docs/screenshots/home_ram_cleanup.png) |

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

### 階段四：打造並部署專屬「Sharp 精簡首頁」(`tw.rock.sharphome`)

專為老舊 Android TV 6.0.1 與 1.31 GB RAM 量身打造的 62 KB 極輕量首頁 App（[launcher/](launcher/)）：

#### 核心特色
- **徹底解決 Android 6 舊憑證過期問題**：於 `assets/` 內嵌官方公開根憑證（Let's Encrypt `isrgrootx1.pem`、GlobalSign `globalsign_r4.der`、Google Trust Services `gts_roots.pem`），透過自訂 `SSLContext(TLSv1.2)` 正統驗證連線，免修改系統分區、免不安全的 SSL bypass。
- **高雄即時天氣＋一週 7 天預報**：直連免費公開的 [Open-Meteo API](https://open-meteo.com/)（無需 API Key），精簡小巧排版並在畫面中央保留大片留白。
  - 若要修改成其他城市，只需調整 [MainActivity.java](launcher/src/tw/rock/sharphome/MainActivity.java) 的 `WEATHER_URL` 經緯度與 [index.html](launcher/assets/index.html) 城市名稱即可。
- **情境自動動態背景圖（免費圖庫亂數抓取）**：
  - 串接 **Wallhaven 公開 16:9 免費圖庫 API**（`categories=100&purity=100&ratios=16x9&sorting=random`，免 API Key），並內建 Pexels 備援圖庫確保離線不黑屏。
  - 依即時天氣與本地時間自動切換情境（每 3 分鐘自動輪播，按 `▼` 鍵可隨時隨機換圖）：
    - 🌧️ **下雨天（最高優先）**：雨夜街景、細雨窗景、雨中自然、雨滴倒影
    - 🌅 **凌晨（05:00–07:59）**：海岸日出、群山曙光、晨曦雲海
    - 🌇 **下午接近晚上（16:30–18:59）**：夕陽晚霞、海面落日、都會黃昏
    - 🌃 **晚上（19:00–04:59）**：東京、香港、紐約、巴黎、倫敦、首爾、新加坡等世界各國夜景
    - 🏞️ **白天晴朗（08:00–16:29）**：高山湖泊、自然風光、海岸晴空
  - **保護 1.31 GB RAM**：Java 端自動將高解析度原圖降採樣壓縮為 `1920×1080 JPEG` 並透過 `WebViewClient.shouldInterceptRequest` 本地串流，且自動只保留最新 10 張快取。
- **零殘影遙控器操作**：專為 Android 6 / Mali GPU 拿掉 `filter: blur` 與按鈕 `transform/transition` 補間動畫，焦點改用固定原位高對比白框，左右快速連按零殘影。
- **⚡ 一鍵清理背景程式**：Dock 最右側提供一鍵清理按鈕，透過標準 `KILL_BACKGROUND_PROCESSES` 安全釋放所有非核心背景 App 並即時刷新可用 RAM（實測釋放 `+169 MB`）。
- **免 Root 預設首頁導向（零風險、100% 可逆）**：
  - 內建 `BootReceiver`（開機自動進入精簡首頁）與超輕量 `HomeGuardService`（僅監聽原廠 `com.google.android.leanbacklauncher`，平常完全休眠 0% 負擔）。
  - 在 App 內按返回鍵可 0 秒直接回到精簡首頁；按遙控器 Home 鍵約 5 秒後（Android 6 原生 `stopAppSwitches()` 保護期結束）自動導回精簡首頁。

#### 遙控器操作一覽
- `◀` `▶`：選擇底部項目　｜　`●` 確定：開啟應用程式／執行清理
- `▲`：手動立即更新一週天氣
- `▼`：立刻從免費圖庫隨機換一張背景圖
- `MENU`（若遙控器支援）：手動循環預覽不同情境（自動 / 夜景 / 雨景 / 日出 / 黃昏 / 白天）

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
└── launcher/                          # Sharp 精簡首頁 v1.2.6 原始碼
    ├── AndroidManifest.xml
    ├── build_and_install.ps1          # 參數化純 CLI 一鍵建置安裝腳本
    ├── assets/                        # 前端介面與公開根憑證
    ├── res/xml/                       # 無障礙 Home 鍵導向設定
    └── src/tw/rock/sharphome/         # MainActivity / BootReceiver / HomeGuardService
```

## 授權

本專案採用 [MIT License](LICENSE) 開源釋出。

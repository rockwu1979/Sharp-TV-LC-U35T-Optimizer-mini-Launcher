<#
.SYNOPSIS
    無須 Android Studio / Gradle，使用純 OpenJDK 17 + Android Build-Tools 34
    一鍵編譯、v1+v2 簽名並安裝「Sharp Home」至 Android TV 6.0.1。
    安裝並啟動 App 前會先備份原始系統設定（與 scripts/02、03 共用同一份 backup_original_settings.json）。
.EXAMPLE
    .\build_and_install.ps1 -TvIp 192.168.1.100 -SdkPath "C:\Android\Sdk" -JdkPath "C:\Program Files\Java\jdk-17"
.EXAMPLE
    .\build_and_install.ps1 -BuildOnly -SdkPath "C:\Android\Sdk" -JdkPath "C:\Program Files\Java\jdk-17"
#>
param(
    [string]$TvIp = "",
    [int]$Port = 5555,
    [string]$AdbPath = "adb",
    [string]$JdkPath = $env:JAVA_HOME,
    [string]$SdkPath = $env:ANDROID_HOME,
    [string]$BuildToolsVer = "34.0.0",
    [string]$PlatformVer = "android-34",
    [string]$BackupPath = (Join-Path (Split-Path -Parent $PSScriptRoot) "scripts\backup_original_settings.json"),
    [string]$KeystorePass = $(if ($env:SHARPHOME_KS_PASS) { $env:SHARPHOME_KS_PASS } else { "changeit_local_only" }),
    [switch]$BuildOnly,
    [switch]$Force
)

$ErrorActionPreference = "Stop"
$proj = $PSScriptRoot

if (-not $JdkPath -or -not (Test-Path (Join-Path $JdkPath "bin\javac.exe"))) {
    throw "請透過 -JdkPath 或 JAVA_HOME 指定 JDK 17 路徑。"
}
if (-not $SdkPath -or -not (Test-Path (Join-Path $SdkPath "build-tools\$BuildToolsVer\aapt2.exe"))) {
    throw "請透過 -SdkPath 或 ANDROID_HOME 指定含 platforms\$PlatformVer 與 build-tools\$BuildToolsVer 的 Android SDK 路徑。"
}

$env:JAVA_HOME = $JdkPath
$env:ANDROID_HOME = $SdkPath
$env:PATH = "$JdkPath\bin;$env:PATH"

$bt = Join-Path $SdkPath "build-tools\$BuildToolsVer"
$androidJar = Join-Path $SdkPath "platforms\$PlatformVer\android.jar"
$build = Join-Path $proj "build"
$resDir = Join-Path $proj "res\drawable"

New-Item -ItemType Directory -Force -Path $build, $resDir, (Join-Path $build "gen"), (Join-Path $build "obj"), (Join-Path $build "dex") | Out-Null

# 1. Generate clean TV banner (320x180) & app icon (96x96)
Add-Type -AssemblyName System.Drawing
function Make-Png {
    param([string]$Path, [int]$W, [int]$H, [string]$Text, [float]$FontSize)
    $bmp = New-Object System.Drawing.Bitmap($W, $H)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $rect = New-Object System.Drawing.Rectangle(0, 0, $W, $H)
    $brush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        $rect,
        [System.Drawing.Color]::FromArgb(255, 25, 43, 77),
        [System.Drawing.Color]::FromArgb(255, 14, 116, 144),
        45
    )
    $g.FillRectangle($brush, $rect)
    $font = New-Object System.Drawing.Font("Segoe UI", $FontSize, [System.Drawing.FontStyle]::Bold)
    $sf = New-Object System.Drawing.StringFormat
    $sf.Alignment = [System.Drawing.StringAlignment]::Center
    $sf.LineAlignment = [System.Drawing.StringAlignment]::Center
    $g.DrawString($Text, $font, [System.Drawing.Brushes]::White, [System.Drawing.RectangleF]$rect, $sf)
    $bmp.Save($Path, [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()
}
Make-Png (Join-Path $resDir "banner.png") 320 180 "Sharp Home" 28
Make-Png (Join-Path $resDir "ic_launcher.png") 96 96 "SH" 32

# 2. Compile & link resources with aapt2
Write-Host "=== [1] aapt2 compile & link ==="
$resZip = Join-Path $build "res.zip"
& "$bt\aapt2.exe" compile --dir (Join-Path $proj "res") -o $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed (exit=$LASTEXITCODE)" }
$unsignedApk = Join-Path $build "unsigned.apk"
& "$bt\aapt2.exe" link `
    -I $androidJar `
    --manifest (Join-Path $proj "AndroidManifest.xml") `
    -A (Join-Path $proj "assets") `
    --java (Join-Path $build "gen") `
    -o $unsignedApk `
    $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed (exit=$LASTEXITCODE)" }

# 3. Compile Java (Java 8 bytecode for Android 6.0 API 23)
Write-Host "=== [2] javac ==="
$objDir = Join-Path $build "obj"
if (Test-Path $objDir) { Remove-Item $objDir -Recurse -Force }
New-Item -ItemType Directory -Force -Path $objDir | Out-Null
$javaFiles = @(Get-ChildItem -Path (Join-Path $proj "src"), (Join-Path $build "gen") -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName)
& "$JdkPath\bin\javac.exe" -encoding UTF-8 --release 8 -cp $androidJar -d $objDir @javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

# 4. Pack .class into classes.jar & convert to classes.dex with d8 (avoids Windows 8191-char cmd limit)
Write-Host "=== [3] d8 ==="
$classesJar = Join-Path $build "classes.jar"
if (Test-Path $classesJar) { Remove-Item $classesJar -Force }
& "$JdkPath\bin\jar.exe" cf $classesJar -C $objDir .
if ($LASTEXITCODE -ne 0) { throw "jar cf classes.jar failed" }
$dexDir = Join-Path $build "dex"
if (Test-Path $dexDir) { Remove-Item $dexDir -Recurse -Force }
New-Item -ItemType Directory -Force -Path $dexDir | Out-Null
& "$bt\d8.bat" --min-api 23 --lib $androidJar --output $dexDir $classesJar
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

# 5. Package classes.dex
Write-Host "=== [4] Packaging classes.dex ==="
Push-Location (Join-Path $build "dex")
& "$JdkPath\bin\jar.exe" uf $unsignedApk classes.dex
Pop-Location
if ($LASTEXITCODE -ne 0) { throw "jar uf failed" }

# 6. Zipalign
Write-Host "=== [5] zipalign ==="
$alignedApk = Join-Path $build "aligned.apk"
& "$bt\zipalign.exe" -f 4 $unsignedApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed (exit=$LASTEXITCODE)" }

# 7. Sign APK (v1 + v2 required for Android 6.0 compatibility)
Write-Host "=== [6] apksigner (v1 + v2) ==="
$ks = Join-Path $proj "sharp_home.jks"
if (-not (Test-Path $ks)) {
    & "$JdkPath\bin\keytool.exe" -genkeypair -v -keystore $ks -keyalg RSA -keysize 2048 -validity 10000 `
        -alias sharphome -storepass $KeystorePass -keypass $KeystorePass -dname "CN=SharpHome,O=Local,C=TW"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed (exit=$LASTEXITCODE)" }
}
$finalApk = Join-Path $proj "sharp_home.apk"
& "$bt\apksigner.bat" sign --ks $ks --ks-key-alias sharphome --ks-pass "pass:$KeystorePass" --key-pass "pass:$KeystorePass" `
    --v1-signing-enabled true --v2-signing-enabled true --out $finalApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed (exit=$LASTEXITCODE)" }
& "$bt\apksigner.bat" verify $finalApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed (exit=$LASTEXITCODE)" }
Get-Item $finalApk | Select-Object Name, Length

if ($BuildOnly -or -not $TvIp) {
    Write-Host "=== BUILD DONE: $finalApk ==="
    exit 0
}

# 8. Backup original TV settings BEFORE installing/launching Sharp Home, then safely merge services
$dev = "${TvIp}:${Port}"
Write-Host "=== [7] Backing up settings & installing to $dev ==="
$commonLib = Join-Path (Split-Path -Parent $proj) "scripts\lib\adb_common.ps1"
if (-not (Test-Path $commonLib)) {
    throw "找不到共用函式庫：$commonLib"
}
. $commonLib
Connect-SharpTv -AdbPath $AdbPath -Dev $dev
Assert-TargetDeviceCompatible -AdbPath $AdbPath -Dev $dev -Force:$Force

# Capture pre-install original settings (including screen_off_timeout & sleep_timeout) BEFORE App starts
Save-TvSettingsBackupIfMissing -AdbPath $AdbPath -Dev $dev -BackupPath $BackupPath

$prevPref = $ErrorActionPreference
try {
    $ErrorActionPreference = "Continue"
    $instRaw = & $AdbPath -s $dev install -r $finalApk 2>&1
    $instExit = $LASTEXITCODE
} finally {
    $ErrorActionPreference = $prevPref
}
$instOut = (($instRaw | ForEach-Object { $_.ToString() }) -join "`n").Trim()
if ($instExit -ne 0 -or $instOut -notmatch "Success") { throw "APK install failed: $instOut" }

Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "am force-stop tw.rock.sharphome" | Out-Null
Start-Sleep -Seconds 1

$curA11y = Get-TvSetting -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_accessibility_services"
$newA11y = Test-ColonListAdd -CurrentValue $curA11y -Entry "tw.rock.sharphome/tw.rock.sharphome.HomeGuardService"
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "accessibility_enabled" -Value "0"
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_accessibility_services" -Value $newA11y
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "accessibility_enabled" -Value "1"

$curNl = Get-TvSetting -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_notification_listeners"
$newNl = Test-ColonListAdd -CurrentValue $curNl -Entry "tw.rock.sharphome/tw.rock.sharphome.MediaBridgeService"
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_notification_listeners" -Value $newNl

Set-AppOpVerified -AdbPath $AdbPath -Dev $dev -Package "tw.rock.sharphome" -Op "WRITE_SETTINGS" -Mode "allow"
Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm grant tw.rock.sharphome android.permission.WRITE_SECURE_SETTINGS" | Out-Null
Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm grant tw.rock.sharphome android.permission.READ_EXTERNAL_STORAGE" | Out-Null
Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm grant tw.rock.sharphome android.permission.WRITE_EXTERNAL_STORAGE" | Out-Null
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "screensaver_enabled" -Value "0"
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "sleep_timeout" -Value "-1"
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "system" -Key "screen_off_timeout" -Value "2147483647"
Start-Sleep -Seconds 1
Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "am start -n tw.rock.sharphome/.MainActivity" | Out-Null
Write-Host "=== INSTALL & LAUNCH DONE ==="
Write-Host "SECURITY REMINDER: 設定全部測試完成後，請至電視『設定 -> 開發人員選項』關閉網路偵錯 / USB 偵錯。"

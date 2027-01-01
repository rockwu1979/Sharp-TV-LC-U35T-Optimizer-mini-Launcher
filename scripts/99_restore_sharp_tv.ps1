<#
.SYNOPSIS
    還原 Sharp TV 設定與原廠桌面：
    - 只從無障礙／通知監聽清單移除 Sharp Home 自身項目，保留使用者其他服務
    - 預設解除安裝 tw.rock.sharphome（確保重開機不再啟動 Sharp Home；加 -KeepApp 可保留 App）
    - 優先讀取 backup_original_settings.json 精準還原修改前原值（原本為空則刪除）
    - 支援 -UseStockDefaults 強制套用 Android TV 標準出廠預設值（適用曾跑過舊版腳本、備份非原廠值的電視）
    - 所有設定、定位（+provider/-provider）與 appops 皆讀回比對驗證，不符計入失敗
.EXAMPLE
    .\99_restore_sharp_tv.ps1 -TvIp 192.168.1.100
.EXAMPLE
    .\99_restore_sharp_tv.ps1 -TvIp 192.168.1.100 -UseStockDefaults
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$TvIp,
    [int]$Port = 5555,
    [string]$AdbPath = "adb",
    [string]$BackupPath = (Join-Path $PSScriptRoot "backup_original_settings.json"),
    [switch]$KeepApp,
    [switch]$UseStockDefaults
)

$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "lib\adb_common.ps1")

$dev = "${TvIp}:${Port}"
Connect-SharpTv -AdbPath $AdbPath -Dev $dev

$failed = 0

Write-Host "=== [1] Removing ONLY Sharp Home entries from accessibility & notification listeners ==="
$a11yEntry = "tw.rock.sharphome/tw.rock.sharphome.HomeGuardService"
$curA11y = Get-TvSetting -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_accessibility_services"
$remA11y = Test-ColonListRemove -CurrentValue $curA11y -Entry $a11yEntry
if ($remA11y -eq "") {
    Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_accessibility_services" -Value $null
    Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "accessibility_enabled" -Value "0"
} else {
    Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_accessibility_services" -Value $remA11y
    Write-Host "  [OK] Preserved other accessibility services: $remA11y"
}

$nlEntry = "tw.rock.sharphome/tw.rock.sharphome.MediaBridgeService"
$curNl = Get-TvSetting -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_notification_listeners"
$remNl = Test-ColonListRemove -CurrentValue $curNl -Entry $nlEntry
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_notification_listeners" -Value $(if ($remNl -eq "") { $null } else { $remNl })

if (-not $KeepApp) {
    Write-Host "=== [2] Uninstalling tw.rock.sharphome so BootReceiver will not run on reboot ==="
    $pkgCheck = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm path tw.rock.sharphome" -AllowError
    if ($pkgCheck.Output -match "package:") {
        $prevPref = $ErrorActionPreference
        try {
            $ErrorActionPreference = "Continue"
            $unRaw = & $AdbPath -s $dev uninstall tw.rock.sharphome 2>&1
            $unExit = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $prevPref
        }
        $unOut = (($unRaw | ForEach-Object { $_.ToString() }) -join " ").Trim()
        if ($unExit -ne 0 -or $unOut -notmatch "Success") {
            Write-Warning "移除 tw.rock.sharphome 失敗：$unOut"
            $failed++
        } else {
            Write-Host "  [OK] Uninstalled tw.rock.sharphome"
        }
    } else {
        Write-Host "  [SKIP] tw.rock.sharphome not installed"
    }
} else {
    Write-Host "=== [2] Keeping tw.rock.sharphome (-KeepApp): revoking permissions & stopping app ==="
    $pkgCheck = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm path tw.rock.sharphome" -AllowError
    if ($pkgCheck.Output -match "package:") {
        try {
            Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm revoke tw.rock.sharphome android.permission.WRITE_SECURE_SETTINGS" | Out-Null
            Write-Host "  [OK] revoked WRITE_SECURE_SETTINGS"
        } catch {
            Write-Warning $_.Exception.Message
            $failed++
        }
        try {
            Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm revoke tw.rock.sharphome android.permission.READ_EXTERNAL_STORAGE" | Out-Null
            Write-Host "  [OK] revoked READ_EXTERNAL_STORAGE"
        } catch {
            Write-Warning $_.Exception.Message
            $failed++
        }
        try {
            Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm revoke tw.rock.sharphome android.permission.WRITE_EXTERNAL_STORAGE" | Out-Null
            Write-Host "  [OK] revoked WRITE_EXTERNAL_STORAGE"
        } catch {
            Write-Warning $_.Exception.Message
            $failed++
        }
        try {
            Set-AppOpVerified -AdbPath $AdbPath -Dev $dev -Package "tw.rock.sharphome" -Op "WRITE_SETTINGS" -Mode "default"
        } catch {
            Write-Warning $_.Exception.Message
            $failed++
        }
        try {
            Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "am force-stop tw.rock.sharphome" | Out-Null
            Write-Host "  [OK] stopped tw.rock.sharphome (BootReceiver stays inert while HomeGuardService is disabled)"
        } catch {
            Write-Warning $_.Exception.Message
            $failed++
        }
    } else {
        Write-Host "  [SKIP] tw.rock.sharphome not installed"
    }
}

Write-Host "=== [3] Restoring TV settings (with readback verification) ==="
if ((-not $UseStockDefaults) -and (Test-Path $BackupPath)) {
    Write-Host "Restoring pre-optimization values from: $BackupPath"
    $bk = Get-Content $BackupPath -Raw -Encoding utf8 | ConvertFrom-Json
    if ($bk.PSObject.Properties["suspectedPreModified"] -and $bk.suspectedPreModified) {
        Write-Warning "注意：此備份檔標記為『非原廠值』（建立當時已偵測到修改痕跡：$($bk.suspectedFields -join ', ')）。若希望改回 Android TV 標準預設值，請改執行 -UseStockDefaults。"
    }
    $skipKeys = @("secure/enabled_accessibility_services", "secure/accessibility_enabled", "secure/enabled_notification_listeners")
    foreach ($prop in $bk.settings.PSObject.Properties) {
        if ($skipKeys -contains $prop.Name) { continue }
        if (-not (Test-ValidSettingKey -FullKey $prop.Name)) {
            Write-Warning "安全拒絕：備份檔包含非法設定鍵名 '$($prop.Name)'，已略過並計入失敗。"
            $failed++
            continue
        }
        $pair = $prop.Name.Split('/')
        $ns = $pair[0]; $key = $pair[1]; $origVal = $prop.Value
        try {
            if ($prop.Name -eq "secure/location_providers_allowed") {
                Set-LocationProvidersVerified -AdbPath $AdbPath -Dev $dev -TargetProvidersCsv $origVal
                continue
            }
            if ($prop.Name -eq "global/wifi_on" -and $origVal -eq "1") {
                Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "svc wifi enable" | Out-Null
            }
            Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace $ns -Key $key -Value $origVal
        } catch {
            Write-Warning $_.Exception.Message
            $failed++
        }
    }
    foreach ($ap in $bk.appops.PSObject.Properties) {
        if (-not (Test-ValidPackageName -PackageName $ap.Name)) {
            Write-Warning "安全拒絕：備份檔包含非法套件名稱 '$($ap.Name)'，已略過並計入失敗。"
            $failed++
            continue
        }
        $mode = if ($ap.Value) { [string]$ap.Value } else { "default" }
        if (-not (Test-ValidAppOpMode -Mode $mode)) {
            Write-Warning "安全拒絕：備份檔包含非法 appops 模式 '$mode'（套件 $($ap.Name)），已略過並計入失敗。"
            $failed++
            continue
        }
        $pkgCheck = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm path $($ap.Name)" -AllowError
        if ($pkgCheck.Output -notmatch "package:") {
            Write-Host "  [SKIP] $($ap.Name) not installed"
            continue
        }
        try {
            Set-AppOpVerified -AdbPath $AdbPath -Dev $dev -Package $ap.Name -Op "WAKE_LOCK" -Mode $mode
        } catch {
            Write-Warning $_.Exception.Message
            $failed++
        }
    }
} else {
    if ($UseStockDefaults) {
        Write-Host "Using Android TV stock default values (-UseStockDefaults specified)."
    } else {
        Write-Warning "找不到修改前備份檔 ($BackupPath)！將改用 Android TV 通用預設值進行還原（部分值可能與您原先設定不完全相同）。"
    }
    Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "svc wifi enable" -AllowError | Out-Null
    $fallbackSettings = @(
        @{ ns = "global"; key = "wifi_on"; val = "1" },
        @{ ns = "global"; key = "wifi_scan_always_enabled"; val = "1" },
        @{ ns = "global"; key = "ble_scan_always_enabled"; val = "1" },
        @{ ns = "global"; key = "wifi_networks_available_notification_on"; val = "1" },
        @{ ns = "global"; key = "window_animation_scale"; val = "1.0" },
        @{ ns = "global"; key = "transition_animation_scale"; val = "1.0" },
        @{ ns = "global"; key = "animator_duration_scale"; val = "1.0" },
        @{ ns = "system"; key = "window_animation_scale"; val = "1.0" },
        @{ ns = "system"; key = "transition_animation_scale"; val = "1.0" },
        @{ ns = "system"; key = "haptic_feedback_enabled"; val = "1" },
        @{ ns = "system"; key = "lockscreen_sounds_enabled"; val = "1" },
        @{ ns = "system"; key = "dtmf_tone"; val = "1" },
        @{ ns = "system"; key = "screen_off_timeout"; val = "1200000" },
        @{ ns = "global"; key = "power_sounds_enabled"; val = "1" },
        @{ ns = "global"; key = "wifi_watchdog_on"; val = "1" },
        @{ ns = "global"; key = "send_action_app_error"; val = "1" },
        @{ ns = "global"; key = "package_verifier_enable"; val = "1" },
        @{ ns = "secure"; key = "screensaver_enabled"; val = "1" },
        @{ ns = "secure"; key = "sleep_timeout"; val = "-1" }
    )
    foreach ($s in $fallbackSettings) {
        try {
            Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace $s.ns -Key $s.key -Value $s.val
        } catch {
            Write-Warning $_.Exception.Message
            $failed++
        }
    }
    try {
        Set-LocationProvidersVerified -AdbPath $AdbPath -Dev $dev -TargetProvidersCsv "gps,network"
    } catch {
        Write-Warning $_.Exception.Message
        $failed++
    }
    foreach ($pkg in @("com.android.printspooler", "com.android.dreams.basic", "com.google.android.marvin.talkback")) {
        $pkgCheck = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm path $pkg" -AllowError
        if ($pkgCheck.Output -notmatch "package:") {
            Write-Host "  [SKIP] $pkg not installed"
            continue
        }
        try {
            Set-AppOpVerified -AdbPath $AdbPath -Dev $dev -Package $pkg -Op "WAKE_LOCK" -Mode "default"
        } catch {
            Write-Warning $_.Exception.Message
            $failed++
        }
    }
}

Write-Host ""
if ($failed -gt 0) {
    Write-Warning "還原完成但有 $failed 項驗證失敗，請檢視上方訊息。"
    exit 2
}
Write-Host "Restore completed cleanly with 0 verification errors! If you manually disabled system apps in TV Settings, re-enable them under Settings -> Apps -> Disabled apps."

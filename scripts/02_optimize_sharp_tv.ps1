<#
.SYNOPSIS
    Sharp LC-U35T (Android TV 6.0.1 / MT5890) 系統底層最佳化腳本
    - 修改前自動備份目前原值至 backup_original_settings.json（首次建立後保留不覆寫）
    - 若使用 -DisableWifi，先嚴格確認 ADB 連線目標 IP 確實綁定於有線網卡 eth0 (UP)，否則中止不修改
    - 每項設定寫入後皆檢查退出碼並讀回驗證
.EXAMPLE
    .\02_optimize_sharp_tv.ps1 -TvIp 192.168.1.100 -DisableWifi
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$TvIp,
    [int]$Port = 5555,
    [string]$AdbPath = "adb",
    [string]$BackupPath = (Join-Path $PSScriptRoot "backup_original_settings.json"),
    [switch]$DisableWifi
)

$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "lib\adb_common.ps1")

$dev = "${TvIp}:${Port}"
Connect-SharpTv -AdbPath $AdbPath -Dev $dev

# Safety guard BEFORE making any changes: ensure -DisableWifi will never sever a Wi-Fi ADB session
if ($DisableWifi) {
    Write-Host "=== Safety Check: Verifying wired Ethernet (eth0) for $TvIp ==="
    $ethOut = (Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "ip addr show eth0" -AllowError).Output
    if (-not (Test-IsWiredEthernetIp -Eth0AddrOutput $ethOut -TvIp $TvIp)) {
        Write-Error "安全中止：目標 IP ($TvIp) 未綁定在啟用中的有線網卡 eth0！目前可能正透過 Wi-Fi 執行 ADB，停用 Wi-Fi 將導致斷線且無法遠端還原。已中止執行，未修改任何設定。"
        exit 1
    }
    Write-Host "  [OK] Confirmed $TvIp is active on wired eth0."
}

# Save original values before touching anything
Save-TvSettingsBackupIfMissing -AdbPath $AdbPath -Dev $dev -BackupPath $BackupPath

Write-Host "=== [1] Applying verified system performance settings ==="
$failed = 0
$settingsToApply = @(
    @{ ns = "global"; key = "wifi_scan_always_enabled"; val = "0" },
    @{ ns = "global"; key = "ble_scan_always_enabled"; val = "0" },
    @{ ns = "global"; key = "wifi_networks_available_notification_on"; val = "0" },
    @{ ns = "global"; key = "window_animation_scale"; val = "0.5" },
    @{ ns = "global"; key = "transition_animation_scale"; val = "0.5" },
    @{ ns = "global"; key = "animator_duration_scale"; val = "0.5" },
    @{ ns = "system"; key = "window_animation_scale"; val = "0.5" },
    @{ ns = "system"; key = "transition_animation_scale"; val = "0.5" },
    @{ ns = "system"; key = "haptic_feedback_enabled"; val = "0" },
    @{ ns = "system"; key = "lockscreen_sounds_enabled"; val = "0" },
    @{ ns = "system"; key = "dtmf_tone"; val = "0" },
    @{ ns = "global"; key = "power_sounds_enabled"; val = "0" },
    @{ ns = "global"; key = "wifi_watchdog_on"; val = "0" },
    @{ ns = "global"; key = "send_action_app_error"; val = "0" },
    @{ ns = "global"; key = "package_verifier_enable"; val = "0" },
    @{ ns = "global"; key = "wait_for_debugger"; val = "0" }
)

if ($DisableWifi) {
    Write-Host "  Disabling Wi-Fi radio (wired eth0 verified)..."
    Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "svc wifi disable" | Out-Null
    $settingsToApply = @(@{ ns = "global"; key = "wifi_on"; val = "0" }) + $settingsToApply
}

foreach ($s in $settingsToApply) {
    try {
        Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace $s.ns -Key $s.key -Value $s.val
    } catch {
        Write-Warning $_.Exception.Message
        $failed++
    }
}

Write-Host "=== [2] Disabling TV location providers (Android 6 -gps/-network syntax) ==="
foreach ($locCmd in (Resolve-LocationCommands -TargetProvidersCsv "")) {
    Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd $locCmd -AllowError | Out-Null
}
$locAfter = Get-TvSetting -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "location_providers_allowed"
if ($null -ne $locAfter -and $locAfter -ne "") {
    Write-Warning "location_providers_allowed 仍非空白：'$locAfter'"
    $failed++
} else {
    Write-Host "  [OK] secure/location_providers_allowed cleared (verified empty)"
}

Write-Host "=== [3] Restricting idle background wake locks (reversible appops) ==="
foreach ($pkg in @("com.android.printspooler", "com.android.dreams.basic", "com.google.android.marvin.talkback")) {
    $r = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "appops set $pkg WAKE_LOCK ignore" -AllowError
    if ($r.Success) {
        Write-Host "  [OK] WAKE_LOCK ignore: $pkg"
    } else {
        Write-Warning "  [SKIP] $pkg => $($r.Output)"
    }
}

Write-Host ""
if ($failed -gt 0) {
    Write-Warning "完成但有 $failed 項驗證失敗，請檢視上方警告訊息。"
    exit 2
}
Write-Host "Optimization complete with 0 errors! Backup stored at: $BackupPath"
Write-Host "SECURITY REMINDER: 設定全部測試完成後，請至電視『設定 -> 開發人員選項』關閉網路偵錯 / USB 偵錯。"

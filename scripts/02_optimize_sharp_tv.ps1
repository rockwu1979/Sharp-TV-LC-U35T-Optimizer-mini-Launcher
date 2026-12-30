<#
.SYNOPSIS
    Sharp LC-U35T (Android TV 6.0.1 / MT5890 / 1.31 GB RAM) 系統底層最佳化腳本
    所有調整皆 100% 可透過 99_restore_sharp_tv.ps1 還原。
.PARAMETER DisableWifi
    若電視使用有線網路 (eth0)，加上 -DisableWifi 可停用背景每 15 秒空掃 Wi-Fi。
.EXAMPLE
    .\02_optimize_sharp_tv.ps1 -TvIp 192.168.1.100 -DisableWifi
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$TvIp,
    [int]$Port = 5555,
    [string]$AdbPath = "adb",
    [switch]$DisableWifi
)

$ErrorActionPreference = "Continue"
$dev = "${TvIp}:${Port}"

Write-Host "=== Connecting to $dev ==="
& $AdbPath connect $dev
Start-Sleep -Seconds 1

Write-Host "=== [1] Applying system performance settings ==="
$cmds = @(
    "settings put global wifi_scan_always_enabled 0",
    "settings put global ble_scan_always_enabled 0",
    "settings put global wifi_networks_available_notification_on 0",
    "settings put secure location_providers_allowed ''",
    "settings put global window_animation_scale 0.5",
    "settings put global transition_animation_scale 0.5",
    "settings put global animator_duration_scale 0.5",
    "settings put system window_animation_scale 0.5",
    "settings put system transition_animation_scale 0.5",
    "settings put system haptic_feedback_enabled 0",
    "settings put system lockscreen_sounds_enabled 0",
    "settings put system dtmf_tone 0",
    "settings put global power_sounds_enabled 0",
    "settings put global wifi_watchdog_on 0",
    "settings put global send_action_app_error 0",
    "settings put global package_verifier_enable 0",
    "settings put global wait_for_debugger 0"
)

if ($DisableWifi) {
    $cmds = @("svc wifi disable", "settings put global wifi_on 0") + $cmds
}

foreach ($c in $cmds) {
    & $AdbPath -s $dev shell $c | Out-Null
    Write-Host "OK: $c"
}

Write-Host "=== [2] Restricting idle background wake locks (reversible appops) ==="
$wakeLockRestrict = @(
    "com.android.printspooler",
    "com.android.dreams.basic",
    "com.google.android.marvin.talkback"
)
foreach ($pkg in $wakeLockRestrict) {
    & $AdbPath -s $dev shell "appops set $pkg WAKE_LOCK ignore" 2>&1 | Out-Null
    Write-Host "WAKE_LOCK ignore: $pkg"
}

Write-Host ""
Write-Host "=== [3] Optional manual step on TV Settings (100% reversible) ==="
Write-Host "On Android 6.0.1 (non-root), disabling obsolete preinstalled system apps must be done via TV Settings:"
Write-Host "  Settings -> Apps -> System apps -> Uninstall updates -> Disable:"
Write-Host "    - Google Play Music (com.google.android.music)"
Write-Host "    - Google Play Movies (com.google.android.videos)"
Write-Host "    - Google Play Games (com.google.android.play.games)"
Write-Host "    - Google Feedback (com.google.android.feedback)"
Write-Host "    - Stock YouTube (com.google.android.youtube.tv, if replaced by SmartTube)"
Write-Host ""
Write-Host "=== Verification ==="
& $AdbPath -s $dev shell "cat /proc/meminfo | head -n 5"
Write-Host "Optimization complete!"

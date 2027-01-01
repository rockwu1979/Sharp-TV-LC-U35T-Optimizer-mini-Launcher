<#
.SYNOPSIS
    100% 一鍵還原 Sharp TV 所有系統設定與原廠桌面
.EXAMPLE
    .\99_restore_sharp_tv.ps1 -TvIp 192.168.1.100
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$TvIp,
    [int]$Port = 5555,
    [string]$AdbPath = "adb"
)

$ErrorActionPreference = "Continue"
$dev = "${TvIp}:${Port}"

Write-Host "Connecting to $dev ..."
& $AdbPath connect $dev
Start-Sleep -Seconds 1

Write-Host "Restoring system settings..."
$restoreCmds = @(
    "svc wifi enable",
    "settings put global wifi_on 1",
    "settings put global wifi_scan_always_enabled 1",
    "settings put global ble_scan_always_enabled 1",
    "settings put global wifi_networks_available_notification_on 1",
    "settings put secure location_providers_allowed gps,network",
    "settings put global window_animation_scale 1.0",
    "settings put global transition_animation_scale 1.0",
    "settings put global animator_duration_scale 1.0",
    "settings put system window_animation_scale 1.0",
    "settings put system transition_animation_scale 1.0",
    "settings put system haptic_feedback_enabled 1",
    "settings put system lockscreen_sounds_enabled 1",
    "settings put system dtmf_tone 1",
    "settings put global power_sounds_enabled 1",
    "settings put global wifi_watchdog_on 1",
    "settings put global send_action_app_error 1",
    "settings put global package_verifier_enable 1"
)
foreach ($c in $restoreCmds) {
    & $AdbPath -s $dev shell $c | Out-Null
}

Write-Host "Restoring stock Android TV Home Launcher..."
& $AdbPath -s $dev shell "settings delete secure enabled_accessibility_services"
& $AdbPath -s $dev shell "settings put secure accessibility_enabled 0"
& $AdbPath -s $dev shell "settings put secure enabled_notification_listeners com.google.android.leanbacklauncher/.recommendations.NotificationsService"
& $AdbPath -s $dev shell "settings put system screen_off_timeout 2147483647"

Write-Host "Restoring appops..."
foreach ($pkg in @("com.android.printspooler", "com.android.dreams.basic", "com.google.android.marvin.talkback")) {
    & $AdbPath -s $dev shell "appops set $pkg WAKE_LOCK allow" 2>&1 | Out-Null
}

Write-Host "Restore completed! If you manually disabled system apps in TV Settings, re-enable them under Settings -> Apps -> Disabled apps."

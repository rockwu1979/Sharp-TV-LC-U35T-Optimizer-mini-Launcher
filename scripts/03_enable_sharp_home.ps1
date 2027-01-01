<#
.SYNOPSIS
    安全啟用 Sharp Home 所需服務與權限（只附加自身項目，絕不覆寫使用者原本已開啟的其他無障礙／通知服務）。
.EXAMPLE
    .\03_enable_sharp_home.ps1 -TvIp 192.168.1.100
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$TvIp,
    [int]$Port = 5555,
    [string]$AdbPath = "adb",
    [string]$BackupPath = (Join-Path $PSScriptRoot "backup_original_settings.json"),
    [switch]$Force
)

$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "lib\adb_common.ps1")

$dev = "${TvIp}:${Port}"
Connect-SharpTv -AdbPath $AdbPath -Dev $dev
Assert-TargetDeviceCompatible -AdbPath $AdbPath -Dev $dev -Force:$Force
Save-TvSettingsBackupIfMissing -AdbPath $AdbPath -Dev $dev -BackupPath $BackupPath

# Verify tw.rock.sharphome is installed
$pkgCheck = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm path tw.rock.sharphome" -AllowError
if ($pkgCheck.Output -notmatch "package:") {
    throw "尚未安裝 tw.rock.sharphome，請先安裝 sharp_home.apk。"
}

Write-Host "=== [1] Merging HomeGuardService into enabled_accessibility_services ==="
$a11yEntry = "tw.rock.sharphome/tw.rock.sharphome.HomeGuardService"
$curA11y = Get-TvSetting -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_accessibility_services"
$newA11y = Test-ColonListAdd -CurrentValue $curA11y -Entry $a11yEntry
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_accessibility_services" -Value $newA11y
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "accessibility_enabled" -Value "1"

Write-Host "=== [2] Merging MediaBridgeService into enabled_notification_listeners ==="
$nlEntry = "tw.rock.sharphome/tw.rock.sharphome.MediaBridgeService"
$curNl = Get-TvSetting -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_notification_listeners"
$newNl = Test-ColonListAdd -CurrentValue $curNl -Entry $nlEntry
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_notification_listeners" -Value $newNl

Write-Host "=== [3] Granting WRITE_SETTINGS, WRITE_SECURE_SETTINGS & READ_EXTERNAL_STORAGE ==="
Set-AppOpVerified -AdbPath $AdbPath -Dev $dev -Package "tw.rock.sharphome" -Op "WRITE_SETTINGS" -Mode "allow"
Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm grant tw.rock.sharphome android.permission.WRITE_SECURE_SETTINGS" | Out-Null
Write-Host "  [OK] granted WRITE_SECURE_SETTINGS (verified remote exit=0)"
Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm grant tw.rock.sharphome android.permission.READ_EXTERNAL_STORAGE" | Out-Null
Write-Host "  [OK] granted READ_EXTERNAL_STORAGE (verified remote exit=0)"
Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "pm grant tw.rock.sharphome android.permission.WRITE_EXTERNAL_STORAGE" | Out-Null
Write-Host "  [OK] granted WRITE_EXTERNAL_STORAGE (verified remote exit=0)"
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "screensaver_enabled" -Value "0"
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "sleep_timeout" -Value "-1"
Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "system" -Key "screen_off_timeout" -Value "2147483647"

Write-Host "=== [4] Launching Sharp Home ==="
Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "am start -n tw.rock.sharphome/.MainActivity" | Out-Null
Write-Host "Done! Sharp Home services enabled without overwriting existing services."
Write-Host "SECURITY REMINDER: 測試完成後請至電視『設定 -> 開發人員選項』關閉網路偵錯 / USB 偵錯。"

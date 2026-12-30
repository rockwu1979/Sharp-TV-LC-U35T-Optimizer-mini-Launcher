<#
.SYNOPSIS
    啟用「Sharp 精簡首頁」的 Home 鍵自動導向無障礙服務（零風險、無需停用原廠桌面）
.EXAMPLE
    .\03_enable_sharp_home.ps1 -TvIp 192.168.1.100
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$TvIp,
    [int]$Port = 5555,
    [string]$AdbPath = "adb"
)

$ErrorActionPreference = "Stop"
$dev = "${TvIp}:${Port}"

& $AdbPath connect $dev
Start-Sleep -Seconds 1

Write-Host "Enabling HomeGuardService for tw.rock.sharphome ..."
& $AdbPath -s $dev shell "settings put secure enabled_accessibility_services tw.rock.sharphome/tw.rock.sharphome.HomeGuardService"
& $AdbPath -s $dev shell "settings put secure accessibility_enabled 1"
& $AdbPath -s $dev shell "am start -n tw.rock.sharphome/.MainActivity"

Write-Host "Done! Sharp 精簡首頁 is now active on boot and HOME key."

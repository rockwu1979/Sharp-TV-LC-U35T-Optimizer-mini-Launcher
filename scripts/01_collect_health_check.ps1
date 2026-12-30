<#
.SYNOPSIS
    Sharp Android TV 6.0.1 系統健康檢查資料蒐集腳本（唯讀，不修改任何設定）
.EXAMPLE
    .\01_collect_health_check.ps1 -TvIp 192.168.1.100
#>
param(
    [Parameter(Mandatory = $true)]
    [string]$TvIp,
    [int]$Port = 5555,
    [string]$AdbPath = "adb",
    [string]$OutDir = ".\health_check_out"
)

$ErrorActionPreference = "Continue"
$dev = "${TvIp}:${Port}"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

function Run-AdbShell {
    param([string]$Cmd, [string]$OutFile)
    & $AdbPath -s $dev shell $Cmd 2>&1 | Out-File -FilePath (Join-Path $OutDir $OutFile) -Encoding utf8
}

Write-Host "Connecting to $dev ..."
& $AdbPath connect $dev
Start-Sleep -Seconds 1
& $AdbPath devices -l | Out-File -FilePath (Join-Path $OutDir "00_devices.txt") -Encoding utf8

Write-Host "Collecting hardware, memory & storage info..."
Run-AdbShell "getprop" "01_getprop_all.txt"
Run-AdbShell "uname -a; uptime; cat /proc/cpuinfo; echo '--- MEMINFO ---'; cat /proc/meminfo; echo '--- SWAPS ---'; cat /proc/swaps" "02_cpu_mem_uptime.txt"
Run-AdbShell "df; echo '--- DISKSTATS ---'; dumpsys diskstats" "03_storage.txt"
Run-AdbShell "dumpsys meminfo" "04_dumpsys_meminfo.txt"
Run-AdbShell "top -n 1 -m 30; echo '--- PS ---'; ps" "05_top_ps.txt"

Write-Host "Collecting packages & system settings..."
Run-AdbShell "pm list packages -3" "06_packages_3rd.txt"
Run-AdbShell "pm list packages -s -e" "07_packages_sys_enabled.txt"
Run-AdbShell "pm list packages -d" "08_packages_disabled.txt"
Run-AdbShell "settings list global" "10_settings_global.txt"
Run-AdbShell "settings list secure" "11_settings_secure.txt"
Run-AdbShell "settings list system" "12_settings_system.txt"

Write-Host "Collecting network, display & media codecs..."
Run-AdbShell "ip addr; echo '--- ROUTE ---'; ip route; echo '--- WIFI ---'; dumpsys wifi" "13_network_wifi.txt"
Run-AdbShell "dumpsys display" "15_display.txt"
Run-AdbShell "cat /etc/media_codecs.xml" "16_media_codecs.txt"
Run-AdbShell "dumpsys activity services" "18_services.txt"

Write-Host "Health check saved to: $OutDir"

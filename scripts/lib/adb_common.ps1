<#
.SYNOPSIS
    Sharp TV Optimizer 共用 ADB 工具函式庫
    提供：嚴格錯誤檢查、設定讀寫驗證、冒號清單安全增刪、有線網路防呆驗證與原值備份。
#>

function Test-ColonListAdd {
    param([string]$CurrentValue, [string]$Entry)
    $items = @()
    if ($CurrentValue -and $CurrentValue.Trim() -ne "" -and $CurrentValue.Trim() -ne "null") {
        $items = @($CurrentValue.Trim().Split(':') | Where-Object { $_ -and $_.Trim() -ne "" })
    }
    if ($items -notcontains $Entry) {
        $items += $Entry
    }
    return ($items -join ':')
}

function Test-ColonListRemove {
    param([string]$CurrentValue, [string]$Entry)
    $items = @()
    if ($CurrentValue -and $CurrentValue.Trim() -ne "" -and $CurrentValue.Trim() -ne "null") {
        $items = @($CurrentValue.Trim().Split(':') | Where-Object { $_ -and $_.Trim() -ne "" -and $_ -ne $Entry })
    }
    return ($items -join ':')
}

function Resolve-LocationCommands {
    param([string]$TargetProvidersCsv)
    $cmds = @("settings put secure location_providers_allowed -gps", "settings put secure location_providers_allowed -network")
    if ($TargetProvidersCsv -and $TargetProvidersCsv.Trim() -ne "" -and $TargetProvidersCsv.Trim() -ne "null") {
        $parts = @($TargetProvidersCsv.Trim().Split(',') | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne "" })
        foreach ($p in $parts) {
            if ($p -match '^[a-zA-Z0-9_]+$') {
                $cmds += "settings put secure location_providers_allowed +$p"
            }
        }
    }
    return $cmds
}

function Test-IsWiredEthernetIp {
    param([string]$Eth0AddrOutput, [string]$TvIp)
    if (-not $Eth0AddrOutput -or -not $TvIp) { return $false }
    $isUp = ($Eth0AddrOutput -match '\bUP\b') -and ($Eth0AddrOutput -match 'state UP|LOWER_UP')
    $hasIp = $Eth0AddrOutput -match ("inet\s+" + [regex]::Escape($TvIp) + "/")
    return ($isUp -and $hasIp)
}

function Connect-SharpTv {
    param([string]$AdbPath, [string]$Dev)
    Write-Host "Connecting to $Dev ..."
    $prevPref = $ErrorActionPreference
    try {
        $ErrorActionPreference = "Continue"
        $rawConnect = & $AdbPath connect $Dev 2>&1
        $connectExit = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPref
    }
    $out = (($rawConnect | ForEach-Object { $_.ToString() }) -join "`n").Trim()
    if ($connectExit -ne 0 -or $out -match "(?i)(unable to connect|failed to connect|cannot connect)") {
        throw "ADB 連線失敗 ($Dev): $out"
    }
    Start-Sleep -Seconds 1
    $prevPref = $ErrorActionPreference
    try {
        $ErrorActionPreference = "Continue"
        $rawState = & $AdbPath -s $Dev get-state 2>&1
        $stateExit = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPref
    }
    $state = (($rawState | ForEach-Object { $_.ToString() }) -join " ").Trim()
    if ($stateExit -ne 0 -or $state -ne "device") {
        throw "裝置狀態異常 ($Dev): $state"
    }
    Write-Host "Connected: $Dev (state=device)"
}

function Invoke-AdbShellChecked {
    param(
        [string]$AdbPath,
        [string]$Dev,
        [string]$Cmd,
        [switch]$AllowError
    )
    $prevPref = $ErrorActionPreference
    try {
        $ErrorActionPreference = "Continue"
        $raw = & $AdbPath -s $Dev shell $Cmd 2>&1
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPref
    }
    $text = (($raw | ForEach-Object { $_.ToString() }) -join "`n").Trim()
    $hasErr = ($exitCode -ne 0) -or ($text -match "(?i)(SecurityException|Permission Denial|error:|device offline|device not found|not found)")
    if ($hasErr -and -not $AllowError) {
        throw "ADB 指令失敗 [$Cmd] (exit=$exitCode): $text"
    }
    return [PSCustomObject]@{
        Success  = (-not $hasErr)
        ExitCode = $exitCode
        Output   = $text
    }
}

function Get-TvSetting {
    param([string]$AdbPath, [string]$Dev, [string]$Namespace, [string]$Key)
    $r = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "settings get $Namespace $Key"
    $v = $r.Output.Trim()
    if ($v -eq "" -or $v -eq "null") { return $null }
    return $v
}

function Set-TvSettingVerified {
    param(
        [string]$AdbPath,
        [string]$Dev,
        [string]$Namespace,
        [string]$Key,
        [AllowNull()][string]$Value
    )
    if ($null -eq $Value -or $Value -eq "") {
        Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "settings delete $Namespace $Key" | Out-Null
        $after = Get-TvSetting -AdbPath $AdbPath -Dev $Dev -Namespace $Namespace -Key $Key
        if ($null -ne $after -and $after -ne "") {
            throw "驗證失敗：刪除 $Namespace/$Key 後仍讀到 '$after'"
        }
        Write-Host "  [OK] delete $Namespace/$Key (verified empty)"
        return
    }
    $escaped = $Value.Replace("'", "'\''")
    Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "settings put $Namespace $Key '$escaped'" | Out-Null
    $after = Get-TvSetting -AdbPath $AdbPath -Dev $Dev -Namespace $Namespace -Key $Key
    if ($after -ne $Value) {
        throw "驗證失敗：寫入 $Namespace/$Key='$Value' 但讀回 '$after'"
    }
    Write-Host "  [OK] $Namespace/$Key = $Value (verified)"
}

function Save-TvSettingsBackupIfMissing {
    param(
        [string]$AdbPath,
        [string]$Dev,
        [string]$BackupPath
    )
    if (Test-Path $BackupPath) {
        Write-Host "Original settings backup already exists (preserved): $BackupPath"
        return
    }
    Write-Host "Backing up original TV settings before any modification -> $BackupPath"
    $keys = @(
        @{ ns = "global"; key = "wifi_on" },
        @{ ns = "global"; key = "wifi_scan_always_enabled" },
        @{ ns = "global"; key = "ble_scan_always_enabled" },
        @{ ns = "global"; key = "wifi_networks_available_notification_on" },
        @{ ns = "global"; key = "window_animation_scale" },
        @{ ns = "global"; key = "transition_animation_scale" },
        @{ ns = "global"; key = "animator_duration_scale" },
        @{ ns = "global"; key = "power_sounds_enabled" },
        @{ ns = "global"; key = "wifi_watchdog_on" },
        @{ ns = "global"; key = "send_action_app_error" },
        @{ ns = "global"; key = "package_verifier_enable" },
        @{ ns = "global"; key = "wait_for_debugger" },
        @{ ns = "system"; key = "window_animation_scale" },
        @{ ns = "system"; key = "transition_animation_scale" },
        @{ ns = "system"; key = "haptic_feedback_enabled" },
        @{ ns = "system"; key = "lockscreen_sounds_enabled" },
        @{ ns = "system"; key = "dtmf_tone" },
        @{ ns = "system"; key = "screen_off_timeout" },
        @{ ns = "secure"; key = "location_providers_allowed" },
        @{ ns = "secure"; key = "screensaver_enabled" },
        @{ ns = "secure"; key = "sleep_timeout" },
        @{ ns = "secure"; key = "enabled_accessibility_services" },
        @{ ns = "secure"; key = "accessibility_enabled" },
        @{ ns = "secure"; key = "enabled_notification_listeners" }
    )

    $snapshot = [ordered]@{
        backedUpAt = (Get-Date).ToString("o")
        device     = $Dev
        settings   = [ordered]@{}
        appops     = [ordered]@{}
    }
    foreach ($k in $keys) {
        $val = Get-TvSetting -AdbPath $AdbPath -Dev $Dev -Namespace $k.ns -Key $k.key
        $snapshot.settings["$($k.ns)/$($k.key)"] = $val
    }
    foreach ($pkg in @("com.android.printspooler", "com.android.dreams.basic", "com.google.android.marvin.talkback")) {
        $res = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "appops get $pkg WAKE_LOCK" -AllowError
        $mode = if ($res.Output -match "WAKE_LOCK:\s*(\w+)") { $matches[1] } else { "default" }
        $snapshot.appops[$pkg] = $mode
    }

    $parentDir = Split-Path -Parent $BackupPath
    if ($parentDir) { New-Item -ItemType Directory -Force -Path $parentDir | Out-Null }
    $json = $snapshot | ConvertTo-Json -Depth 5
    [System.IO.File]::WriteAllText($BackupPath, $json, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "Backup saved successfully."
}

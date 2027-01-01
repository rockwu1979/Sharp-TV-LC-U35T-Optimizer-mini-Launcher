<#
.SYNOPSIS
    Sharp TV Optimizer 共用 ADB 工具函式庫
    提供：Android 6 遠端退出碼擷取、嚴格錯誤檢查、設定／定位／appops 讀寫驗證、
          冒號清單安全增刪、有線網路防呆驗證與原值備份（含疑似已修改偵測）。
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

function Test-LocationProvidersEqual {
    param([AllowNull()][string]$ExpectedCsv, [AllowNull()][string]$ActualCsv)
    $norm = {
        param([string]$s)
        if (-not $s -or $s.Trim() -eq "" -or $s.Trim() -eq "null") { return "" }
        $list = @($s.Trim().Split(',') | ForEach-Object { $_.Trim().ToLowerInvariant() } | Where-Object { $_ -ne "" } | Sort-Object -Unique)
        return ($list -join ',')
    }
    return (& $norm $ExpectedCsv) -eq (& $norm $ActualCsv)
}

function Test-IsWiredEthernetIp {
    param([string]$Eth0AddrOutput, [string]$TvIp)
    if (-not $Eth0AddrOutput -or -not $TvIp) { return $false }
    $isUp = ($Eth0AddrOutput -match '\bUP\b') -and ($Eth0AddrOutput -match 'state UP|LOWER_UP')
    $hasIp = $Eth0AddrOutput -match ("inet\s+" + [regex]::Escape($TvIp) + "/")
    return ($isUp -and $hasIp)
}

function Parse-AdbShellRcOutput {
    <#
    .SYNOPSIS
        解析在 Android 6 (ADB shell v1) 中以 `; echo __ADB_RC=$?` 附加的遠端真實退出碼，
        並將該標記行自輸出中剝除。
    #>
    param([AllowNull()][string]$RawText)
    if ($null -eq $RawText) {
        return [PSCustomObject]@{ RemoteExitCode = -1; CleanOutput = "" }
    }
    $lines = @($RawText -split "`r?`n")
    $rc = -1
    for ($i = $lines.Count - 1; $i -ge 0; $i--) {
        if ($lines[$i].Trim() -match '^__ADB_RC=(\d+)$') {
            $rc = [int]$matches[1]
            $before = if ($i -gt 0) { $lines[0..($i - 1)] } else { @() }
            $after  = if ($i -lt ($lines.Count - 1)) { $lines[($i + 1)..($lines.Count - 1)] } else { @() }
            $clean = ((@($before) + @($after)) -join "`n").Trim()
            return [PSCustomObject]@{ RemoteExitCode = $rc; CleanOutput = $clean }
        }
    }
    return [PSCustomObject]@{ RemoteExitCode = -1; CleanOutput = $RawText.Trim() }
}

function Test-BackupPreModifiedFields {
    <#
    .SYNOPSIS
        檢查備份快照中的設定是否已呈現典型優化或 Sharp Home 啟動後的痕跡（非原廠初始值）。
    #>
    param([hashtable]$SettingsMap)
    $suspects = @()
    if (-not $SettingsMap) { return $suspects }
    if ($SettingsMap["global/window_animation_scale"] -eq "0.5") { $suspects += "global/window_animation_scale=0.5" }
    if ($SettingsMap["global/transition_animation_scale"] -eq "0.5") { $suspects += "global/transition_animation_scale=0.5" }
    if ($SettingsMap["system/screen_off_timeout"] -eq "2147483647") { $suspects += "system/screen_off_timeout=2147483647" }
    if ($SettingsMap["secure/enabled_accessibility_services"] -and $SettingsMap["secure/enabled_accessibility_services"] -match "tw\.rock\.sharphome") {
        $suspects += "secure/enabled_accessibility_services(contains tw.rock.sharphome)"
    }
    if ($SettingsMap["secure/enabled_notification_listeners"] -and $SettingsMap["secure/enabled_notification_listeners"] -match "tw\.rock\.sharphome") {
        $suspects += "secure/enabled_notification_listeners(contains tw.rock.sharphome)"
    }
    return $suspects
}

function Test-ValidSettingKey {
    param([AllowNull()][string]$FullKey)
    if (-not $FullKey) { return $false }
    return ($FullKey -match '^(global|system|secure)/[a-zA-Z0-9_]+$')
}

function Test-ValidPackageName {
    param([AllowNull()][string]$PackageName)
    if (-not $PackageName) { return $false }
    return ($PackageName -match '^[a-zA-Z0-9_]+(\.[a-zA-Z0-9_]+)+$')
}

function Test-ValidAppOpMode {
    param([AllowNull()][string]$Mode)
    if (-not $Mode) { return $false }
    return ($Mode -match '^(allow|ignore|deny|default)$')
}

function Test-TargetDeviceCompatible {
    <#
    .SYNOPSIS
        檢查目標裝置是否為本專案驗證機型（Sharp LC-U35T，Android 6.0.1 / API 23）。
    #>
    param(
        [AllowNull()][string]$Model,
        [AllowNull()][string]$SdkInt
    )
    $m = if ($Model) { $Model.Trim() } else { "" }
    $s = if ($SdkInt) { $SdkInt.Trim() } else { "" }
    $reasons = @()
    if ($m -notmatch '(?i)LC-U35T') {
        $reasons += "型號不符（偵測為 '$m'，預期 'LC-U35T'）"
    }
    if ($s -ne "23") {
        $reasons += "Android API 不符（偵測為 API '$s'，預期 API 23 / Android 6.0.1）"
    }
    return [PSCustomObject]@{
        Compatible = ($reasons.Count -eq 0)
        Model      = $m
        SdkInt     = $s
        Reason     = ($reasons -join "；")
    }
}

function Assert-TargetDeviceCompatible {
    param(
        [string]$AdbPath,
        [string]$Dev,
        [switch]$Force
    )
    $model = (Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "getprop ro.product.model" -AllowError).Output.Trim()
    $sdk   = (Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "getprop ro.build.version.sdk" -AllowError).Output.Trim()
    $chk = Test-TargetDeviceCompatible -Model $model -SdkInt $sdk
    if (-not $chk.Compatible) {
        if ($Force) {
            Write-Warning "裝置相容性警告：$($chk.Reason)。已指定 -Force，繼續執行。"
        } else {
            throw "安全中止：$($chk.Reason)。本腳本針對 Sharp LC-U35T (Android 6.0.1 / API 23) 設計；若確認要套用於其他裝置，請加上 -Force 參數。"
        }
    } else {
        Write-Host "  [OK] Target device verified: model=$($chk.Model), API=$($chk.SdkInt)"
    }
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
    <#
    .SYNOPSIS
        在 Android 6.0.1（adb shell v1 不回傳遠端退出碼）上透過 `; echo __ADB_RC=$?`
        可靠取得真實遠端指令退出碼，並同步檢查 adb 本機退出碼與 Android 例外訊息。
    #>
    param(
        [string]$AdbPath,
        [string]$Dev,
        [string]$Cmd,
        [switch]$AllowError
    )
    $wrappedCmd = "$Cmd; echo __ADB_RC=`$?"
    $prevPref = $ErrorActionPreference
    try {
        $ErrorActionPreference = "Continue"
        $raw = & $AdbPath -s $Dev shell $wrappedCmd 2>&1
        $adbExit = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPref
    }
    $rawText = (($raw | ForEach-Object { $_.ToString() }) -join "`n").Trim()
    $parsed = Parse-AdbShellRcOutput -RawText $rawText
    $text = $parsed.CleanOutput
    $remoteExit = $parsed.RemoteExitCode

    $hasErr = ($adbExit -ne 0) -or ($remoteExit -ne 0) -or ($text -match "(?i)(SecurityException|Permission Denial|error:|device offline|device not found|not found)")
    if ($hasErr -and -not $AllowError) {
        throw "ADB 指令失敗 [$Cmd] (adbExit=$adbExit, remoteExit=$remoteExit): $text"
    }
    return [PSCustomObject]@{
        Success        = (-not $hasErr)
        ExitCode       = $adbExit
        RemoteExitCode = $remoteExit
        Output         = $text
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

function Set-LocationProvidersVerified {
    param(
        [string]$AdbPath,
        [string]$Dev,
        [AllowNull()][string]$TargetProvidersCsv
    )
    foreach ($locCmd in (Resolve-LocationCommands -TargetProvidersCsv $TargetProvidersCsv)) {
        Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd $locCmd | Out-Null
    }
    $actual = Get-TvSetting -AdbPath $AdbPath -Dev $Dev -Namespace "secure" -Key "location_providers_allowed"
    if (-not (Test-LocationProvidersEqual -ExpectedCsv $TargetProvidersCsv -ActualCsv $actual)) {
        throw "驗證失敗：預期 secure/location_providers_allowed='$TargetProvidersCsv'，但讀回 '$actual'"
    }
    $disp = if ($actual) { $actual } else { "(empty)" }
    Write-Host "  [OK] secure/location_providers_allowed = $disp (verified)"
}

function Set-AppOpVerified {
    param(
        [string]$AdbPath,
        [string]$Dev,
        [string]$Package,
        [string]$Op,
        [string]$Mode
    )
    Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "appops set $Package $Op $Mode" | Out-Null
    $getRes = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "appops get $Package $Op"
    $actualMode = if ($getRes.Output -match ("(?i)" + [regex]::Escape($Op) + ":\s*(\w+)")) {
        $matches[1].ToLowerInvariant()
    } elseif ($getRes.Output -match "(?i)No operations") {
        "default"
    } else {
        "unknown($($getRes.Output))"
    }
    $want = $Mode.ToLowerInvariant()
    $ok = ($actualMode -eq $want) -or ($want -eq "default" -and ($actualMode -eq "allow" -or $actualMode -eq "default")) -or ($want -eq "allow" -and ($actualMode -eq "allow" -or $actualMode -eq "default"))
    if (-not $ok) {
        throw "驗證失敗：appops $Package $Op 預期 '$want'，但讀回 '$actualMode'"
    }
    Write-Host "  [OK] appops $Package $Op = $actualMode (verified)"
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
    Write-Host "Backing up TV settings before any modification -> $BackupPath"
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

    $settingsMap = @{}
    $orderedSettings = [ordered]@{}
    foreach ($k in $keys) {
        $val = Get-TvSetting -AdbPath $AdbPath -Dev $Dev -Namespace $k.ns -Key $k.key
        $fullKey = "$($k.ns)/$($k.key)"
        $orderedSettings[$fullKey] = $val
        $settingsMap[$fullKey] = $val
    }
    $suspects = @(Test-BackupPreModifiedFields -SettingsMap $settingsMap)

    $snapshot = [ordered]@{
        backedUpAt           = (Get-Date).ToString("o")
        device               = $Dev
        suspectedPreModified = ($suspects.Count -gt 0)
        suspectedFields      = $suspects
        note                 = $(if ($suspects.Count -gt 0) { "非原廠值：建立備份時偵測到部分設定已被舊版腳本或 Sharp Home 修改，還原至出廠狀態請核對此檔或使用 99_restore_sharp_tv.ps1 -UseStockDefaults。" } else { "備份建立於乾淨未修改狀態。" })
        settings             = $orderedSettings
        appops               = [ordered]@{}
    }

    foreach ($pkg in @("com.android.printspooler", "com.android.dreams.basic", "com.google.android.marvin.talkback")) {
        $res = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "appops get $pkg WAKE_LOCK" -AllowError
        $mode = if ($res.Output -match "(?i)WAKE_LOCK:\s*(\w+)") { $matches[1].ToLowerInvariant() } else { "default" }
        $snapshot.appops[$pkg] = $mode
    }

    $parentDir = Split-Path -Parent $BackupPath
    if ($parentDir) { New-Item -ItemType Directory -Force -Path $parentDir | Out-Null }
    $json = $snapshot | ConvertTo-Json -Depth 5
    [System.IO.File]::WriteAllText($BackupPath, $json, (New-Object System.Text.UTF8Encoding($false)))
    if ($suspects.Count -gt 0) {
        Write-Warning "備份已存檔，但偵測到電視目前可能已套用過舊版優化或啟動過 Sharp Home（非原廠值）：$($suspects -join ', ')。請視需要手動核對 $BackupPath，或還原時加上 -UseStockDefaults。"
    } else {
        Write-Host "Backup saved cleanly (no pre-modification detected)."
    }
}

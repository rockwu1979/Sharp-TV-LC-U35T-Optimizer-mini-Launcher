<#
.SYNOPSIS
    Sharp TV LC-U35T 可重複執行記憶體對照量測腳本（原廠桌面 vs Sharp Home + Clean RAM 回彈測試）
.DESCRIPTION
    依據開源可重現基準測試方法，透過 ADB 自動量測：
      1. Stock Leanback（原廠桌面）與 Sharp Home 各 N 次（預設 3 次）冷開機對照。
      2. 每次冷開機後於 1、5、30 分鐘（可自訂 -SampleMinutes）執行 `cat /proc/meminfo`，
         統一以 `floor((MemFree + Buffers + Cached) / 1024)` MB（與 Sharp Home 演算法一致）
         計算可用記憶體並取中位數（Median）。
      3. Clean RAM 清理前、清理後、清理後 N 分鐘（預設 5 分鐘）三段採樣，驗證背景程式回彈幅度。
      4. 邊跑邊將每筆原始數據寫入 UTF-8 BOM CSV（可直接匯入 Google Sheets），
         最後自動產出可直接貼入 README 的 Markdown 中位數摘要對照表。

    安全性與可逆性：
      - 切換「原廠桌面組」時僅暫時從 enabled_accessibility_services 移除 HomeGuardService
        （不解除安裝 Sharp Home、不覆寫 backup_original_settings.json、保留其他無障礙服務）。
      - 全程以 try/finally 保護，即使中途異常或 Ctrl+C 中斷，仍會嘗試恢復原本的無障礙服務設定。
.EXAMPLE
    # 完整預設基準（各 3 輪 × 30 分鐘 + Clean RAM 5 分鐘回彈，約 3 小時 20 分）
    .\scripts\benchmark_ram.ps1 -TvIp 198.51.100.50
.EXAMPLE
    # 快速試跑驗證流程（各 1 輪 × 1 與 5 分鐘 + Clean RAM 1 分鐘回彈，約 15 分鐘）
    .\scripts\benchmark_ram.ps1 -TvIp 198.51.100.50 -Runs 1 -SampleMinutes 1,5 -CleanupHoldMinutes 1
#>
param(
    [string]$TvIp = "",
    [int]$Port = 5555,
    [string]$AdbPath = "adb",
    [ValidateRange(1, 20)]
    [int]$Runs = 3,
    [int[]]$SampleMinutes = @(1, 5, 30),
    [ValidateRange(1, 60)]
    [int]$CleanupHoldMinutes = 5,
    [string]$OutputDir = "",
    [switch]$SkipStock,
    [switch]$SkipSharpHome,
    [switch]$SkipCleanupTest,
    [switch]$Force,
    [switch]$LoadFunctionsOnly
)

$ErrorActionPreference = "Stop"

# ==============================================================================
# Pure Helper Functions (Unit-Testable without TV / ADB)
# ==============================================================================

function Parse-ProcMeminfoSnapshot {
    <#
    .SYNOPSIS
        解析 Android `/proc/meminfo` 文字內容，並以與 SharpHomeLogic.computeAvailableMemMb
        一致的公式計算可用記憶體：`floor((MemFree + Buffers + Cached) / 1024)` MB。
    #>
    param([AllowNull()][string]$RawMeminfo)
    if (-not $RawMeminfo -or $RawMeminfo.Trim() -eq "") {
        throw "Empty /proc/meminfo output"
    }

    $fields = @{}
    foreach ($line in ($RawMeminfo -split "`r?`n")) {
        if ($line -match '^\s*([A-Za-z0-9_()]+):\s*(\d+)\s*kB\s*$') {
            $fields[$matches[1]] = [long]$matches[2]
        }
    }

    foreach ($req in @("MemTotal", "MemFree", "Buffers", "Cached")) {
        if (-not $fields.ContainsKey($req)) {
            throw "Missing required /proc/meminfo field: $req"
        }
    }

    $memTotalKb  = $fields["MemTotal"]
    $memFreeKb   = $fields["MemFree"]
    $buffersKb   = $fields["Buffers"]
    $cachedKb    = $fields["Cached"]
    $activeKb    = if ($fields.ContainsKey("Active"))    { $fields["Active"] }    else { 0L }
    $swapTotalKb = if ($fields.ContainsKey("SwapTotal")) { $fields["SwapTotal"] } else { 0L }
    $swapFreeKb  = if ($fields.ContainsKey("SwapFree"))  { $fields["SwapFree"] }  else { 0L }
    $swapUsedKb  = [math]::Max(0L, $swapTotalKb - $swapFreeKb)

    $memTotalMb  = [int][math]::Floor($memTotalKb / 1024.0)
    $availableMb = [int][math]::Floor(($memFreeKb + $buffersKb + $cachedKb) / 1024.0)
    $usedMb      = [math]::Max(0, $memTotalMb - $availableMb)
    $swapUsedMb  = [int][math]::Floor($swapUsedKb / 1024.0)

    return [PSCustomObject]@{
        MemTotalKb  = $memTotalKb
        MemFreeKb   = $memFreeKb
        BuffersKb   = $buffersKb
        CachedKb    = $cachedKb
        ActiveKb    = $activeKb
        SwapTotalKb = $swapTotalKb
        SwapFreeKb  = $swapFreeKb
        MemTotalMb  = $memTotalMb
        AvailableMb = $availableMb
        UsedMb      = $usedMb
        SwapUsedMb  = $swapUsedMb
    }
}

function Get-NumericMedian {
    <#
    .SYNOPSIS
        計算數值陣列的中位數（奇數取中間值，偶數取中間兩值平均並四捨五入至小數第 1 位）。
    #>
    param([AllowNull()][double[]]$Values)
    if ($null -eq $Values -or $Values.Count -eq 0) {
        return $null
    }
    $sorted = @($Values | Sort-Object)
    $n = $sorted.Count
    if (($n % 2) -eq 1) {
        $med = [double]$sorted[[int][math]::Floor($n / 2)]
    } else {
        $med = ([double]$sorted[($n / 2) - 1] + [double]$sorted[$n / 2]) / 2.0
    }
    return [math]::Round($med, 1)
}

function Format-SignedDelta {
    param([AllowNull()]$Value)
    if ($null -eq $Value) { return "N/A" }
    $num = [math]::Round([double]$Value, 1)
    if ($num -gt 0) { return "+$num MB" }
    if ($num -lt 0) { return "$num MB" }
    return "0 MB"
}

function Format-BenchmarkMarkdownSummary {
    <#
    .SYNOPSIS
        將原始取樣紀錄整理成可直接貼進 README 的 Markdown 中位數摘要對照表。
    #>
    param(
        [AllowNull()][object[]]$Records,
        [int[]]$SampleMinutes = @(1, 5, 30),
        [int]$CleanupHoldMinutes = 5,
        [string]$DeviceLabel = "SHARP LC-U35T (Android 6.0.1 / API 23)",
        [int]$Runs = 3
    )

    $allRecs = @(if ($Records) { $Records })
    $sortedMins = @($SampleMinutes | Sort-Object -Unique)
    $sb = New-Object System.Text.StringBuilder

    [void]$sb.AppendLine("# Sharp TV LC-U35T RAM Benchmark Summary")
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("- **Device**: $DeviceLabel")
    [void]$sb.AppendLine("- **Cold Reboots per Group**: $Runs")
    [void]$sb.AppendLine("- **Available RAM Formula**: ``floor((MemFree + Buffers + Cached) / 1024)`` MB (matches Sharp Home & ``/proc/meminfo``)")
    [void]$sb.AppendLine("- **Generated At**: $((Get-Date).ToString('yyyy-MM-dd HH:mm:ss zzz'))")
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("## 1. Cold-Boot Available RAM Comparison (Median)")
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("| Time After Boot | Stock Leanback Median (Min-Max) | Sharp Home Median (Min-Max) | Delta (Sharp Home - Stock) |")
    [void]$sb.AppendLine("| :--- | :---: | :---: | :---: |")

    foreach ($m in $sortedMins) {
        $stage = "boot_${m}m"
        $stockVals = @($allRecs | Where-Object { $_.Group -eq "stock_leanback" -and $_.Stage -eq $stage } | ForEach-Object { [double]$_.AvailableMb })
        $sharpVals = @($allRecs | Where-Object { $_.Group -eq "sharp_home" -and $_.Stage -eq $stage } | ForEach-Object { [double]$_.AvailableMb })

        $stockMed = Get-NumericMedian -Values $stockVals
        $sharpMed = Get-NumericMedian -Values $sharpVals

        $stockCell = if ($null -ne $stockMed) {
            $sMin = ($stockVals | Measure-Object -Minimum).Minimum
            $sMax = ($stockVals | Measure-Object -Maximum).Maximum
            "**$stockMed MB** ($sMin-$sMax)"
        } else { "N/A" }

        $sharpCell = if ($null -ne $sharpMed) {
            $hMin = ($sharpVals | Measure-Object -Minimum).Minimum
            $hMax = ($sharpVals | Measure-Object -Maximum).Maximum
            "**$sharpMed MB** ($hMin-$hMax)"
        } else { "N/A" }

        $deltaCell = if ($null -ne $stockMed -and $null -ne $sharpMed) {
            "**$(Format-SignedDelta ($sharpMed - $stockMed))**"
        } else { "N/A" }

        [void]$sb.AppendLine("| +$m min | $stockCell | $sharpCell | $deltaCell |")
    }

    $cleanBeforeVals = @($allRecs | Where-Object { $_.Group -eq "clean_ram" -and $_.Stage -eq "before_clean" } | ForEach-Object { [double]$_.AvailableMb })
    $cleanAfterVals  = @($allRecs | Where-Object { $_.Group -eq "clean_ram" -and $_.Stage -eq "after_clean" } | ForEach-Object { [double]$_.AvailableMb })
    $cleanHoldStage  = "after_${CleanupHoldMinutes}m"
    $cleanHoldVals   = @($allRecs | Where-Object { $_.Group -eq "clean_ram" -and $_.Stage -eq $cleanHoldStage } | ForEach-Object { [double]$_.AvailableMb })

    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("## 2. Clean RAM Release & Rebound Check ($CleanupHoldMinutes min Hold)")
    [void]$sb.AppendLine("")
    if ($cleanBeforeVals.Count -gt 0 -or $cleanAfterVals.Count -gt 0 -or $cleanHoldVals.Count -gt 0) {
        $bMed = Get-NumericMedian -Values $cleanBeforeVals
        $aMed = Get-NumericMedian -Values $cleanAfterVals
        $hMed = Get-NumericMedian -Values $cleanHoldVals

        $gainNow  = if ($null -ne $bMed -and $null -ne $aMed) { Format-SignedDelta ($aMed - $bMed) } else { "N/A" }
        $rebound  = if ($null -ne $aMed -and $null -ne $hMed) { Format-SignedDelta ($hMed - $aMed) } else { "N/A" }
        $netGain  = if ($null -ne $bMed -and $null -ne $hMed) { Format-SignedDelta ($hMed - $bMed) } else { "N/A" }

        [void]$sb.AppendLine("| Checkpoint | Available RAM (Median) | Change vs Previous | Net vs Before Clean |")
        [void]$sb.AppendLine("| :--- | :---: | :---: | :---: |")
        [void]$sb.AppendLine("| Before Clean RAM | $(if ($null -ne $bMed) { "**$bMed MB**" } else { "N/A" }) | - | - |")
        [void]$sb.AppendLine("| Immediately After Clean RAM | $(if ($null -ne $aMed) { "**$aMed MB**" } else { "N/A" }) | $gainNow | $gainNow |")
        [void]$sb.AppendLine("| +$CleanupHoldMinutes min After Clean RAM | $(if ($null -ne $hMed) { "**$hMed MB**" } else { "N/A" }) | $rebound | **$netGain** |")
    } else {
        [void]$sb.AppendLine("_Clean RAM rebound check was skipped or produced no records._")
    }

    return $sb.ToString().TrimEnd()
}

if ($LoadFunctionsOnly) {
    return
}

# ==============================================================================
# Live TV Benchmark Execution
# ==============================================================================

if (-not $TvIp -or $TvIp.Trim() -eq "") {
    throw "請指定電視 IP 位址，例如：.\scripts\benchmark_ram.ps1 -TvIp 198.51.100.50"
}
if ($SkipStock -and $SkipSharpHome -and $SkipCleanupTest) {
    throw "不能同時略過所有測試組（-SkipStock、-SkipSharpHome、-SkipCleanupTest）。"
}

. (Join-Path $PSScriptRoot "lib\adb_common.ps1")

$dev = "${TvIp}:${Port}"
$guardService = "tw.rock.sharphome/tw.rock.sharphome.HomeGuardService"
$sortedMinutes = @($SampleMinutes | Where-Object { $_ -gt 0 } | Sort-Object -Unique)
if ($sortedMinutes.Count -eq 0) {
    throw "-SampleMinutes 必須至少包含一個大於 0 的分鐘數。"
}

if (-not $OutputDir -or $OutputDir.Trim() -eq "") {
    $OutputDir = Join-Path (Split-Path -Parent $PSScriptRoot) "benchmark_results"
}
New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null

$runStamp = (Get-Date).ToString("yyyyMMdd_HHmmss")
$csvPath  = Join-Path $OutputDir "ram_benchmark_raw_${runStamp}.csv"
$mdPath   = Join-Path $OutputDir "ram_benchmark_summary_${runStamp}.md"

# Initialize CSV with UTF-8 BOM for direct Google Sheets / Excel import
$csvHeader = "Timestamp,Group,Run,Stage,MinutesSinceBoot,AvailableMb,UsedMb,MemTotalMb,MemFreeKb,BuffersKb,CachedKb,SwapUsedMb,ProcessCount,ForegroundWindow"
[System.IO.File]::WriteAllText($csvPath, $csvHeader + "`r`n", (New-Object System.Text.UTF8Encoding($true)))

$script:AllRecords = New-Object System.Collections.ArrayList

function Escape-CsvField {
    param([AllowNull()][string]$Value)
    if ($null -eq $Value) { return "" }
    if ($Value -match '[",\r\n]') {
        return '"' + $Value.Replace('"', '""') + '"'
    }
    return $Value
}

function Get-ForegroundWindowSummary {
    param([string]$AdbPath, [string]$Dev)
    $res = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "dumpsys window windows | grep -E 'mCurrentFocus|mFocusedApp'" -AllowError
    if (-not $res.Output) { return "unknown" }
    $lines = @($res.Output -split "`r?`n" | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne "" })
    if ($lines.Count -eq 0) { return "unknown" }
    $first = $lines[0]
    if ($first -match 'mCurrentFocus=Window\{[^\}]+\s+([^\s\}]+)\}') {
        return $matches[1]
    }
    return $first
}

function Get-ProcessCount {
    param([string]$AdbPath, [string]$Dev)
    $res = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "ps | wc -l" -AllowError
    $n = 0
    if ([int]::TryParse($res.Output.Trim(), [ref]$n)) {
        return [math]::Max(0, $n - 1)
    }
    return -1
}

function Ensure-AdbConnected {
    param([string]$AdbPath, [string]$Dev)
    $prevPref = $ErrorActionPreference
    try {
        $ErrorActionPreference = "Continue"
        $state = ((& $AdbPath -s $Dev get-state 2>&1) | ForEach-Object { $_.ToString() }) -join " "
    } finally {
        $ErrorActionPreference = $prevPref
    }
    if ($state.Trim() -ne "device") {
        Write-Host "  [Reconnect] ADB state was '$($state.Trim())', reconnecting $Dev ..."
        Connect-SharpTv -AdbPath $AdbPath -Dev $Dev
    }
}

function Take-RamSample {
    param(
        [string]$AdbPath,
        [string]$Dev,
        [string]$Group,
        [int]$Run,
        [string]$Stage,
        [double]$MinutesSinceBoot
    )
    Ensure-AdbConnected -AdbPath $AdbPath -Dev $Dev
    $memRes = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "cat /proc/meminfo"
    $snap = Parse-ProcMeminfoSnapshot -RawMeminfo $memRes.Output
    $fg = Get-ForegroundWindowSummary -AdbPath $AdbPath -Dev $Dev
    $procCnt = Get-ProcessCount -AdbPath $AdbPath -Dev $Dev
    $ts = (Get-Date).ToString("yyyy-MM-dd HH:mm:ss")
    $minRounded = [math]::Round($MinutesSinceBoot, 2)

    $rec = [PSCustomObject]@{
        Timestamp        = $ts
        Group            = $Group
        Run              = $Run
        Stage            = $Stage
        MinutesSinceBoot = $minRounded
        AvailableMb      = $snap.AvailableMb
        UsedMb           = $snap.UsedMb
        MemTotalMb       = $snap.MemTotalMb
        MemFreeKb        = $snap.MemFreeKb
        BuffersKb        = $snap.BuffersKb
        CachedKb         = $snap.CachedKb
        SwapUsedMb       = $snap.SwapUsedMb
        ProcessCount     = $procCnt
        ForegroundWindow = $fg
    }
    [void]$script:AllRecords.Add($rec)

    $row = @(
        (Escape-CsvField $rec.Timestamp),
        (Escape-CsvField $rec.Group),
        $rec.Run,
        (Escape-CsvField $rec.Stage),
        $rec.MinutesSinceBoot,
        $rec.AvailableMb,
        $rec.UsedMb,
        $rec.MemTotalMb,
        $rec.MemFreeKb,
        $rec.BuffersKb,
        $rec.CachedKb,
        $rec.SwapUsedMb,
        $rec.ProcessCount,
        (Escape-CsvField $rec.ForegroundWindow)
    ) -join ","

    [System.IO.File]::AppendAllText($csvPath, $row + "`r`n", (New-Object System.Text.UTF8Encoding($false)))
    Write-Host ("  [{0}] {1} run={2} stage={3} -> Available={4} MB (Used={5}/{6} MB, Swap={7} MB, Procs={8}, FG={9})" -f `
        $ts, $Group, $Run, $Stage, $snap.AvailableMb, $snap.UsedMb, $snap.MemTotalMb, $snap.SwapUsedMb, $procCnt, $fg)
    return $rec
}

function Wait-UntilTimestamp {
    param([datetime]$TargetTime, [string]$Label)
    while ($true) {
        $rem = ($TargetTime - (Get-Date)).TotalSeconds
        if ($rem -le 0) { break }
        $sleepSec = [math]::Min(15, [math]::Ceiling($rem))
        $remMin = [math]::Floor($rem / 60)
        $remSec = [int]([math]::Floor($rem) % 60)
        Write-Host ("    ... waiting for {0} ({1}m {2:D2}s remaining)" -f $Label, $remMin, $remSec)
        Start-Sleep -Seconds $sleepSec
    }
}

function Invoke-ColdRebootAndWaitReady {
    param(
        [string]$AdbPath,
        [string]$Dev,
        [int]$TimeoutSeconds = 210
    )
    Write-Host "  Rebooting TV ($Dev) ..."
    $prevPref = $ErrorActionPreference
    try {
        $ErrorActionPreference = "Continue"
        & $AdbPath -s $Dev reboot 2>&1 | Out-Null
    } finally {
        $ErrorActionPreference = $prevPref
    }
    Start-Sleep -Seconds 15

    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        $prevPref = $ErrorActionPreference
        try {
            $ErrorActionPreference = "Continue"
            & $AdbPath connect $Dev 2>&1 | Out-Null
            $state = ((& $AdbPath -s $Dev get-state 2>&1) | ForEach-Object { $_.ToString() }) -join " "
        } finally {
            $ErrorActionPreference = $prevPref
        }
        if ($state.Trim() -eq "device") {
            $bootRes = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $Dev -Cmd "getprop sys.boot_completed" -AllowError
            if ($bootRes.Success -and $bootRes.Output.Trim() -eq "1") {
                $readyAt = Get-Date
                Write-Host ("  [OK] Cold boot completed at {0}" -f $readyAt.ToString("HH:mm:ss"))
                return $readyAt
            }
        }
        Start-Sleep -Seconds 4
    }
    throw "冷開機逾時（超過 $TimeoutSeconds 秒仍無法重連並確認 sys.boot_completed=1）：$Dev"
}

function Set-GuardServiceState {
    param(
        [string]$AdbPath,
        [string]$Dev,
        [bool]$EnableGuard,
        [AllowNull()][string]$BaseA11yList,
        [AllowNull()][string]$OrigA11yEnabled
    )
    if ($EnableGuard) {
        $targetList = Test-ColonListAdd -CurrentValue $BaseA11yList -Entry $guardService
        Set-TvSettingVerified -AdbPath $AdbPath -Dev $Dev -Namespace "secure" -Key "enabled_accessibility_services" -Value $targetList
        Set-TvSettingVerified -AdbPath $AdbPath -Dev $Dev -Namespace "secure" -Key "accessibility_enabled" -Value "1"
    } else {
        $targetList = Test-ColonListRemove -CurrentValue $BaseA11yList -Entry $guardService
        Set-TvSettingVerified -AdbPath $AdbPath -Dev $Dev -Namespace "secure" -Key "enabled_accessibility_services" -Value $targetList
        if ($targetList -eq "") {
            Set-TvSettingVerified -AdbPath $AdbPath -Dev $Dev -Namespace "secure" -Key "accessibility_enabled" -Value "0"
        } elseif ($OrigA11yEnabled) {
            Set-TvSettingVerified -AdbPath $AdbPath -Dev $Dev -Namespace "secure" -Key "accessibility_enabled" -Value $OrigA11yEnabled
        }
    }
}

# ==============================================================================
# Main Benchmark Orchestration
# ==============================================================================

Write-Host "================================================================="
Write-Host "  Sharp TV LC-U35T Cold-Boot RAM Benchmark"
Write-Host "================================================================="
Write-Host "Target Device       : $dev"
Write-Host "Runs per Group      : $Runs"
Write-Host "Sample Checkpoints  : $($sortedMinutes -join ', ') min after boot"
Write-Host "Clean RAM Hold      : $CleanupHoldMinutes min"
Write-Host "CSV Output          : $csvPath"
Write-Host "Markdown Output     : $mdPath"
Write-Host ""

Connect-SharpTv -AdbPath $AdbPath -Dev $dev
Assert-TargetDeviceCompatible -AdbPath $AdbPath -Dev $dev -Force:$Force

$tvModel = (Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "getprop ro.product.model" -AllowError).Output.Trim()
$tvSdk   = (Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "getprop ro.build.version.sdk" -AllowError).Output.Trim()
$deviceLabel = "$tvModel (Android API $tvSdk)"

# Capture original accessibility state so we ALWAYS restore it in finally{}
$origA11yList    = Get-TvSetting -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_accessibility_services"
$origA11yEnabled = Get-TvSetting -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "accessibility_enabled"
Write-Host "Saved pre-benchmark accessibility state (will be restored automatically on exit)."

try {
    # ------------------------------------------------------------------
    # Group 1: Stock Leanback Launcher
    # ------------------------------------------------------------------
    if (-not $SkipStock) {
        Write-Host "`n================================================================="
        Write-Host "  Group 1/2: Stock Leanback Launcher ($Runs cold reboots)"
        Write-Host "================================================================="
        Set-GuardServiceState -AdbPath $AdbPath -Dev $dev -EnableGuard:$false -BaseA11yList $origA11yList -OrigA11yEnabled $origA11yEnabled

        for ($r = 1; $r -le $Runs; $r++) {
            Write-Host "`n--- [Stock Leanback] Cold Boot Run $r / $Runs ---"
            $bootAt = Invoke-ColdRebootAndWaitReady -AdbPath $AdbPath -Dev $dev
            Start-Sleep -Seconds 6

            # Ensure Stock Leanback Launcher is in foreground for fair home-to-home comparison
            $fgInit = Get-ForegroundWindowSummary -AdbPath $AdbPath -Dev $dev
            if ($fgInit -notmatch "leanbacklauncher") {
                Write-Host "  Initial boot focus is '$fgInit' -> switching to Stock Leanback Home for fair comparison..."
                $launchRes = Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "am start -a android.intent.action.MAIN -c android.intent.category.HOME com.google.android.leanbacklauncher" -AllowError
                if (-not $launchRes.Success) {
                    Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "input keyevent 3" -AllowError | Out-Null
                }
            }

            foreach ($m in $sortedMinutes) {
                Wait-UntilTimestamp -TargetTime ($bootAt.AddMinutes($m)) -Label "Stock Run $r +${m}m"
                $elapsed = ((Get-Date) - $bootAt).TotalMinutes
                Take-RamSample -AdbPath $AdbPath -Dev $dev -Group "stock_leanback" -Run $r -Stage "boot_${m}m" -MinutesSinceBoot $elapsed | Out-Null
            }
        }
    }

    # ------------------------------------------------------------------
    # Group 2: Sharp Home Launcher
    # ------------------------------------------------------------------
    $lastSharpBootAt = $null
    if (-not $SkipSharpHome) {
        Write-Host "`n================================================================="
        Write-Host "  Group 2/2: Sharp Home Launcher ($Runs cold reboots)"
        Write-Host "================================================================="
        Set-GuardServiceState -AdbPath $AdbPath -Dev $dev -EnableGuard:$true -BaseA11yList $origA11yList -OrigA11yEnabled $origA11yEnabled

        for ($r = 1; $r -le $Runs; $r++) {
            Write-Host "`n--- [Sharp Home] Cold Boot Run $r / $Runs ---"
            $bootAt = Invoke-ColdRebootAndWaitReady -AdbPath $AdbPath -Dev $dev
            $lastSharpBootAt = $bootAt
            Start-Sleep -Seconds 8

            # Verify BootReceiver launched Sharp Home; report truthfully
            $fgInit = Get-ForegroundWindowSummary -AdbPath $AdbPath -Dev $dev
            Write-Host "  Post-boot foreground window (natural BootReceiver): $fgInit"

            foreach ($m in $sortedMinutes) {
                Wait-UntilTimestamp -TargetTime ($bootAt.AddMinutes($m)) -Label "Sharp Home Run $r +${m}m"
                $elapsed = ((Get-Date) - $bootAt).TotalMinutes
                Take-RamSample -AdbPath $AdbPath -Dev $dev -Group "sharp_home" -Run $r -Stage "boot_${m}m" -MinutesSinceBoot $elapsed | Out-Null
            }
        }
    }

    # ------------------------------------------------------------------
    # Group 3: Clean RAM Release & Rebound Check
    # ------------------------------------------------------------------
    if (-not $SkipCleanupTest) {
        Write-Host "`n================================================================="
        Write-Host "  Bonus Check: Sharp Home Clean RAM Release & +${CleanupHoldMinutes}m Rebound"
        Write-Host "================================================================="
        Ensure-AdbConnected -AdbPath $AdbPath -Dev $dev
        Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "input keyevent 224" -AllowError | Out-Null
        Start-Sleep -Seconds 2
        $fgNow = Get-ForegroundWindowSummary -AdbPath $AdbPath -Dev $dev
        if ($fgNow -notmatch "tw\.rock\.sharphome") {
            Write-Host "  Foreground is '$fgNow' -> launching Sharp Home and stabilizing 10s..."
            Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "am start -n tw.rock.sharphome/.MainActivity" | Out-Null
            Start-Sleep -Seconds 10
        }

        $elapsedBase = if ($lastSharpBootAt) { ((Get-Date) - $lastSharpBootAt).TotalMinutes } else { 0.0 }
        Take-RamSample -AdbPath $AdbPath -Dev $dev -Group "clean_ram" -Run 1 -Stage "before_clean" -MinutesSinceBoot $elapsedBase | Out-Null

        Write-Host "  Triggering Sharp Home Clean RAM via D-pad (BACK -> LEFT -> OK)..."
        Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "input keyevent 4" | Out-Null
        Start-Sleep -Milliseconds 1500
        Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "input keyevent 21" | Out-Null
        Start-Sleep -Milliseconds 800
        Invoke-AdbShellChecked -AdbPath $AdbPath -Dev $dev -Cmd "input keyevent 23" | Out-Null
        Start-Sleep -Seconds 4

        $afterCleanTime = Get-Date
        $elapsedAfter = if ($lastSharpBootAt) { ($afterCleanTime - $lastSharpBootAt).TotalMinutes } else { 0.1 }
        Take-RamSample -AdbPath $AdbPath -Dev $dev -Group "clean_ram" -Run 1 -Stage "after_clean" -MinutesSinceBoot $elapsedAfter | Out-Null

        Wait-UntilTimestamp -TargetTime ($afterCleanTime.AddMinutes($CleanupHoldMinutes)) -Label "Clean RAM +${CleanupHoldMinutes}m rebound check"
        $elapsedHold = if ($lastSharpBootAt) { ((Get-Date) - $lastSharpBootAt).TotalMinutes } else { [double]$CleanupHoldMinutes }
        Take-RamSample -AdbPath $AdbPath -Dev $dev -Group "clean_ram" -Run 1 -Stage "after_${CleanupHoldMinutes}m" -MinutesSinceBoot $elapsedHold | Out-Null
    }
} finally {
    Write-Host "`nRestoring pre-benchmark accessibility service state..."
    try {
        Connect-SharpTv -AdbPath $AdbPath -Dev $dev
        Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "enabled_accessibility_services" -Value $origA11yList
        Set-TvSettingVerified -AdbPath $AdbPath -Dev $dev -Namespace "secure" -Key "accessibility_enabled" -Value $origA11yEnabled
        Write-Host "  [OK] Original accessibility state restored."
    } catch {
        Write-Warning "無法自動恢復無障礙服務設定（請確認電視連線後再檢查）：$($_.Exception.Message)"
    }
}

# ==============================================================================
# Generate Markdown Summary Report
# ==============================================================================
$mdContent = Format-BenchmarkMarkdownSummary `
    -Records @($script:AllRecords) `
    -SampleMinutes $sortedMinutes `
    -CleanupHoldMinutes $CleanupHoldMinutes `
    -DeviceLabel $deviceLabel `
    -Runs $Runs

[System.IO.File]::WriteAllText($mdPath, $mdContent + "`r`n", (New-Object System.Text.UTF8Encoding($false)))

Write-Host "`n================================================================="
Write-Host "  BENCHMARK COMPLETE"
Write-Host "================================================================="
Write-Host $mdContent
Write-Host ""
Write-Host "Raw CSV (ready for Google Sheets import): $csvPath"
Write-Host "Markdown Summary (ready for README)     : $mdPath"

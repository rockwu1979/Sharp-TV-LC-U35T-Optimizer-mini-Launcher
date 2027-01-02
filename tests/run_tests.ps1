<#
.SYNOPSIS
    Sharp TV Optimizer & Sharp Home 自動化測試套件
.DESCRIPTION
    不需連接電視、不需 Android Studio，即可驗證：
      1. 所有 PowerShell 腳本的 AST 語法正確性
      2. scripts/lib/adb_common.ps1 核心安全函式與腳本安全合約測試
      3. SharpHomeLogic.java 純 Java 單元測試
      4. 開源倉庫金鑰、Token／私鑰與非範例程式碼硬編碼內網 IP 掃描
      5. Android 6 Mock ADB 端對端整合測試（初始 -> 安裝 -> 02 -> 重複 02 -> 03 -> 99 還原比對，以及 Wi-Fi 防呆與遠端非 0 失敗案例）
.EXAMPLE
    .\tests\run_tests.ps1
#>
param(
    [string]$JdkHome = ""
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent $PSScriptRoot
$script:Passed = 0
$script:Failed = 0

function Assert-True {
    param([string]$Name, [bool]$Condition, [string]$Detail = "")
    if ($Condition) {
        $script:Passed++
        Write-Host "  [PASS] $Name" -ForegroundColor Green
    } else {
        $script:Failed++
        Write-Host "  [FAIL] $Name $Detail" -ForegroundColor Red
    }
}

Write-Host "============================================================"
Write-Host "  Sharp TV Optimizer & Sharp Home - Automated Test Suite"
Write-Host "============================================================"

# ------------------------------------------------------------------
# Suite 1: PowerShell AST Syntax Validation
# ------------------------------------------------------------------
Write-Host "`n[1/5] PowerShell AST Syntax Checks"
$psFiles = @(Get-ChildItem -Path $repoRoot -Recurse -Filter "*.ps1")
foreach ($f in $psFiles) {
    $tokens = $null
    $errors = $null
    [System.Management.Automation.Language.Parser]::ParseFile($f.FullName, [ref]$tokens, [ref]$errors) | Out-Null
    $rel = $f.FullName.Substring($repoRoot.Length + 1)
    $errMsg = if ($errors.Count -gt 0) { ($errors | ForEach-Object { $_.Message }) -join "; " } else { "" }
    Assert-True "Syntax valid: $rel" ($errors.Count -eq 0) $errMsg
}

# ------------------------------------------------------------------
# Suite 2: adb_common.ps1 Unit Tests & Script Contracts
# ------------------------------------------------------------------
Write-Host "`n[2/5] PowerShell Helper Unit Tests & Script Contracts"
. (Join-Path $repoRoot "scripts\lib\adb_common.ps1")

$svcA = "com.example.other/.OtherAccessibilityService"
$svcSelf = "tw.rock.sharphome/tw.rock.sharphome.HomeGuardService"

# Test-ColonListAdd
Assert-True "ColonListAdd on null" ((Test-ColonListAdd -CurrentValue $null -Entry $svcSelf) -eq $svcSelf)
Assert-True "ColonListAdd on 'null' string" ((Test-ColonListAdd -CurrentValue "null" -Entry $svcSelf) -eq $svcSelf)
Assert-True "ColonListAdd preserves other service" ((Test-ColonListAdd -CurrentValue $svcA -Entry $svcSelf) -eq "$svcA`:$svcSelf")
Assert-True "ColonListAdd is idempotent" ((Test-ColonListAdd -CurrentValue "$svcA`:$svcSelf" -Entry $svcSelf) -eq "$svcA`:$svcSelf")

# Test-ColonListRemove
Assert-True "ColonListRemove keeps other service" ((Test-ColonListRemove -CurrentValue "$svcA`:$svcSelf" -Entry $svcSelf) -eq $svcA)
Assert-True "ColonListRemove returns empty when last entry removed" ((Test-ColonListRemove -CurrentValue $svcSelf -Entry $svcSelf) -eq "")
Assert-True "ColonListRemove handles null safely" ((Test-ColonListRemove -CurrentValue "null" -Entry $svcSelf) -eq "")

# Test-IsWiredEthernetIp (-DisableWifi safety guard)
$eth0UpMatch = @"
2: eth0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc pfifo_fast state UP qlen 1000
    link/ether aa:bb:cc:dd:ee:ff brd ff:ff:ff:ff:ff:ff
    inet 192.168.1.50/24 brd 192.168.1.255 scope global eth0
"@
$eth0Down = @"
2: eth0: <NO-CARRIER,BROADCAST,MULTICAST,UP> mtu 1500 qdisc pfifo_fast state DOWN qlen 1000
    link/ether aa:bb:cc:dd:ee:ff brd ff:ff:ff:ff:ff:ff
"@
Assert-True "Wired eth0 UP + matching IP -> allowed" (Test-IsWiredEthernetIp -Eth0AddrOutput $eth0UpMatch -TvIp "192.168.1.50")
Assert-True "Wi-Fi IP not on eth0 -> blocked" (-not (Test-IsWiredEthernetIp -Eth0AddrOutput $eth0UpMatch -TvIp "192.168.1.99"))
Assert-True "Prefix collision 192.168.1.5 vs .50 -> blocked" (-not (Test-IsWiredEthernetIp -Eth0AddrOutput $eth0UpMatch -TvIp "192.168.1.5"))
Assert-True "eth0 DOWN -> blocked" (-not (Test-IsWiredEthernetIp -Eth0AddrOutput $eth0Down -TvIp "192.168.1.50"))
Assert-True "Empty eth0 output -> blocked" (-not (Test-IsWiredEthernetIp -Eth0AddrOutput "" -TvIp "192.168.1.50"))

# Resolve-LocationCommands & Test-LocationProvidersEqual
$locEmpty = @(Resolve-LocationCommands -TargetProvidersCsv "")
Assert-True "Location empty produces only -gps and -network" (($locEmpty.Count -eq 2) -and ($locEmpty[0] -match '-gps$') -and ($locEmpty[1] -match '-network$'))
$locGpsNet = @(Resolve-LocationCommands -TargetProvidersCsv "gps,network")
Assert-True "Location gps,network adds +gps and +network" (($locGpsNet.Count -eq 4) -and ($locGpsNet[2] -match '\+gps$') -and ($locGpsNet[3] -match '\+network$'))
$locReject = @(Resolve-LocationCommands -TargetProvidersCsv "gps;rm -rf /")
Assert-True "Location ignores shell injection tokens" ($locReject.Count -eq 2)
Assert-True "LocationProvidersEqual treats null and empty equal" (Test-LocationProvidersEqual -ExpectedCsv $null -ActualCsv "")
Assert-True "LocationProvidersEqual ignores provider order" (Test-LocationProvidersEqual -ExpectedCsv "gps,network" -ActualCsv "network, gps")
Assert-True "LocationProvidersEqual detects mismatch" (-not (Test-LocationProvidersEqual -ExpectedCsv "gps,network" -ActualCsv "gps"))

# Parse-AdbShellRcOutput (Android 6 remote exit code extraction)
$rcOk = Parse-AdbShellRcOutput -RawText "line1`nline2`n__ADB_RC=0"
Assert-True "Parse-AdbShellRcOutput extracts exit=0 and strips marker" (($rcOk.RemoteExitCode -eq 0) -and ($rcOk.CleanOutput -eq "line1`nline2"))
$rcFail = Parse-AdbShellRcOutput -RawText "Error: invalid arg`n__ADB_RC=1"
Assert-True "Parse-AdbShellRcOutput extracts non-zero exit=1" (($rcFail.RemoteExitCode -eq 1) -and ($rcFail.CleanOutput -eq "Error: invalid arg"))
$rcMissing = Parse-AdbShellRcOutput -RawText "output without marker"
Assert-True "Parse-AdbShellRcOutput returns -1 if marker missing" ($rcMissing.RemoteExitCode -eq -1)

# Test-BackupPreModifiedFields
$cleanSettings = @{
    "global/window_animation_scale" = "1.0"
    "system/screen_off_timeout" = "1200000"
    "secure/enabled_accessibility_services" = $null
}
$dirtySettings = @{
    "global/window_animation_scale" = "0.5"
    "system/screen_off_timeout" = "2147483647"
    "secure/enabled_accessibility_services" = "tw.rock.sharphome/tw.rock.sharphome.HomeGuardService"
}
Assert-True "BackupPreModifiedFields clean snapshot -> 0 suspects" ((@(Test-BackupPreModifiedFields -SettingsMap $cleanSettings)).Count -eq 0)
Assert-True "BackupPreModifiedFields dirty snapshot -> flags suspects" ((@(Test-BackupPreModifiedFields -SettingsMap $dirtySettings)).Count -ge 3)

# Device compatibility & Backup JSON allowlist validators (v1.8.1)
Assert-True "TargetDeviceCompatible accepts LC-U35T API 23" (Test-TargetDeviceCompatible -Model "LC-U35T" -SdkInt "23").Compatible
Assert-True "TargetDeviceCompatible rejects wrong model" (-not (Test-TargetDeviceCompatible -Model "Pixel 8" -SdkInt "23").Compatible)
Assert-True "TargetDeviceCompatible rejects wrong API level" (-not (Test-TargetDeviceCompatible -Model "LC-U35T" -SdkInt "34").Compatible)
Assert-True "ValidSettingKey accepts valid key" (Test-ValidSettingKey -FullKey "global/wifi_on")
Assert-True "ValidSettingKey rejects injection" (-not (Test-ValidSettingKey -FullKey "global/wifi_on;id"))
Assert-True "ValidSettingKey rejects unknown namespace" (-not (Test-ValidSettingKey -FullKey "evil/wifi_on"))
Assert-True "ValidPackageName accepts valid pkg" (Test-ValidPackageName -PackageName "tw.rock.sharphome")
Assert-True "ValidPackageName rejects injection" (-not (Test-ValidPackageName -PackageName "com.evil;rm -rf /"))
Assert-True "ValidAppOpMode accepts valid modes" ((Test-ValidAppOpMode "allow") -and (Test-ValidAppOpMode "ignore") -and (Test-ValidAppOpMode "default"))
Assert-True "ValidAppOpMode rejects injection" (-not (Test-ValidAppOpMode "allow;id"))

# Script Safety Contracts
$buildScript = Get-Content (Join-Path $repoRoot "launcher\build_and_install.ps1") -Raw
$idxBackup = $buildScript.IndexOf("Save-TvSettingsBackupIfMissing")
$idxStart  = $buildScript.IndexOf("am start -n tw.rock.sharphome/.MainActivity")
Assert-True "build_and_install.ps1 backs up settings BEFORE launching Sharp Home" (($idxBackup -gt 0) -and ($idxStart -gt $idxBackup))

$restoreScript = Get-Content (Join-Path $repoRoot "scripts\99_restore_sharp_tv.ps1") -Raw
Assert-True "99_restore_sharp_tv.ps1 fallback includes screen_off_timeout" ($restoreScript -match 'key\s*=\s*"screen_off_timeout"')

# benchmark_ram.ps1 Pure Helper Unit Tests
. (Join-Path $repoRoot "scripts\benchmark_ram.ps1") -LoadFunctionsOnly

$sampleMeminfo = @"
MemTotal:        1375232 kB
MemFree:          102400 kB
Buffers:           20480 kB
Cached:           512000 kB
SwapCached:            0 kB
Active:           400000 kB
SwapTotal:        524288 kB
SwapFree:         421888 kB
"@
$parsedMem = Parse-ProcMeminfoSnapshot -RawMeminfo $sampleMeminfo
Assert-True "Parse-ProcMeminfoSnapshot computes AvailableMb = floor((MemFree+Buffers+Cached)/1024)" (
    ($parsedMem.AvailableMb -eq 620) -and ($parsedMem.MemTotalMb -eq 1343) -and ($parsedMem.SwapUsedMb -eq 100)
)
$memParseThrew = $false
try { Parse-ProcMeminfoSnapshot -RawMeminfo "MemTotal: 1000 kB" | Out-Null } catch { $memParseThrew = $true }
Assert-True "Parse-ProcMeminfoSnapshot rejects incomplete /proc/meminfo" $memParseThrew

Assert-True "Get-NumericMedian odd array (500, 620, 580 -> 580)" ((Get-NumericMedian -Values @(500, 620, 580)) -eq 580)
Assert-True "Get-NumericMedian even array (500, 540, 600, 620 -> 570)" ((Get-NumericMedian -Values @(500, 540, 600, 620)) -eq 570)
Assert-True "Get-NumericMedian empty array -> null" ($null -eq (Get-NumericMedian -Values @()))

$mockBenchRecords = @(
    [PSCustomObject]@{ Group = "stock_leanback"; Stage = "boot_1m"; AvailableMb = 480 },
    [PSCustomObject]@{ Group = "stock_leanback"; Stage = "boot_1m"; AvailableMb = 500 },
    [PSCustomObject]@{ Group = "stock_leanback"; Stage = "boot_1m"; AvailableMb = 490 },
    [PSCustomObject]@{ Group = "sharp_home";     Stage = "boot_1m"; AvailableMb = 620 },
    [PSCustomObject]@{ Group = "sharp_home";     Stage = "boot_1m"; AvailableMb = 650 },
    [PSCustomObject]@{ Group = "sharp_home";     Stage = "boot_1m"; AvailableMb = 640 },
    [PSCustomObject]@{ Group = "clean_ram";      Stage = "before_clean"; AvailableMb = 510 },
    [PSCustomObject]@{ Group = "clean_ram";      Stage = "after_clean";  AvailableMb = 670 },
    [PSCustomObject]@{ Group = "clean_ram";      Stage = "after_5m";     AvailableMb = 630 }
)
$mockMd = Format-BenchmarkMarkdownSummary -Records $mockBenchRecords -SampleMinutes @(1) -CleanupHoldMinutes 5 -Runs 3
Assert-True "Format-BenchmarkMarkdownSummary computes stock/sharp medians and +150 MB delta" (
    ($mockMd -match '\*\*490 MB\*\* \(480-500\)') -and
    ($mockMd -match '\*\*640 MB\*\* \(620-650\)') -and
    ($mockMd -match '\*\*\+150 MB\*\*')
)
Assert-True "Format-BenchmarkMarkdownSummary computes Clean RAM release (+160), rebound (-40), net (+120)" (
    ($mockMd -match '\+160 MB') -and
    ($mockMd -match '-40 MB') -and
    ($mockMd -match '\*\*\+120 MB\*\*')
)

# ------------------------------------------------------------------
# Suite 3: Java Unit Tests (SharpHomeLogicTest)
# ------------------------------------------------------------------
Write-Host "`n[3/5] Java Pure-Logic Unit Tests (SharpHomeLogicTest)"
$javac = $null
$javaExe = $null
$jdkCandidates = @()
if ($JdkHome) { $jdkCandidates += $JdkHome }
if ($env:JAVA_HOME) { $jdkCandidates += $env:JAVA_HOME }
$siblingJdk = Join-Path (Split-Path -Parent $repoRoot) "sharp_tv_launcher\_tools\jdk"
if (Test-Path $siblingJdk) { $jdkCandidates += $siblingJdk }

foreach ($cand in $jdkCandidates) {
    $jc = Join-Path $cand "bin\javac.exe"
    $je = Join-Path $cand "bin\java.exe"
    if ((Test-Path $jc) -and (Test-Path $je)) {
        $javac = $jc
        $javaExe = $je
        break
    }
}
if (-not $javac) {
    $cmdJc = Get-Command javac -ErrorAction SilentlyContinue
    $cmdJe = Get-Command java -ErrorAction SilentlyContinue
    if ($cmdJc -and $cmdJe) {
        $javac = $cmdJc.Source
        $javaExe = $cmdJe.Source
    }
}

if ($javac -and $javaExe) {
    $tmpOut = Join-Path ([System.IO.Path]::GetTempPath()) ("sharphome_test_" + [guid]::NewGuid().ToString("N").Substring(0, 8))
    New-Item -ItemType Directory -Force -Path $tmpOut | Out-Null
    try {
        $logicSrc = Join-Path $repoRoot "launcher\src\tw\rock\sharphome\SharpHomeLogic.java"
        $qrSrc = Join-Path $repoRoot "launcher\src\tw\rock\sharphome\QrCodeGenerator.java"
        $testSrc = Join-Path $repoRoot "tests\java\SharpHomeLogicTest.java"
        & $javac -encoding UTF-8 --release 8 -d $tmpOut $logicSrc $qrSrc $testSrc
        $compileOk = ($LASTEXITCODE -eq 0)
        Assert-True "Compile SharpHomeLogic + SharpHomeLogicTest (Java 8)" $compileOk
        if ($compileOk) {
            & $javaExe -cp $tmpOut SharpHomeLogicTest
            Assert-True "Execute SharpHomeLogicTest" ($LASTEXITCODE -eq 0)
        }
    } finally {
        Remove-Item -Path $tmpOut -Recurse -Force -ErrorAction SilentlyContinue
    }
} else {
    Assert-True "JDK available to run Java unit tests" $false "(Set -JdkHome or JAVA_HOME)"
}

# ------------------------------------------------------------------
# Suite 4: Repository Hygiene & Secret Scan
# ------------------------------------------------------------------
Write-Host "`n[4/5] Repository Hygiene & Secret Scan"
$jksFiles = @(Get-ChildItem -Path $repoRoot -Recurse -File -Include "*.jks","*.keystore","*.p12")
Assert-True "No signing keystores (.jks/.keystore/.p12) in repo" ($jksFiles.Count -eq 0)

$selfPath = $MyInvocation.MyCommand.Path
$textFiles = @(Get-ChildItem -Path $repoRoot -Recurse -File -Include "*.ps1","*.java","*.xml","*.html","*.md","*.json" |
    Where-Object { $_.FullName -ne $selfPath })
$tokenPattern = "ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY"
$tokenLeaks = @()
foreach ($tf in $textFiles) {
    $content = Get-Content -Path $tf.FullName -Raw -ErrorAction SilentlyContinue
    if ($content -match $tokenPattern) {
        $tokenLeaks += $tf.FullName.Substring($repoRoot.Length + 1)
    }
}
Assert-True "No hardcoded GitHub tokens or private keys in repo" ($tokenLeaks.Count -eq 0) ($tokenLeaks -join ", ")

# Scan non-comment runnable code lines in scripts/ and launcher/ for hardcoded RFC1918 LAN IPs
$codeFiles = @(Get-ChildItem -Path (Join-Path $repoRoot "scripts"), (Join-Path $repoRoot "launcher") -Recurse -File -Include "*.ps1","*.java","*.html")
$ipHits = @()
foreach ($cf in $codeFiles) {
    $inBlockComment = $false
    $lineNo = 0
    foreach ($line in (Get-Content -Path $cf.FullName -ErrorAction SilentlyContinue)) {
        $lineNo++
        $trim = $line.Trim()
        if ($trim -match '^<#') { $inBlockComment = $true; continue }
        if ($inBlockComment) {
            if ($trim -match '#>$') { $inBlockComment = $false }
            continue
        }
        if ($trim -match '^(#|//|\*)') { continue }
        if ($trim -match '\b(192\.168\.\d{1,3}\.\d{1,3}|10\.\d{1,3}\.\d{1,3}\.\d{1,3})\b') {
            $ipHits += "$($cf.FullName.Substring($repoRoot.Length + 1)):$lineNo"
        }
    }
}
Assert-True "No hardcoded RFC1918 LAN IPv4 addresses in runnable code" ($ipHits.Count -eq 0) ($ipHits -join ", ")

# ------------------------------------------------------------------
# Suite 5: Android 6 Mock ADB End-to-End Integration Tests
# ------------------------------------------------------------------
Write-Host "`n[5/5] Android 6 Mock ADB End-to-End Integration Tests"
$mockAdb = Join-Path $PSScriptRoot "mock_adb.cmd"
$mockWork = Join-Path ([System.IO.Path]::GetTempPath()) ("sharphome_mock_" + [guid]::NewGuid().ToString("N").Substring(0, 8))
New-Item -ItemType Directory -Force -Path $mockWork | Out-Null

function New-CleanMockTvState {
    param(
        [string]$Eth0Ip = "198.51.100.50",
        [bool]$Eth0Up = $true,
        [string]$FailRegex = "",
        [string]$Model = "LC-U35T",
        [string]$SdkInt = "23"
    )
    return [ordered]@{
        model              = $Model
        sdkInt             = $SdkInt
        eth0Up             = $Eth0Up
        eth0Ip             = $Eth0Ip
        failCmdRegex       = $FailRegex
        disabledComponents = @()
        packages           = @("com.android.printspooler", "com.android.dreams.basic", "com.google.android.marvin.talkback")
        grants       = [ordered]@{}
        appops       = [ordered]@{}
        settings     = [ordered]@{
            global = [ordered]@{
                wifi_on                                = "1"
                wifi_scan_always_enabled               = "1"
                ble_scan_always_enabled                = "1"
                wifi_networks_available_notification_on = "1"
                window_animation_scale                 = "1.0"
                transition_animation_scale             = "1.0"
                animator_duration_scale                = "1.0"
                power_sounds_enabled                   = "1"
                wifi_watchdog_on                       = "1"
                send_action_app_error                  = "1"
                package_verifier_enable                = "1"
                wait_for_debugger                      = "0"
            }
            system = [ordered]@{
                window_animation_scale     = "1.0"
                transition_animation_scale = "1.0"
                haptic_feedback_enabled    = "1"
                lockscreen_sounds_enabled  = "1"
                dtmf_tone                  = "1"
                screen_off_timeout         = "1200000"
            }
            secure = [ordered]@{
                location_providers_allowed     = "gps,network"
                screensaver_enabled            = "1"
                sleep_timeout                  = "-1"
                enabled_accessibility_services = "com.example.other/.OtherA11y"
                accessibility_enabled          = "1"
                enabled_notification_listeners = "com.google.android.leanbacklauncher/.recommendations.NotificationsService"
            }
        }
    }
}

function Write-MockState {
    param([string]$Path, $StateObj)
    $json = $StateObj | ConvertTo-Json -Depth 10
    [System.IO.File]::WriteAllText($Path, $json, (New-Object System.Text.UTF8Encoding($false)))
}

function Read-MockState {
    param([string]$Path)
    return (Get-Content -Path $Path -Raw -Encoding utf8 | ConvertFrom-Json)
}

function Invoke-ScriptChild {
    param([string]$ScriptFile, [string[]]$ScriptArgs)
    $prev = $ErrorActionPreference
    try {
        $ErrorActionPreference = "Continue"
        $out = & powershell -NoProfile -ExecutionPolicy Bypass -File $ScriptFile @ScriptArgs 2>&1
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prev
    }
    return [PSCustomObject]@{
        ExitCode = $code
        Output   = (($out | ForEach-Object { $_.ToString() }) -join "`n")
    }
}

$prevMockEnv = $env:MOCK_ADB_STATE
try {
    $s02 = Join-Path $repoRoot "scripts\02_optimize_sharp_tv.ps1"
    $s03 = Join-Path $repoRoot "scripts\03_enable_sharp_home.ps1"
    $s99 = Join-Path $repoRoot "scripts\99_restore_sharp_tv.ps1"

    # 5A: Verify mock_adb strictly enforces Android 6 semantics
    $stA = Join-Path $mockWork "state_a.json"
    Write-MockState $stA (New-CleanMockTvState)
    $env:MOCK_ADB_STATE = $stA
    $rawFalse = (& $mockAdb -s "198.51.100.50:5555" shell 'false; echo __ADB_RC=$?' 2>&1) -join "`n"
    $falseLocalExit = $LASTEXITCODE
    Assert-True "Mock ADB Android 6: shell local exit=0 on remote failure, __ADB_RC=1" (($falseLocalExit -eq 0) -and ($rawFalse -match '__ADB_RC=1'))

    $rawBadLoc = (& $mockAdb -s "198.51.100.50:5555" shell 'settings put secure location_providers_allowed gps; echo __ADB_RC=$?' 2>&1) -join "`n"
    $badLocLocalExit = $LASTEXITCODE
    Assert-True "Mock ADB Android 6: rejects location_providers_allowed without +/-" (($badLocLocalExit -eq 0) -and ($rawBadLoc -match '__ADB_RC=1'))

    # 5B: Full E2E flow: initial -> install -> 02 -DisableWifi -> repeat 02 -> 03 -> 99
    $stE2E = Join-Path $mockWork "state_e2e.json"
    $bkE2E = Join-Path $mockWork "backup_e2e.json"
    $initialObj = New-CleanMockTvState -Eth0Ip "198.51.100.50" -Eth0Up $true
    Write-MockState $stE2E $initialObj
    $env:MOCK_ADB_STATE = $stE2E

    # Capture initial normalized settings snapshot for final comparison
    $initState = Read-MockState $stE2E

    # Simulate installing sharp_home.apk
    & $mockAdb -s "198.51.100.50:5555" install -r "dummy_sharp_home.apk" | Out-Null
    $afterInstall = Read-MockState $stE2E
    Assert-True "E2E install adds tw.rock.sharphome" (@($afterInstall.packages) -contains "tw.rock.sharphome")

    # Run 02 -DisableWifi
    $r02 = Invoke-ScriptChild $s02 @("-TvIp", "198.51.100.50", "-AdbPath", $mockAdb, "-BackupPath", $bkE2E, "-DisableWifi")
    Assert-True "E2E 02_optimize_sharp_tv.ps1 -DisableWifi exits 0" ($r02.ExitCode -eq 0) "exit=$($r02.ExitCode)"
    Assert-True "E2E backup_original_settings.json created cleanly" (Test-Path $bkE2E)
    $bkJson1 = Get-Content $bkE2E -Raw -Encoding utf8
    $bkObj1 = $bkJson1 | ConvertFrom-Json
    Assert-True "E2E backup marks suspectedPreModified=false on clean TV" (-not $bkObj1.suspectedPreModified)

    $after02 = Read-MockState $stE2E
    Assert-True "E2E 02 applied wifi_on=0, anim=0.5, cleared location, appops=ignore" (
        ($after02.settings.global.wifi_on -eq "0") -and
        ($after02.settings.global.window_animation_scale -eq "0.5") -and
        (-not $after02.settings.secure.PSObject.Properties["location_providers_allowed"]) -and
        ($after02.appops.'com.android.printspooler|WAKE_LOCK' -eq "ignore")
    )

    # Repeat 02_optimize_sharp_tv.ps1 -> must NOT overwrite existing backup
    $r02Repeat = Invoke-ScriptChild $s02 @("-TvIp", "198.51.100.50", "-AdbPath", $mockAdb, "-BackupPath", $bkE2E, "-DisableWifi")
    $bkJson2 = Get-Content $bkE2E -Raw -Encoding utf8
    Assert-True "E2E repeating 02 exits 0 and preserves original backup byte-for-byte" (($r02Repeat.ExitCode -eq 0) -and ($bkJson1 -eq $bkJson2))

    # Run 03_enable_sharp_home.ps1
    $r03 = Invoke-ScriptChild $s03 @("-TvIp", "198.51.100.50", "-AdbPath", $mockAdb, "-BackupPath", $bkE2E)
    Assert-True "E2E 03_enable_sharp_home.ps1 exits 0" ($r03.ExitCode -eq 0) "exit=$($r03.ExitCode)"
    $after03 = Read-MockState $stE2E
    Assert-True "E2E 03 merges accessibility service without overwriting third-party service" (
        $after03.settings.secure.enabled_accessibility_services -eq "com.example.other/.OtherA11y:tw.rock.sharphome/tw.rock.sharphome.HomeGuardService"
    )
    Assert-True "E2E 03 merges notification listener without overwriting leanback service" (
        $after03.settings.secure.enabled_notification_listeners -eq "com.google.android.leanbacklauncher/.recommendations.NotificationsService:tw.rock.sharphome/tw.rock.sharphome.MediaBridgeService"
    )
    Assert-True "E2E 03 grants WRITE_SETTINGS + WRITE_SECURE_SETTINGS + READ/WRITE_EXTERNAL_STORAGE & sets timeouts" (
        ($after03.appops.'tw.rock.sharphome|WRITE_SETTINGS' -eq "allow") -and
        (@($after03.grants.'tw.rock.sharphome') -contains "android.permission.WRITE_SECURE_SETTINGS") -and
        (@($after03.grants.'tw.rock.sharphome') -contains "android.permission.READ_EXTERNAL_STORAGE") -and
        (@($after03.grants.'tw.rock.sharphome') -contains "android.permission.WRITE_EXTERNAL_STORAGE") -and
        ($after03.settings.system.screen_off_timeout -eq "2147483647")
    )

    # Run 99_restore_sharp_tv.ps1
    $r99 = Invoke-ScriptChild $s99 @("-TvIp", "198.51.100.50", "-AdbPath", $mockAdb, "-BackupPath", $bkE2E)
    Assert-True "E2E 99_restore_sharp_tv.ps1 exits 0" ($r99.ExitCode -eq 0) "exit=$($r99.ExitCode)"
    $after99 = Read-MockState $stE2E

    Assert-True "E2E 99 uninstalls tw.rock.sharphome" (@($after99.packages) -notcontains "tw.rock.sharphome")
    Assert-True "E2E 99 preserves third-party accessibility & notification services" (
        ($after99.settings.secure.enabled_accessibility_services -eq "com.example.other/.OtherA11y") -and
        ($after99.settings.secure.enabled_notification_listeners -eq "com.google.android.leanbacklauncher/.recommendations.NotificationsService")
    )

    # Compare every setting key across global/system/secure against initial state
    $settingDiffs = @()
    foreach ($ns in @("global", "system", "secure")) {
        $initNs = $initState.settings.$ns
        $finNs  = $after99.settings.$ns
        $allKeys = @(@($initNs.PSObject.Properties.Name) + @($finNs.PSObject.Properties.Name) | Sort-Object -Unique)
        foreach ($k in $allKeys) {
            $vInit = if ($initNs.PSObject.Properties[$k]) { [string]$initNs.$k } else { "" }
            $vFin  = if ($finNs.PSObject.Properties[$k])  { [string]$finNs.$k }  else { "" }
            if ($ns -eq "secure" -and $k -eq "location_providers_allowed") {
                if (-not (Test-LocationProvidersEqual -ExpectedCsv $vInit -ActualCsv $vFin)) {
                    $settingDiffs += "$ns/$k ($vInit vs $vFin)"
                }
            } elseif ($vInit -ne $vFin) {
                $settingDiffs += "$ns/$k ($vInit vs $vFin)"
            }
        }
    }
    Assert-True "E2E 99 restores ALL global/system/secure settings to exact initial values" ($settingDiffs.Count -eq 0) ($settingDiffs -join "; ")

    $appopsRestored = $true
    foreach ($pkg in @("com.android.printspooler", "com.android.dreams.basic", "com.google.android.marvin.talkback")) {
        $k = "${pkg}|WAKE_LOCK"
        $v = if ($after99.appops.PSObject.Properties[$k]) { $after99.appops.$k } else { "default" }
        if ($v -ne "default" -and $v -ne "allow") { $appopsRestored = $false }
    }
    Assert-True "E2E 99 restores ALL WAKE_LOCK appops to default" $appopsRestored

    # 5C: Failure Case - Wi-Fi IP with -DisableWifi must abort with ZERO changes
    $stWifi = Join-Path $mockWork "state_wifi.json"
    $bkWifi = Join-Path $mockWork "backup_wifi.json"
    Write-MockState $stWifi (New-CleanMockTvState -Eth0Ip "198.51.100.10" -Eth0Up $true)
    $env:MOCK_ADB_STATE = $stWifi
    $beforeWifiSnap = ((Read-MockState $stWifi).settings | ConvertTo-Json -Depth 10 -Compress)
    $rWifi = Invoke-ScriptChild $s02 @("-TvIp", "198.51.100.99", "-AdbPath", $mockAdb, "-BackupPath", $bkWifi, "-DisableWifi")
    $afterWifiSnap = ((Read-MockState $stWifi).settings | ConvertTo-Json -Depth 10 -Compress)
    Assert-True "Failure case: Wi-Fi -DisableWifi aborts (exit!=0), no backup, zero setting changes" (
        ($rWifi.ExitCode -ne 0) -and (-not (Test-Path $bkWifi)) -and ($beforeWifiSnap -eq $afterWifiSnap)
    )

    # 5D: Failure Case - Remote Android 6 command returns __ADB_RC=1 (local adb shell exit=0) -> scripts must fail
    $stFail02 = Join-Path $mockWork "state_fail02.json"
    $bkFail02 = Join-Path $mockWork "backup_fail02.json"
    Write-MockState $stFail02 (New-CleanMockTvState -Eth0Ip "198.51.100.50" -Eth0Up $true -FailRegex "^appops set com\.android\.printspooler")
    $env:MOCK_ADB_STATE = $stFail02
    $rFail02 = Invoke-ScriptChild $s02 @("-TvIp", "198.51.100.50", "-AdbPath", $mockAdb, "-BackupPath", $bkFail02)
    Assert-True "Failure case: 02 reports failure (exit!=0) when remote appops returns __ADB_RC=1" ($rFail02.ExitCode -ne 0)

    $stFail03 = Join-Path $mockWork "state_fail03.json"
    $bkFail03 = Join-Path $mockWork "backup_fail03.json"
    $objFail03 = New-CleanMockTvState -Eth0Ip "198.51.100.50" -Eth0Up $true -FailRegex "^pm grant tw\.rock\.sharphome"
    $objFail03.packages += "tw.rock.sharphome"
    Write-MockState $stFail03 $objFail03
    $env:MOCK_ADB_STATE = $stFail03
    $rFail03 = Invoke-ScriptChild $s03 @("-TvIp", "198.51.100.50", "-AdbPath", $mockAdb, "-BackupPath", $bkFail03)
    Assert-True "Failure case: 03 reports failure (exit!=0) when remote pm grant returns __ADB_RC=1" ($rFail03.ExitCode -ne 0)

    # 5E: Failure Case - Non-target device aborts without -Force (zero changes)
    $stWrongDev = Join-Path $mockWork "state_wrongdev.json"
    $bkWrongDev = Join-Path $mockWork "backup_wrongdev.json"
    Write-MockState $stWrongDev (New-CleanMockTvState -Model "Pixel 8" -SdkInt "34")
    $env:MOCK_ADB_STATE = $stWrongDev
    $beforeDevSnap = ((Read-MockState $stWrongDev).settings | ConvertTo-Json -Depth 10 -Compress)
    $rWrongDev = Invoke-ScriptChild $s02 @("-TvIp", "198.51.100.50", "-AdbPath", $mockAdb, "-BackupPath", $bkWrongDev)
    $afterDevSnap = ((Read-MockState $stWrongDev).settings | ConvertTo-Json -Depth 10 -Compress)
    Assert-True "Failure case: non-target device (Pixel 8 / API 34) aborts with zero changes" (
        ($rWrongDev.ExitCode -ne 0) -and (-not (Test-Path $bkWrongDev)) -and ($beforeDevSnap -eq $afterDevSnap)
    )

    # 5F: Failure Case - Tampered backup JSON injection is rejected by 99_restore
    $stInject = Join-Path $mockWork "state_inject.json"
    $bkInject = Join-Path $mockWork "backup_inject.json"
    Write-MockState $stInject (New-CleanMockTvState)
    $evilBk = [ordered]@{
        backedUpAt = "2027-01-01T00:00:00Z"
        settings   = [ordered]@{ "global/wifi_on;id" = "1" }
        appops     = [ordered]@{ "com.evil;id" = "allow;id" }
    } | ConvertTo-Json -Depth 4
    [System.IO.File]::WriteAllText($bkInject, $evilBk, (New-Object System.Text.UTF8Encoding($false)))
    $env:MOCK_ADB_STATE = $stInject
    $rInject = Invoke-ScriptChild $s99 @("-TvIp", "198.51.100.50", "-AdbPath", $mockAdb, "-BackupPath", $bkInject)
    Assert-True "Failure case: 99 rejects tampered backup JSON keys/packages (exit!=0)" ($rInject.ExitCode -ne 0)

    # 5G: -KeepApp revokes WRITE_SECURE_SETTINGS, resets WRITE_SETTINGS & removes HomeGuardService (making BootReceiver inert)
    $stKeep = Join-Path $mockWork "state_keep.json"
    $bkKeep = Join-Path $mockWork "backup_keep.json"
    $keepObj = New-CleanMockTvState
    $keepObj.packages += "tw.rock.sharphome"
    Write-MockState $stKeep $keepObj
    $env:MOCK_ADB_STATE = $stKeep
    $rKeep03 = Invoke-ScriptChild $s03 @("-TvIp", "198.51.100.50", "-AdbPath", $mockAdb, "-BackupPath", $bkKeep)
    $rKeep99 = Invoke-ScriptChild $s99 @("-TvIp", "198.51.100.50", "-AdbPath", $mockAdb, "-BackupPath", $bkKeep, "-KeepApp")
    $afterKeep = Read-MockState $stKeep
    $secGrants = if ($afterKeep.grants.PSObject.Properties["tw.rock.sharphome"]) { @($afterKeep.grants.'tw.rock.sharphome') } else { @() }
    Assert-True "E2E 99 -KeepApp keeps APK, revokes WRITE_SECURE_SETTINGS + READ/WRITE_EXTERNAL_STORAGE, resets WRITE_SETTINGS & disables guard for BootReceiver" (
        ($rKeep03.ExitCode -eq 0) -and ($rKeep99.ExitCode -eq 0) -and
        (@($afterKeep.packages) -contains "tw.rock.sharphome") -and
        ($secGrants -notcontains "android.permission.WRITE_SECURE_SETTINGS") -and
        ($secGrants -notcontains "android.permission.READ_EXTERNAL_STORAGE") -and
        ($secGrants -notcontains "android.permission.WRITE_EXTERNAL_STORAGE") -and
        ($afterKeep.appops.'tw.rock.sharphome|WRITE_SETTINGS' -eq "default") -and
        ($afterKeep.settings.secure.enabled_accessibility_services -notmatch "tw\.rock\.sharphome")
    )
} finally {
    $env:MOCK_ADB_STATE = $prevMockEnv
    Remove-Item -Path $mockWork -Recurse -Force -ErrorAction SilentlyContinue
}

Write-Host "`n============================================================"
Write-Host ("  TOTAL: {0} passed, {1} failed" -f $script:Passed, $script:Failed)
Write-Host "============================================================"
if ($script:Failed -gt 0) {
    exit 1
}
exit 0

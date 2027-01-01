<#
.SYNOPSIS
    Sharp TV Optimizer & Sharp Home 自動化測試套件
.DESCRIPTION
    不需連接電視、不需 Android Studio，即可驗證：
      1. 所有 PowerShell 腳本的 AST 語法正確性
      2. scripts/lib/adb_common.ps1 核心安全函式與腳本安全合約測試
      3. SharpHomeLogic.java 純 Java 單元測試
      4. 開源倉庫金鑰、Token／私鑰與非範例程式碼硬編碼內網 IP 掃描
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
Write-Host "`n[1/4] PowerShell AST Syntax Checks"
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
Write-Host "`n[2/4] PowerShell Helper Unit Tests & Script Contracts"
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

# Script Safety Contracts
$buildScript = Get-Content (Join-Path $repoRoot "launcher\build_and_install.ps1") -Raw
$idxBackup = $buildScript.IndexOf("Save-TvSettingsBackupIfMissing")
$idxStart  = $buildScript.IndexOf("am start -n tw.rock.sharphome/.MainActivity")
Assert-True "build_and_install.ps1 backs up settings BEFORE launching Sharp Home" (($idxBackup -gt 0) -and ($idxStart -gt $idxBackup))

$restoreScript = Get-Content (Join-Path $repoRoot "scripts\99_restore_sharp_tv.ps1") -Raw
Assert-True "99_restore_sharp_tv.ps1 fallback includes screen_off_timeout" ($restoreScript -match 'key\s*=\s*"screen_off_timeout"')

# ------------------------------------------------------------------
# Suite 3: Java Unit Tests (SharpHomeLogicTest)
# ------------------------------------------------------------------
Write-Host "`n[3/4] Java Pure-Logic Unit Tests (SharpHomeLogicTest)"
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
        $testSrc = Join-Path $repoRoot "tests\java\SharpHomeLogicTest.java"
        & $javac -encoding UTF-8 --release 8 -d $tmpOut $logicSrc $testSrc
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
Write-Host "`n[4/4] Repository Hygiene & Secret Scan"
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

Write-Host "`n============================================================"
Write-Host ("  TOTAL: {0} passed, {1} failed" -f $script:Passed, $script:Failed)
Write-Host "============================================================"
if ($script:Failed -gt 0) {
    exit 1
}
exit 0

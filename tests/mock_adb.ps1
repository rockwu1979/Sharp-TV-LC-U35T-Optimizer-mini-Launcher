<#
.SYNOPSIS
    Android 6.0.1 (ADB shell v1) 行為模擬器，供無實機環境執行端對端整合測試使用。
.DESCRIPTION
    忠實模擬兩項 Android 6 關鍵特性：
      1. `adb shell` 本機行程退出碼恆為 0，遠端指令成敗僅透過 `; echo __ADB_RC=$?` 反映。
      2. `settings put secure location_providers_allowed` 僅接受 `+provider` / `-provider` 語法。
    狀態透過環境變數 MOCK_ADB_STATE 指定的 JSON 檔持久化。
#>

$ErrorActionPreference = "Stop"

$statePath = $env:MOCK_ADB_STATE
if (-not $statePath -or -not (Test-Path $statePath)) {
    [Console]::Error.WriteLine("mock_adb error: MOCK_ADB_STATE file missing")
    exit 1
}

function Load-State {
    return (Get-Content -Path $statePath -Raw -Encoding utf8 | ConvertFrom-Json)
}

function Save-State {
    param($Obj)
    $json = $Obj | ConvertTo-Json -Depth 10
    [System.IO.File]::WriteAllText($statePath, $json, (New-Object System.Text.UTF8Encoding($false)))
}

function Set-JsonProp {
    param($Obj, [string]$Name, $Value)
    if ($Obj.PSObject.Properties[$Name]) {
        $Obj.$Name = $Value
    } else {
        $Obj | Add-Member -NotePropertyName $Name -NotePropertyValue $Value
    }
}

function Remove-JsonProp {
    param($Obj, [string]$Name)
    if ($Obj.PSObject.Properties[$Name]) {
        $Obj.PSObject.Properties.Remove($Name)
    }
}

function Unquote-Single {
    param([string]$s)
    if ($null -eq $s) { return "" }
    $t = $s.Trim()
    if ($t.Length -ge 2 -and $t.StartsWith("'") -and $t.EndsWith("'")) {
        $t = $t.Substring(1, $t.Length - 2).Replace("'\''", "'")
    }
    return $t
}

# Parse top-level adb arguments (skip optional -s <serial>)
$argList = @($args)
$idx = 0
$serial = ""
if ($argList.Count -ge 2 -and $argList[0] -eq "-s") {
    $serial = $argList[1]
    $idx = 2
}
if ($idx -ge $argList.Count) {
    exit 1
}
$subCmd = $argList[$idx]
$rest = @(if ($idx + 1 -lt $argList.Count) { $argList[($idx + 1)..($argList.Count - 1)] })

$state = Load-State

switch ($subCmd) {
    "connect" {
        $target = if ($rest.Count -ge 1) { $rest[0] } else { "" }
        Set-JsonProp $state "connectedTarget" $target
        Save-State $state
        Write-Output "connected to $target"
        exit 0
    }
    "get-state" {
        Write-Output "device"
        exit 0
    }
    "install" {
        $pkg = "tw.rock.sharphome"
        $pkgs = @($state.packages)
        if ($pkgs -notcontains $pkg) {
            $pkgs += $pkg
            Set-JsonProp $state "packages" $pkgs
            Save-State $state
        }
        Write-Output "Success"
        exit 0
    }
    "uninstall" {
        $pkg = if ($rest.Count -ge 1) { $rest[0] } else { "" }
        $pkgs = @($state.packages | Where-Object { $_ -ne $pkg })
        Set-JsonProp $state "packages" $pkgs
        # Android clears runtime grants on uninstall
        if ($state.grants.PSObject.Properties[$pkg]) {
            Remove-JsonProp $state.grants $pkg
        }
        Save-State $state
        Write-Output "Success"
        exit 0
    }
    "shell" {
        # CRITICAL Android 6 simulation: `adb shell` ALWAYS exits with local code 0.
        # Remote command success/failure is ONLY reflected in `; echo __ADB_RC=<rc>`.
        $fullShell = ($rest -join " ").Trim()
        $hasRcWrapper = $false
        $innerCmd = $fullShell
        if ($fullShell -match '^(.*);\s*echo\s+__ADB_RC=\$\?\s*$') {
            $hasRcWrapper = $true
            $innerCmd = $matches[1].Trim()
        }

        $remoteRc = 0
        $outLines = @()

        # Check injected failure rule first
        if ($state.failCmdRegex -and $state.failCmdRegex -ne "" -and ($innerCmd -match $state.failCmdRegex)) {
            $remoteRc = 1
            $outLines += "Simulated remote command failure for: $innerCmd"
        }
        elseif ($innerCmd -eq "true") {
            $remoteRc = 0
        }
        elseif ($innerCmd -eq "false") {
            $remoteRc = 1
        }
        elseif ($innerCmd -match '^getprop\s+ro\.product\.model$') {
            $outLines += $(if ($state.PSObject.Properties["model"] -and $state.model) { [string]$state.model } else { "LC-U35T" })
        }
        elseif ($innerCmd -match '^getprop\s+ro\.build\.version\.sdk$') {
            $outLines += $(if ($state.PSObject.Properties["sdkInt"] -and $state.sdkInt) { [string]$state.sdkInt } else { "23" })
        }
        elseif ($innerCmd -match '^ip\s+addr\s+show\s+eth0$') {
            if ($state.eth0Up) {
                $outLines += "2: eth0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 state UP qlen 1000"
                $outLines += "    inet $($state.eth0Ip)/24 scope global eth0"
            } else {
                $outLines += "2: eth0: <NO-CARRIER,BROADCAST,MULTICAST,UP> mtu 1500 state DOWN qlen 1000"
            }
        }
        elseif ($innerCmd -match '^settings\s+get\s+(global|system|secure)\s+([a-zA-Z0-9_]+)$') {
            $ns = $matches[1]; $key = $matches[2]
            $nsObj = $state.settings.$ns
            if ($nsObj -and $nsObj.PSObject.Properties[$key] -and $null -ne $nsObj.$key -and $nsObj.$key -ne "") {
                $outLines += [string]$nsObj.$key
            } else {
                $outLines += "null"
            }
        }
        elseif ($innerCmd -match '^settings\s+delete\s+(global|system|secure)\s+([a-zA-Z0-9_]+)$') {
            $ns = $matches[1]; $key = $matches[2]
            $nsObj = $state.settings.$ns
            if ($nsObj) {
                Remove-JsonProp $nsObj $key
                Save-State $state
            }
        }
        elseif ($innerCmd -match '^settings\s+put\s+(global|system|secure)\s+([a-zA-Z0-9_]+)\s+(.+)$') {
            $ns = $matches[1]; $key = $matches[2]; $val = Unquote-Single $matches[3]
            $nsObj = $state.settings.$ns
            if ($ns -eq "secure" -and $key -eq "location_providers_allowed") {
                # Android 6 strict behavior: ONLY accepts +provider or -provider
                if ($val -match '^([+-])([a-zA-Z0-9_]+)$') {
                    $op = $matches[1]; $prov = $matches[2]
                    $curRaw = if ($nsObj.PSObject.Properties[$key] -and $nsObj.$key) { [string]$nsObj.$key } else { "" }
                    $curList = @($curRaw.Split(',') | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne "" })
                    if ($op -eq "+") {
                        if ($curList -notcontains $prov) { $curList += $prov }
                    } else {
                        $curList = @($curList | Where-Object { $_ -ne $prov })
                    }
                    $joined = ($curList -join ',')
                    if ($joined -eq "") {
                        Remove-JsonProp $nsObj $key
                    } else {
                        Set-JsonProp $nsObj $key $joined
                    }
                    Save-State $state
                } else {
                    # Direct overwrite without +/- is rejected/ignored on Android 6
                    $remoteRc = 1
                    $outLines += "Invalid location_providers_allowed value on Android 6 (expected +provider or -provider): $val"
                }
            } else {
                Set-JsonProp $nsObj $key $val
                Save-State $state
            }
        }
        elseif ($innerCmd -match '^svc\s+wifi\s+(enable|disable)$') {
            $mode = $matches[1]
            Set-JsonProp $state.settings.global "wifi_on" $(if ($mode -eq "enable") { "1" } else { "0" })
            Save-State $state
        }
        elseif ($innerCmd -match '^pm\s+path\s+([a-zA-Z0-9_.]+)$') {
            $pkg = $matches[1]
            if (@($state.packages) -contains $pkg) {
                $outLines += "package:/data/app/$pkg-1/base.apk"
            } else {
                $remoteRc = 1
            }
        }
        elseif ($innerCmd -match '^pm\s+grant\s+([a-zA-Z0-9_.]+)\s+([a-zA-Z0-9_.]+)$') {
            $pkg = $matches[1]; $perm = $matches[2]
            if (@($state.packages) -notcontains $pkg) {
                $remoteRc = 1
                $outLines += "Unknown package: $pkg"
            } else {
                $cur = if ($state.grants.PSObject.Properties[$pkg]) { @($state.grants.$pkg) } else { @() }
                if ($cur -notcontains $perm) { $cur += $perm }
                Set-JsonProp $state.grants $pkg $cur
                Save-State $state
            }
        }
        elseif ($innerCmd -match '^pm\s+revoke\s+([a-zA-Z0-9_.]+)\s+([a-zA-Z0-9_.]+)$') {
            $pkg = $matches[1]; $perm = $matches[2]
            if (@($state.packages) -notcontains $pkg) {
                $remoteRc = 1
                $outLines += "Unknown package: $pkg"
            } else {
                $cur = if ($state.grants.PSObject.Properties[$pkg]) { @($state.grants.$pkg | Where-Object { $_ -ne $perm }) } else { @() }
                Set-JsonProp $state.grants $pkg $cur
                Save-State $state
            }
        }
        elseif ($innerCmd -match '^pm\s+(disable|enable)\s+([a-zA-Z0-9_./]+)$') {
            $act = $matches[1]; $comp = $matches[2]
            $curDis = if ($state.PSObject.Properties["disabledComponents"]) { @($state.disabledComponents) } else { @() }
            if ($act -eq "disable") {
                if ($curDis -notcontains $comp) { $curDis += $comp }
            } else {
                $curDis = @($curDis | Where-Object { $_ -ne $comp })
            }
            Set-JsonProp $state "disabledComponents" $curDis
            Save-State $state
            $outLines += "Component $comp new state: ${act}d"
        }
        elseif ($innerCmd -match '^appops\s+get\s+([a-zA-Z0-9_.]+)\s+([A-Z0-9_]+)$') {
            $pkg = $matches[1]; $op = $matches[2]
            $k = "${pkg}|${op}"
            if ($state.appops.PSObject.Properties[$k] -and $state.appops.$k -ne "default") {
                $outLines += "${op}: $($state.appops.$k)"
            } else {
                $outLines += "No operations."
            }
        }
        elseif ($innerCmd -match '^appops\s+set\s+([a-zA-Z0-9_.]+)\s+([A-Z0-9_]+)\s+(allow|ignore|deny|default)$') {
            $pkg = $matches[1]; $op = $matches[2]; $mode = $matches[3]
            if (@($state.packages) -notcontains $pkg) {
                $remoteRc = 1
                $outLines += "No UID for $pkg in user 0"
            } else {
                $k = "${pkg}|${op}"
                Set-JsonProp $state.appops $k $mode
                Save-State $state
            }
        }
        elseif ($innerCmd -match '^am\s+(start|force-stop)\b') {
            $remoteRc = 0
        }
        else {
            $remoteRc = 1
            $outLines += "mock_adb unsupported shell command: $innerCmd"
        }

        foreach ($line in $outLines) { Write-Output $line }
        if ($hasRcWrapper) {
            Write-Output "__ADB_RC=$remoteRc"
        }
        # Android 6 adb shell ALWAYS returns local exit code 0!
        exit 0
    }
    default {
        [Console]::Error.WriteLine("mock_adb unsupported subcommand: $subCmd")
        exit 1
    }
}

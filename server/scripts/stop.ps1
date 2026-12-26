[CmdletBinding()]
param()

$ErrorActionPreference = "SilentlyContinue"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ServerDir = Split-Path -Parent $ScriptDir
$VenvPrefix = (Join-Path $ServerDir ".venv").ToLowerInvariant()
$TaskName = "StoodDubServer"
$StateDir = Join-Path $env:LOCALAPPDATA "StoodDub"
$PidFile = Join-Path $StateDir "server.pid"

$stopped = $false

# 1. Stop scheduled task if present
$task = Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
if ($task) {
    Stop-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
}

# 2. Stop PID recorded in server.pid if it belongs to this server venv
if (Test-Path $PidFile) {
    $rawPid = (Get-Content -Path $PidFile -ErrorAction SilentlyContinue | Select-Object -First 1)
    if ($rawPid -match '^\d+$') {
        $procInfo = Get-CimInstance Win32_Process -Filter "ProcessId = $rawPid" -ErrorAction SilentlyContinue
        if ($procInfo) {
            $cmd = [string]$procInfo.CommandLine
            $exe = [string]$procInfo.ExecutablePath
            if ($cmd.ToLowerInvariant().Contains($VenvPrefix) -or $exe.ToLowerInvariant().Contains($VenvPrefix)) {
                Stop-Process -Id ([int]$rawPid) -Force -ErrorAction SilentlyContinue
                $stopped = $true
            }
        }
    }
    Remove-Item -Path $PidFile -Force -ErrorAction SilentlyContinue
}

# 3. Stop only stood-dub-server processes belonging to this repository's .venv
$procs = Get-CimInstance Win32_Process -ErrorAction SilentlyContinue | Where-Object {
    $cmd = ([string]$_.CommandLine).ToLowerInvariant()
    $exe = ([string]$_.ExecutablePath).ToLowerInvariant()
    $isOurVenv = $cmd.Contains($VenvPrefix) -or $exe.Contains($VenvPrefix)
    $isStoodServer = $cmd.Contains("stood-dub-server") -or $exe.Contains("stood-dub-server")
    $isOurVenv -and $isStoodServer
}

foreach ($p in $procs) {
    try {
        Stop-Process -Id $p.ProcessId -Force -ErrorAction Stop
        $stopped = $true
    } catch {}
}

if ($stopped) {
    Write-Host "[Stood Dub] Servidor detenido."
} else {
    Write-Host "[Stood Dub] No se encontro ninguna instancia activa de este servidor."
}

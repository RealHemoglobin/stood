[CmdletBinding()]
param(
    [int]$Port = 8765,
    [string]$Profile = "",
    [string]$LowVram = "",
    [string]$WhisperModel = "small",
    [int]$IdleUnloadSeconds = 300
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($Profile)) {
    $Profile = if ($env:STOOD_DUB_PROFILE) { $env:STOOD_DUB_PROFILE } else { "cpu-fast" }
}
if ([string]::IsNullOrWhiteSpace($LowVram)) {
    $LowVram = if ($env:STOOD_DUB_LOW_VRAM) { $env:STOOD_DUB_LOW_VRAM } else { "auto" }
}

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ServerDir = Split-Path -Parent $ScriptDir
$StateDir = Join-Path $env:LOCALAPPDATA "StoodDub"
$LogFile = Join-Path $StateDir "server.log"
$LauncherVbs = Join-Path $StateDir "launch-hidden.vbs"
$TaskName = "StoodDubServer"
$ServerExe = Join-Path $ServerDir ".venv\Scripts\stood-dub-server.exe"

if (-not (Test-Path $ServerExe)) {
    throw "No se encontro $ServerExe. Ejecuta primero server\scripts\install.bat."
}

if (-not (Test-Path $StateDir)) {
    New-Item -ItemType Directory -Path $StateDir -Force | Out-Null
}

function Test-Health {
    try {
        $resp = Invoke-RestMethod -Uri "http://127.0.0.1:$Port/health" -TimeoutSec 2 -ErrorAction Stop
        return $resp
    } catch {
        return $null
    }
}

$existing = Test-Health
if ($existing -and $existing.status -eq "ok") {
    Write-Host "[Stood Dub] El servidor ya esta activo en http://127.0.0.1:$Port"
    exit 0
}

$startedViaTask = $false
try {
    $task = Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
    if ($task) {
        Start-ScheduledTask -TaskName $TaskName
        $startedViaTask = $true
        Write-Host "[Stood Dub] Tarea programada iniciada: $TaskName"
    }
} catch {
    $startedViaTask = $false
}

if (-not $startedViaTask) {
    if (-not (Test-Path $LauncherVbs)) {
        $cmdLine = "cmd.exe /c `"`"$ServerExe`" --host 127.0.0.1 --port $Port --profile $Profile --low-vram $LowVram --whisper-model $WhisperModel --idle-unload-seconds $IdleUnloadSeconds >> `"$LogFile`" 2>&1`""
        $vbsCmd = $cmdLine.Replace('"', '""')
        $vbsWorkDir = $ServerDir.Replace('"', '""')
        $vbsContent = @"
Option Explicit
Dim shell
Set shell = CreateObject("WScript.Shell")
shell.CurrentDirectory = "$vbsWorkDir"
shell.Run "$vbsCmd", 0, False
"@
        Set-Content -Path $LauncherVbs -Value $vbsContent -Encoding ASCII
    }
    $wscriptExe = Join-Path $env:SystemRoot "System32\wscript.exe"
    Start-Process -FilePath $wscriptExe -ArgumentList "//B //Nologo `"$LauncherVbs`"" -WindowStyle Hidden
    Write-Host "[Stood Dub] Servidor lanzado en segundo plano sin ventana de consola (log: $LogFile)"
}

for ($i = 0; $i -lt 20; $i++) {
    Start-Sleep -Milliseconds 500
    $health = Test-Health
    if ($health -and $health.status -eq "ok") {
        Write-Host "[Stood Dub] Servidor activo en http://127.0.0.1:$Port (RSS: $($health.rss_mb) MiB)"
        exit 0
    }
}

Write-Warning "[Stood Dub] /health no respondio todavia en http://127.0.0.1:$Port/health. Revisa $LogFile"
exit 0

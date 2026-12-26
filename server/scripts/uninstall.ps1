[CmdletBinding()]
param(
    [switch]$RemoveVenv,
    [switch]$Yes
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ServerDir = Split-Path -Parent $ScriptDir
$StateDir = Join-Path $env:LOCALAPPDATA "StoodDub"
$TaskName = "StoodDubServer"
$StartupDir = [Environment]::GetFolderPath("Startup")
$StartupShortcut = Join-Path $StartupDir "StoodDubServer.lnk"
$VenvDir = Join-Path $ServerDir ".venv"

& (Join-Path $ScriptDir "stop.ps1")

try {
    $task = Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
    if ($task) {
        Unregister-ScheduledTask -TaskName $TaskName -Confirm:$false
        Write-Host "[Stood Dub] Tarea programada eliminada: $TaskName"
    }
} catch {
    Write-Warning "No se pudo eliminar la tarea programada: $($_.Exception.Message)"
}

if (Test-Path $StartupShortcut) {
    Remove-Item -Path $StartupShortcut -Force
    Write-Host "[Stood Dub] Acceso directo de Startup eliminado: $StartupShortcut"
}

if (Test-Path $StateDir) {
    Remove-Item -Path $StateDir -Recurse -Force
    Write-Host "[Stood Dub] Directorio de estado eliminado: $StateDir"
}

if (-not $RemoveVenv -and -not $Yes -and [Environment]::UserInteractive -and (Test-Path $VenvDir)) {
    $reply = Read-Host "Eliminar tambien el entorno virtual '$VenvDir'? [s/N]"
    if ($reply -match "^[sSyY]") {
        $RemoveVenv = $true
    }
}

if ($RemoveVenv -and (Test-Path $VenvDir)) {
    Remove-Item -Path $VenvDir -Recurse -Force
    Write-Host "[Stood Dub] Entorno virtual eliminado: $VenvDir"
}

Write-Host "[Stood Dub] Cache de modelos conservada en %USERPROFILE%\.cache\huggingface\hub."
Write-Host "[Stood Dub] Desinstalacion completada."

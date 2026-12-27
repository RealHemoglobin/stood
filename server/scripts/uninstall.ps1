[CmdletBinding()]
param(
    [switch]$RemoveVenv,
    [switch]$PurgeCache,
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

$RegHostExe = Join-Path $ServerDir ".venv\Scripts\stood-dub-register-host.exe"
if (Test-Path $RegHostExe) {
    try {
        & $RegHostExe --unregister | Out-Null
        Write-Host "[Stood Dub] Native Messaging Host desregistrado."
    } catch {
        Write-Warning "No se pudo desregistrar el Native Messaging Host via CLI: $($_.Exception.Message)"
    }
}

# Clean up residual HKCU Native Messaging Host keys even if .venv is gone
$NativeHostKeys = @(
    "HKCU:\Software\Google\Chrome\NativeMessagingHosts\com.stood.dub_host",
    "HKCU:\Software\BraveSoftware\Brave-Browser\NativeMessagingHosts\com.stood.dub_host",
    "HKCU:\Software\Microsoft\Edge\NativeMessagingHosts\com.stood.dub_host"
)
foreach ($keyPath in $NativeHostKeys) {
    if (Test-Path $keyPath) {
        Remove-Item -Path $keyPath -Force -ErrorAction SilentlyContinue
        Write-Host "[Stood Dub] Clave de registro eliminada: $keyPath"
    }
}

if (Test-Path $StateDir) {
    $resolvedState = (Resolve-Path $StateDir).Path.TrimEnd('\')
    $resolvedServer = (Resolve-Path $ServerDir).Path.TrimEnd('\')
    $stateContainsServer = $resolvedServer.StartsWith($resolvedState + '\', [System.StringComparison]::OrdinalIgnoreCase) -or
        $resolvedServer.Equals($resolvedState, [System.StringComparison]::OrdinalIgnoreCase)

    if ($stateContainsServer) {
        # $ServerDir lives inside $StateDir (e.g. %LOCALAPPDATA%\StoodDub\server).
        # Remove only runtime state artifacts so we don't fail trying to delete our own CWD/scripts.
        foreach ($item in @("launch-hidden.vbs", "server.log", "server.pid", "native-host")) {
            $itemPath = Join-Path $StateDir $item
            if (Test-Path $itemPath) {
                Remove-Item -Path $itemPath -Recurse -Force -ErrorAction SilentlyContinue
            }
        }
        Write-Host "[Stood Dub] Archivos de estado eliminados en: $StateDir"
    } else {
        Remove-Item -Path $StateDir -Recurse -Force -ErrorAction SilentlyContinue
        Write-Host "[Stood Dub] Directorio de estado eliminado: $StateDir"
    }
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

if ($PurgeCache) {
    $HfBase = if ($env:HF_HOME) { $env:HF_HOME } else { Join-Path $env:USERPROFILE ".cache\huggingface" }
    $HfHubDir = Join-Path $HfBase "hub"
    if (Test-Path $HfHubDir) {
        $Patterns = @(
            "models--neuphonic--neutts-mini-1",
            "models--Systran--faster-whisper-*",
            "models--mobiuslabsgmbh--faster-whisper-*",
            "models--michaelfeil--ct2fast-opus-mt-*",
            "models--ooeoeo--opus-mt-*",
            "models--craftwise--ct2-opus-mt-*",
            "models--ilsp--opus-mt-*",
            "models--Qwen--Qwen3-4B-GGUF",
            "models--Qwen--Qwen2.5-7B-Instruct-GGUF",
            "models--Qwen--Qwen3-8B-GGUF",
            "models--Qwen--Qwen3-TTS-*",
            "models--ResembleAI--chatterbox"
        )
        foreach ($pattern in $Patterns) {
            Get-ChildItem -Path $HfHubDir -Filter $pattern -Directory -ErrorAction SilentlyContinue | ForEach-Object {
                Remove-Item -Path $_.FullName -Recurse -Force -ErrorAction SilentlyContinue
            }
        }

        # huggingface_hub >= 1.x stores weights in a shared content-addressed pool
        # under hub\blobs\<2-hex>\<hash> with <hash>.refs listing owning models.
        $HfBlobsDir = Join-Path $HfHubDir "blobs"
        if (Test-Path $HfBlobsDir) {
            Get-ChildItem -Path $HfBlobsDir -Filter "*.refs" -File -Recurse -ErrorAction SilentlyContinue | ForEach-Object {
                $refsPath = $_.FullName
                $lines = Get-Content -Path $refsPath -ErrorAction SilentlyContinue | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne "" }
                if ($lines.Count -gt 0) {
                    $allStood = $true
                    foreach ($line in $lines) {
                        $modelDir = ($line -split '[/\\]')[0]
                        $matched = $false
                        foreach ($pattern in $Patterns) {
                            if ($modelDir -like $pattern) {
                                $matched = $true
                                break
                            }
                        }
                        if (-not $matched) {
                            $allStood = $false
                            break
                        }
                    }
                    if ($allStood) {
                        $blobBase = $refsPath.Substring(0, $refsPath.Length - 5)
                        Remove-Item -Path $blobBase, $refsPath, "$blobBase.lock" -Force -ErrorAction SilentlyContinue
                    }
                }
            }
            Get-ChildItem -Path $HfBlobsDir -Directory -ErrorAction SilentlyContinue | ForEach-Object {
                if ((Get-ChildItem -Path $_.FullName -Force -ErrorAction SilentlyContinue | Measure-Object).Count -eq 0) {
                    Remove-Item -Path $_.FullName -Force -ErrorAction SilentlyContinue
                }
            }
        }
    }
    Write-Host "[Stood Dub] Cache de modelos eliminada en $HfHubDir."
} else {
    Write-Host "[Stood Dub] Cache de modelos conservada en %USERPROFILE%\.cache\huggingface\hub."
}
Write-Host "[Stood Dub] Desinstalacion completada."

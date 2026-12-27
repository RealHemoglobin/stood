[CmdletBinding()]
param(
    [switch]$SkipModels,
    [switch]$NoService,
    [switch]$NoTranslationPair,
    [ValidateSet("tiny", "base", "small")]
    [string]$WhisperModel = "small",
    [string[]]$LangPair = @("en:es"),
    [int]$Port = 8765,
    [int]$IdleUnloadSeconds = 300,
    [string[]]$ExtensionId = @(),
    [switch]$Yes
)

$ErrorActionPreference = "Stop"

# ID oficial de Chrome Web Store (32 caracteres a-p).
# Dejalo vacio hasta crear el borrador en CWS o sobrescribelo via la variable de entorno
# STOOD_DUB_CWS_EXTENSION_ID.
$DefaultCwsExtensionId = ""
$CwsExtensionId = if ($env:STOOD_DUB_CWS_EXTENSION_ID) { $env:STOOD_DUB_CWS_EXTENSION_ID.Trim() } else { $DefaultCwsExtensionId }

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ServerDir = Split-Path -Parent $ScriptDir
$StateDir = Join-Path $env:LOCALAPPDATA "StoodDub"
$LogFile = Join-Path $StateDir "server.log"
$LauncherVbs = Join-Path $StateDir "launch-hidden.vbs"
$TaskName = "StoodDubServer"
$StartupDir = [Environment]::GetFolderPath("Startup")
$StartupShortcut = Join-Path $StartupDir "StoodDubServer.lnk"

function Refresh-UserPath {
    $userPath = [Environment]::GetEnvironmentVariable("Path", "User")
    $machinePath = [Environment]::GetEnvironmentVariable("Path", "Machine")
    $localBin = Join-Path $env:USERPROFILE ".local\bin"
    $cargoBin = Join-Path $env:USERPROFILE ".cargo\bin"
    $env:Path = "$localBin;$cargoBin;$userPath;$machinePath"
}

function Ensure-Uv {
    Refresh-UserPath
    $uvCmd = Get-Command uv -ErrorAction SilentlyContinue
    if ($uvCmd) {
        Write-Host "[Stood Dub] uv encontrado: $($uvCmd.Source)"
        return
    }
    Write-Host "[Stood Dub] Instalando uv (gestor rapido de Python)..."
    powershell -NoProfile -ExecutionPolicy ByPass -Command "irm https://astral.sh/uv/install.ps1 | iex"
    Refresh-UserPath
    if (-not (Get-Command uv -ErrorAction SilentlyContinue)) {
        throw "uv se instalo pero no se encuentra en PATH. Reinicia la terminal o anade %USERPROFILE%\.local\bin al PATH."
    }
}

function Write-HiddenLauncher {
    param(
        [string]$ServerExe,
        [string]$WorkDir,
        [int]$ServerPort,
        [string]$ModelSize,
        [int]$IdleSec,
        [string]$OutLog
    )
    if (-not (Test-Path $StateDir)) {
        New-Item -ItemType Directory -Path $StateDir -Force | Out-Null
    }
    $cmdLine = "cmd.exe /c `"`"$ServerExe`" --host 127.0.0.1 --port $ServerPort --whisper-model $ModelSize --idle-unload-seconds $IdleSec >> `"$OutLog`" 2>&1`""
    $vbsCmd = $cmdLine.Replace('"', '""')
    $vbsWorkDir = $WorkDir.Replace('"', '""')
    $vbsContent = @"
Option Explicit
Dim shell
Set shell = CreateObject("WScript.Shell")
shell.CurrentDirectory = "$vbsWorkDir"
shell.Run "$vbsCmd", 0, False
"@
    Set-Content -Path $LauncherVbs -Value $vbsContent -Encoding ASCII
}

function Register-AutoStart {
    $wscriptExe = Join-Path $env:SystemRoot "System32\wscript.exe"
    $registered = $false
    try {
        $action = New-ScheduledTaskAction -Execute $wscriptExe -Argument "//B //Nologo `"$LauncherVbs`""
        $trigger = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
        $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable
        Register-ScheduledTask -TaskName $TaskName -Action $action -Trigger $trigger -Settings $settings -Description "Stood Dub Local CPU Streaming Server" -Force | Out-Null
        $registered = $true
        Write-Host "[Stood Dub] Tarea programada de usuario registrada: $TaskName"
    } catch {
        Write-Warning "No se pudo crear la Tarea Programada ($($_.Exception.Message)). Usando carpeta Startup como alternativa..."
    }

    if (-not $registered) {
        $wsh = New-Object -ComObject WScript.Shell
        $shortcut = $wsh.CreateShortcut($StartupShortcut)
        $shortcut.TargetPath = $wscriptExe
        $shortcut.Arguments = "//B //Nologo `"$LauncherVbs`""
        $shortcut.WorkingDirectory = $ServerDir
        $shortcut.WindowStyle = 7
        $shortcut.Description = "Stood Dub Local CPU Streaming Server"
        $shortcut.Save()
        Write-Host "[Stood Dub] Acceso directo creado en Startup: $StartupShortcut"
    }
}

Ensure-Uv

Write-Host "[Stood Dub] Sincronizando entorno Python en $ServerDir..."
Push-Location $ServerDir
try {
    if (Test-Path (Join-Path $ServerDir "uv.lock")) {
        & uv sync --frozen
        if ($LASTEXITCODE -ne 0) {
            & uv sync
        }
    } else {
        & uv sync
    }
    if ($LASTEXITCODE -ne 0) {
        throw "Fallo 'uv sync' (codigo $LASTEXITCODE)."
    }

    if (-not $SkipModels) {
        $modelArgs = @("run", "stood-dub-models", "--whisper-model", $WhisperModel)
        if ($NoTranslationPair) {
            $modelArgs += "--no-translation-pair"
        } else {
            foreach ($pair in $LangPair) {
                $modelArgs += @("--lang-pair", $pair)
            }
        }

        Write-Host "[Stood Dub] Comprobando y descargando modelos locales..."
        & uv @modelArgs
        $modelExit = $LASTEXITCODE
        if ($modelExit -eq 3) {
            Write-Warning "La instalacion del entorno continua, pero falta aceptar la licencia de neuphonic/neutts-mini-1 en Hugging Face."
            Write-Host "            Cuando aceptes la licencia y ejecutes 'hf auth login' (o definas HF_TOKEN), lanza:"
            Write-Host "            cd `"$ServerDir`" && uv run stood-dub-models --skip-whisper --no-translation-pair"
        } elseif ($modelExit -ne 0) {
            Write-Warning "Algun modelo no pudo descargarse ahora (codigo $modelExit). Se descargara bajo demanda al primer uso."
        }
    } else {
        Write-Host "[Stood Dub] Predescarga de modelos omitida (-SkipModels)."
    }
} finally {
    Pop-Location
}

$ServerExe = Join-Path $ServerDir ".venv\Scripts\stood-dub-server.exe"
if (-not (Test-Path $ServerExe)) {
    throw "No se encontro $ServerExe tras 'uv sync'."
}

if (-not (Test-Path $StateDir)) {
    New-Item -ItemType Directory -Path $StateDir -Force | Out-Null
}

Write-HiddenLauncher -ServerExe $ServerExe -WorkDir $ServerDir -ServerPort $Port -ModelSize $WhisperModel -IdleSec $IdleUnloadSeconds -OutLog $LogFile

$installService = $false
if (-not $NoService) {
    if ($Yes -or -not [Environment]::UserInteractive) {
        $installService = $true
    } else {
        $reply = Read-Host "Registrar y arrancar el servidor en segundo plano al iniciar sesion (sin consola)? [S/n]"
        if ([string]::IsNullOrWhiteSpace($reply) -or $reply -match "^[sSyY]") {
            $installService = $true
        }
    }
}

if ($installService) {
    Register-AutoStart
    & (Join-Path $ScriptDir "start.ps1") -Port $Port
} else {
    Write-Host "[Stood Dub] Arranque automatico no registrado (-NoService o eleccion del usuario)."
    Write-Host "            Para iniciarlo manualmente: `"$ScriptDir\start.bat`""
}

$EffectiveExtensionIds = @()
if (-not [string]::IsNullOrWhiteSpace($CwsExtensionId)) {
    $EffectiveExtensionIds += $CwsExtensionId
}
foreach ($extId in $ExtensionId) {
    if (-not [string]::IsNullOrWhiteSpace($extId) -and $EffectiveExtensionIds -notcontains $extId) {
        $EffectiveExtensionIds += $extId
    }
}

if ($EffectiveExtensionIds.Count -gt 0) {
    Write-Host "[Stood Dub] Registrando Native Messaging Host para control desde la extension..."
    try {
        & (Join-Path $ScriptDir "register-native-host.ps1") -ExtensionId $EffectiveExtensionIds
    } catch {
        Write-Warning "No se pudo registrar el Native Messaging Host ($($_.Exception.Message)). Reintenta con: `"$ScriptDir\register-native-host.bat`" <EXTENSION_ID>"
    }
} else {
    Write-Host ""
    Write-Host "[Stood Dub] Nota: no se indico -ExtensionId ni hay STOOD_DUB_CWS_EXTENSION_ID configurado."
    Write-Host "            El control de arranque/parada desde la extension aun no esta registrado."
    Write-Host "            Cuando cargues la extension en Chrome/Brave/Edge, copia su ID desde chrome://extensions (o Ajustes del popup) y ejecuta:"
    Write-Host "            `"$ScriptDir\register-native-host.bat`" <EXTENSION_ID>"
}

Write-Host ""
Write-Host "[Stood Dub] Instalacion completada."
Write-Host "  - Arrancar:    $ScriptDir\start.bat"
Write-Host "  - Detener:     $ScriptDir\stop.bat"
Write-Host "  - Desinstalar: $ScriptDir\uninstall.bat"
Write-Host "  - Logs:        $LogFile"

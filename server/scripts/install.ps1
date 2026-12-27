[CmdletBinding()]
param(
    [ValidateSet("auto", "cpu-fast", "gpu-balanced", "gpu-quality")]
    [string]$Profile = "auto",
    [ValidateSet("auto", "on", "off")]
    [string]$LowVram = "auto",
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

$TorchIndexUrl = if ($env:STOOD_DUB_TORCH_INDEX_URL) { $env:STOOD_DUB_TORCH_INDEX_URL } else { "https://download.pytorch.org/whl/cu124" }
$LlamaCppIndexUrl = if ($env:STOOD_DUB_LLAMA_CPP_INDEX_URL) { $env:STOOD_DUB_LLAMA_CPP_INDEX_URL } else { "https://abetlen.github.io/llama-cpp-python/whl/cu124" }

# ID oficial de Chrome Web Store (32 caracteres a-p).
# Puede sobrescribirse via la variable de entorno STOOD_DUB_CWS_EXTENSION_ID.
$DefaultCwsExtensionId = "hagifkhmcbjidpbpakoakenodaedcpkb"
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

function Get-ProfileDiskEstimate {
    param([string]$ProfileId)
    switch ($ProfileId) {
        "gpu-quality"  { return "~7.5 GB" }
        "gpu-balanced" { return "~4.5 GB" }
        default        { return "~0.8 GB" }
    }
}

function Detect-HardwareProfile {
    $result = @{
        GpuName = ""
        VramMB  = 0
        Recommended = "cpu-fast"
    }
    $smi = Get-Command nvidia-smi -ErrorAction SilentlyContinue
    if (-not $smi) {
        return $result
    }
    try {
        $lines = & $smi.Source --query-gpu=name,memory.total --format=csv,noheader,nounits 2>$null
        $bestVram = 0
        $bestName = ""
        foreach ($line in $lines) {
            if ([string]::IsNullOrWhiteSpace($line)) { continue }
            $idx = $line.LastIndexOf(",")
            if ($idx -lt 0) { continue }
            $name = $line.Substring(0, $idx).Trim()
            $memStr = ($line.Substring($idx + 1).Trim() -split '\.')[0]
            $memVal = 0
            if ([int]::TryParse($memStr, [ref]$memVal) -and $memVal -gt $bestVram) {
                $bestVram = $memVal
                $bestName = $name
            }
        }
        if ($bestVram -gt 0) {
            $result.GpuName = $bestName
            $result.VramMB = $bestVram
            if ($bestVram -ge 12288) {
                $result.Recommended = "gpu-quality"
            } elseif ($bestVram -ge 6144) {
                $result.Recommended = "gpu-balanced"
            }
        }
    } catch {
        # Fallback to cpu-fast if nvidia-smi fails
    }
    return $result
}

function Write-HiddenLauncher {
    param(
        [string]$ServerExe,
        [string]$WorkDir,
        [int]$ServerPort,
        [string]$ProfileId,
        [string]$LowVramMode,
        [string]$ModelSize,
        [int]$IdleSec,
        [string]$OutLog
    )
    if (-not (Test-Path $StateDir)) {
        New-Item -ItemType Directory -Path $StateDir -Force | Out-Null
    }
    $cmdLine = "cmd.exe /c `"`"$ServerExe`" --host 127.0.0.1 --port $ServerPort --profile $ProfileId --low-vram $LowVramMode --whisper-model $ModelSize --idle-unload-seconds $IdleSec >> `"$OutLog`" 2>&1`""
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
    param([string]$ProfileId = "cpu-fast")
    $wscriptExe = Join-Path $env:SystemRoot "System32\wscript.exe"
    $desc = "Stood Dub Local Streaming Server ($ProfileId)"
    $registered = $false
    try {
        $action = New-ScheduledTaskAction -Execute $wscriptExe -Argument "//B //Nologo `"$LauncherVbs`""
        $trigger = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
        $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable
        Register-ScheduledTask -TaskName $TaskName -Action $action -Trigger $trigger -Settings $settings -Description $desc -Force | Out-Null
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
        $shortcut.Description = $desc
        $shortcut.Save()
        Write-Host "[Stood Dub] Acceso directo creado en Startup: $StartupShortcut"
    }
}

$hw = Detect-HardwareProfile
if ($hw.VramMB -gt 0) {
    $vramGB = [math]::Round($hw.VramMB / 1024.0)
    Write-Host "[Stood Dub] Hardware detectado: $($hw.GpuName) (~$vramGB GB VRAM) -> recomendado: $($hw.Recommended) ($(Get-ProfileDiskEstimate $hw.Recommended))"
} else {
    Write-Host "[Stood Dub] Hardware detectado: sin GPU NVIDIA compatible -> recomendado: cpu-fast (~0.8 GB)"
}

$ResolvedProfile = $Profile
if ($ResolvedProfile -eq "auto") {
    $ResolvedProfile = $hw.Recommended
    $profileExplicit = $PSBoundParameters.ContainsKey("Profile")
    if (-not $profileExplicit -and -not $Yes -and [Environment]::UserInteractive) {
        Write-Host ""
        Write-Host "Selecciona el perfil de instalacion:"
        Write-Host "  1) cpu-fast      (~0.8 GB) - Ligero, 100 % CPU sin PyTorch"
        Write-Host "  2) gpu-balanced  (~4.5 GB) - NVIDIA 6-8 GB VRAM (STT/traduccion GPU + NeuTTS Mini 1)"
        Write-Host "  3) gpu-quality   (~7.5 GB) - NVIDIA 12+ GB VRAM (STT/traduccion GPU + NeuTTS Mini 1)"
        $defaultChoice = "1"
        if ($hw.Recommended -eq "gpu-balanced") { $defaultChoice = "2" }
        elseif ($hw.Recommended -eq "gpu-quality") { $defaultChoice = "3" }
        $reply = Read-Host "Opcion [$defaultChoice]"
        if ([string]::IsNullOrWhiteSpace($reply)) { $reply = $defaultChoice }
        switch ($reply.Trim()) {
            "1" { $ResolvedProfile = "cpu-fast" }
            "cpu-fast" { $ResolvedProfile = "cpu-fast" }
            "2" { $ResolvedProfile = "gpu-balanced" }
            "gpu-balanced" { $ResolvedProfile = "gpu-balanced" }
            "3" { $ResolvedProfile = "gpu-quality" }
            "gpu-quality" { $ResolvedProfile = "gpu-quality" }
            default {
                Write-Host "[Stood Dub] Opcion no reconocida; usando recomendado: $($hw.Recommended)"
                $ResolvedProfile = $hw.Recommended
            }
        }
    }
}

Write-Host "[Stood Dub] Perfil seleccionado: $ResolvedProfile (espacio estimado en disco: $(Get-ProfileDiskEstimate $ResolvedProfile), low-vram: $LowVram)"

Ensure-Uv

# Detener cualquier instancia previa del servidor antes de actualizar .venv o cambiar de perfil
$StopScript = Join-Path $ScriptDir "stop.ps1"
if (Test-Path $StopScript) {
    & $StopScript
    Start-Sleep -Milliseconds 500
}

Write-Host "[Stood Dub] Sincronizando entorno Python en $ServerDir (perfil: $ResolvedProfile)..."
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

    if ($ResolvedProfile -ne "cpu-fast") {
        Write-Host "[Stood Dub] Instalando PyTorch CUDA 12.4 + librerias CUDA..."
        & uv pip install --extra-index-url $TorchIndexUrl "torch>=2.4" "nvidia-cublas-cu12>=12.4" "nvidia-cudnn-cu12>=9.1"
        if ($LASTEXITCODE -ne 0) {
            throw "Fallo 'uv pip install' de PyTorch CUDA (codigo $LASTEXITCODE)."
        }
        Write-Host "[Stood Dub] Instalando llama-cpp-python (rueda precompilada CUDA 12.4)..."
        & uv pip install --extra-index-url $LlamaCppIndexUrl --only-binary llama-cpp-python "llama-cpp-python>=0.3"
        if ($LASTEXITCODE -ne 0) {
            throw "Fallo 'uv pip install llama-cpp-python' (codigo $LASTEXITCODE)."
        }
        Write-Host "[Stood Dub] Verificando imports GPU y soporte CUDA..."
        & uv run --no-sync python -c "import torch, llama_cpp; print('GPU imports OK | torch=' + torch.__version__ + ' | cuda=' + str(torch.cuda.is_available())); assert torch.cuda.is_available(), 'PyTorch sin soporte CUDA (torch.cuda.is_available() == False)'"
        if ($LASTEXITCODE -ne 0) {
            throw "Fallo la verificacion de imports GPU / CUDA (codigo $LASTEXITCODE)."
        }
    }

    if (-not $SkipModels) {
        if ($ResolvedProfile -eq "cpu-fast") {
            $modelArgs = @("run", "--no-sync", "stood-dub-models", "--whisper-model", $WhisperModel)
            if ($NoTranslationPair) {
                $modelArgs += "--no-translation-pair"
            } else {
                foreach ($pair in $LangPair) {
                    $modelArgs += @("--lang-pair", $pair)
                }
            }

            Write-Host "[Stood Dub] Comprobando y descargando modelos locales (CPU)..."
            & uv @modelArgs
            $modelExit = $LASTEXITCODE
            if ($modelExit -eq 3) {
                Write-Warning "La instalacion del entorno continua, pero falta aceptar la licencia de neuphonic/neutts-mini-1 en Hugging Face."
                Write-Host "            Cuando aceptes la licencia y ejecutes 'hf auth login' (o definas HF_TOKEN), lanza:"
                Write-Host "            cd `"$ServerDir`" && uv run --no-sync stood-dub-models --skip-whisper --no-translation-pair"
            } elseif ($modelExit -ne 0) {
                Write-Warning "Algun modelo no pudo descargarse ahora (codigo $modelExit). Se descargara bajo demanda al primer uso."
            }
        } else {
            Write-Host "[Stood Dub] Comprobando y descargando modelos para perfil '$ResolvedProfile' (STT/traduccion GPU anonimos + NeuTTS Mini 1)..."
            & uv run --no-sync stood-dub-models --profile $ResolvedProfile
            $modelExit = $LASTEXITCODE
            if ($modelExit -eq 3) {
                Write-Warning "Falta aceptar la licencia de neuphonic/neutts-mini-1 en Hugging Face (o copiar los GGUF locales en server\models\neutts)."
            } elseif ($modelExit -ne 0) {
                Write-Warning "Algun modelo no pudo descargarse ahora (codigo $modelExit). Reintenta con: uv run --no-sync stood-dub-models --profile $ResolvedProfile"
            }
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

Write-HiddenLauncher -ServerExe $ServerExe -WorkDir $ServerDir -ServerPort $Port -ProfileId $ResolvedProfile -LowVramMode $LowVram -ModelSize $WhisperModel -IdleSec $IdleUnloadSeconds -OutLog $LogFile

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
    Register-AutoStart -ProfileId $ResolvedProfile
    & (Join-Path $ScriptDir "start.ps1") -Port $Port -Profile $ResolvedProfile -LowVram $LowVram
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

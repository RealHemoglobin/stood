[CmdletBinding()]
param(
    [string]$Version = "",
    [switch]$SkipInstaller,
    [switch]$AllowMissingNeutts,
    [string]$Repo = "",
    [string]$CwsExtensionId = "",
    [string]$CwsUrl = "",
    [string]$NeuttsDir = "",
    [string]$WslDistro = ""
)

$ErrorActionPreference = "Stop"

$RootDir = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$ExtensionDir = Join-Path $RootDir "extension"
$ServerDir = Join-Path $RootDir "server"
$AndroidNeuttsDir = Join-Path $RootDir "android\app\src\main\assets\neutts"
$InstallerDir = Join-Path $RootDir "installer"
$OutDir = Join-Path $RootDir "dist-release"

if (-not $Repo) {
    $Repo = if ($env:STOOD_DUB_REPO) { $env:STOOD_DUB_REPO } else { "RealHemoglobin/stood" }
}
if (-not $CwsExtensionId -and $env:STOOD_DUB_CWS_EXTENSION_ID) {
    $CwsExtensionId = $env:STOOD_DUB_CWS_EXTENSION_ID
}
if (-not $CwsUrl -and $env:STOOD_DUB_CWS_URL) {
    $CwsUrl = $env:STOOD_DUB_CWS_URL
}
if (-not $NeuttsDir -and $env:STOOD_DUB_NEUTTS_DIR) {
    $NeuttsDir = $env:STOOD_DUB_NEUTTS_DIR
}

if ($CwsExtensionId -and ($CwsExtensionId -notmatch '^[a-p]{32}$')) {
    throw "STOOD_DUB_CWS_EXTENSION_ID debe tener 32 caracteres entre 'a' y 'p' (recibido: '$CwsExtensionId')."
}

function Find-Python {
    $candidates = @(
        @{ Cmd = "python"; Prefix = @() },
        @{ Cmd = "py"; Prefix = @("-3") },
        @{ Cmd = "python3"; Prefix = @() }
    )
    foreach ($c in $candidates) {
        $found = Get-Command $c.Cmd -ErrorAction SilentlyContinue
        if (-not $found) { continue }
        $args = @($c.Prefix) + @("-c", "import sys, zipfile, tarfile; assert sys.version_info >= (3, 8)")
        $prevEap = $ErrorActionPreference
        try {
            $ErrorActionPreference = "Continue"
            & $c.Cmd @args *> $null
            if ($LASTEXITCODE -eq 0) {
                return $c
            }
        } finally {
            $ErrorActionPreference = $prevEap
        }
    }
    throw "Se requiere Python 3.8+ en PATH para empaquetar los artefactos."
}

$Python = Find-Python

if (-not $Version) {
    $manifestPath = Join-Path $ExtensionDir "public\manifest.json"
    $manifest = Get-Content -Path $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
    $Version = [string]$manifest.version
}

Write-Host "[Stood Dub Release] Construyendo artefactos v$Version en $OutDir..." -ForegroundColor Cyan

# Preservar el instalador Linux si ya fue compilado previamente en Linux
$LinuxInstallerName = "stood-dub-installer-v$Version-linux-amd64"
$ExistingLinuxInstaller = Join-Path $OutDir $LinuxInstallerName
$SavedLinuxInstaller = $null

$TempRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("stood-dub-release-" + [System.Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force -Path $TempRoot | Out-Null

try {
    if (Test-Path $ExistingLinuxInstaller) {
        $SavedLinuxInstaller = Join-Path $TempRoot $LinuxInstallerName
        Copy-Item -Force $ExistingLinuxInstaller $SavedLinuxInstaller
        Write-Host "[Stood Dub Release] Conservando instalador Linux existente: $LinuxInstallerName"
    }

    if (Test-Path $OutDir) {
        Remove-Item -Recurse -Force $OutDir
    }
    New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

    if ($SavedLinuxInstaller -and (Test-Path $SavedLinuxInstaller)) {
        Copy-Item -Force $SavedLinuxInstaller (Join-Path $OutDir $LinuxInstallerName)
    }

    # 1. Extensión Chromium (.zip listo para Chrome Web Store)
    Write-Host "[1/4] Validando y empaquetando extensión Chromium..." -ForegroundColor Yellow
    Push-Location $ExtensionDir
    try {
        $tscCmd = Join-Path $ExtensionDir "node_modules\.bin\tsc.cmd"
        if (-not (Test-Path $tscCmd)) {
            Write-Host "[1/4] Instalando dependencias de la extensión para Windows (npm ci)..." -ForegroundColor Yellow
            npm ci
            if ($LASTEXITCODE -ne 0) {
                throw "npm ci falló con código $LASTEXITCODE."
            }
        }
        npm run package
        if ($LASTEXITCODE -ne 0) {
            throw "npm run package falló con código $LASTEXITCODE."
        }
    } finally {
        Pop-Location
    }

    $ExtZipSrc = Join-Path $ExtensionDir "release\stood-dub-extension-v$Version.zip"
    if (-not (Test-Path $ExtZipSrc)) {
        throw "No se encontró el artefacto esperado: $ExtZipSrc"
    }
    $ExtZipDst = Join-Path $OutDir "stood-dub-extension-v$Version.zip"
    Copy-Item -Force $ExtZipSrc $ExtZipDst

    # 2 y 3. Preparar copia limpia del servidor + NeuTTS Mini 1 y generar .tar.gz (Linux) + .zip (Windows)
    Write-Host "[2/4] Preparando servidor + NeuTTS Mini 1 y generando paquetes Linux (.tar.gz) y Windows (.zip)..." -ForegroundColor Yellow

    $StageServerDir = Join-Path $TempRoot "stood-dub-server-v$Version"
    $LinuxTarDst = Join-Path $OutDir "stood-dub-server-v$Version-linux.tar.gz"
    $WindowsZipDst = Join-Path $OutDir "stood-dub-server-v$Version-windows.zip"

    $pyScriptPath = Join-Path $TempRoot "pack_server.py"
    @'
import os
import re
import shutil
import sys
import tarfile
import zipfile
from pathlib import Path

src_dir = Path(sys.argv[1])
dst_dir = Path(sys.argv[2])
android_neutts_dir = Path(sys.argv[3])
linux_tar_path = Path(sys.argv[4])
windows_zip_path = Path(sys.argv[5])
cws_id = os.environ.get("STOOD_PACK_CWS_ID", "").strip()
neutts_env_dir = os.environ.get("STOOD_PACK_NEUTTS_DIR", "").strip()
allow_missing_neutts = os.environ.get("STOOD_PACK_ALLOW_MISSING_NEUTTS", "0").strip() == "1"

NEUTTS_FILES = (
    "neutts-backbone-q8_0.gguf",
    "neutts-decoder-q8_0.gguf",
    "neutts-voice-encoder-q8_0.gguf",
)

EXCLUDE_DIRS = {
    ".venv",
    "benchmarks",
    "__pycache__",
    ".pytest_cache",
    ".mypy_cache",
    ".ruff_cache",
    "out",
    "models",
    ".cache",
    "dist",
    "build",
}
EXCLUDE_EXTS = {".pyc", ".pyo", ".log"}

dst_dir.mkdir(parents=True, exist_ok=True)
for root, dirs, files in os.walk(src_dir):
    rel_root = Path(root).relative_to(src_dir)
    dirs[:] = sorted(
        d
        for d in dirs
        if d not in EXCLUDE_DIRS
        and not d.startswith(".venv")
        and not d.endswith(".egg-info")
    )
    target_root = dst_dir / rel_root
    target_root.mkdir(parents=True, exist_ok=True)
    for name in sorted(files):
        if name in {".DS_Store", "Thumbs.db"} or Path(name).suffix.lower() in EXCLUDE_EXTS:
            continue
        shutil.copy2(Path(root) / name, target_root / name)

# Bundle NeuTTS Mini 1 GGUF files so end users never need Hugging Face auth/login.
neutts_candidates = []
if neutts_env_dir:
    neutts_candidates.append(Path(neutts_env_dir))
neutts_candidates.extend([
    src_dir / "models" / "neutts",
    android_neutts_dir,
])
neutts_source = next(
    (cand for cand in neutts_candidates if cand.is_dir() and all((cand / f).is_file() for f in NEUTTS_FILES)),
    None,
)
if neutts_source is not None:
    bundled_dst = dst_dir / "models" / "neutts"
    bundled_dst.mkdir(parents=True, exist_ok=True)
    for fname in NEUTTS_FILES:
        shutil.copy2(neutts_source / fname, bundled_dst / fname)
    print(f"[Stood Dub Release] Empaquetado NeuTTS Mini 1 desde {neutts_source}")
elif allow_missing_neutts:
    print("[Stood Dub Release] AVISO: NeuTTS Mini 1 no encontrado localmente (-AllowMissingNeutts).", file=sys.stderr)
else:
    raise SystemExit(
        "Error: no se encontraron los 3 archivos GGUF de NeuTTS Mini 1 "
        "(neutts-backbone-q8_0.gguf, neutts-decoder-q8_0.gguf, neutts-voice-encoder-q8_0.gguf) "
        "en -NeuttsDir/STOOD_DUB_NEUTTS_DIR, server/models/neutts ni android/app/src/main/assets/neutts."
    )

# Optionally bake the Chrome Web Store ID into the release packages without touching git files.
if cws_id:
    replacements = [
        (dst_dir / "src" / "stood_dub" / "native_host_register.py", r'DEFAULT_CWS_EXTENSION_ID = "[^"]*"', f'DEFAULT_CWS_EXTENSION_ID = "{cws_id}"'),
        (dst_dir / "scripts" / "install.sh", r'DEFAULT_CWS_EXTENSION_ID="[^"]*"', f'DEFAULT_CWS_EXTENSION_ID="{cws_id}"'),
        (dst_dir / "scripts" / "install.ps1", r'\$DefaultCwsExtensionId = "[^"]*"', f'$DefaultCwsExtensionId = "{cws_id}"'),
    ]
    for path, pattern, repl in replacements:
        if path.is_file():
            content = path.read_text(encoding="utf-8")
            updated = re.sub(pattern, repl, content, count=1)
            path.write_text(updated, encoding="utf-8")

folder_name = dst_dir.name

# Build Linux .tar.gz with POSIX paths, LF line endings for .sh, and +x permissions on scripts/*.sh
with tarfile.open(linux_tar_path, "w:gz", format=tarfile.PAX_FORMAT) as tf:
    for root, dirs, files in os.walk(dst_dir):
        dirs.sort()
        for name in sorted(files):
            full = Path(root) / name
            rel = (Path(folder_name) / full.relative_to(dst_dir)).as_posix()
            info = tf.gettarinfo(str(full), arcname=rel)
            if rel.startswith(f"{folder_name}/scripts/") and rel.endswith(".sh"):
                raw = full.read_bytes().replace(b"\r\n", b"\n")
                info.size = len(raw)
                info.mode = 0o755
                import io
                tf.addfile(info, io.BytesIO(raw))
            else:
                info.mode = 0o644
                with full.open("rb") as f:
                    tf.addfile(info, f)

# Build Windows .zip
with zipfile.ZipFile(windows_zip_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
    for root, dirs, files in os.walk(dst_dir):
        dirs.sort()
        for name in sorted(files):
            full = Path(root) / name
            rel = (Path(folder_name) / full.relative_to(dst_dir)).as_posix()
            zf.write(full, rel)
'@ | Set-Content -Path $pyScriptPath -Encoding UTF8

    $env:STOOD_PACK_CWS_ID = $CwsExtensionId
    $env:STOOD_PACK_NEUTTS_DIR = $NeuttsDir
    $env:STOOD_PACK_ALLOW_MISSING_NEUTTS = if ($AllowMissingNeutts) { "1" } else { "0" }
    $pyArgs = @($Python.Prefix) + @(
        $pyScriptPath,
        $ServerDir,
        $StageServerDir,
        $AndroidNeuttsDir,
        $LinuxTarDst,
        $WindowsZipDst
    )
    try {
        & $Python.Cmd @pyArgs
        if ($LASTEXITCODE -ne 0) {
            throw "Error empaquetando el servidor (exit code $LASTEXITCODE)."
        }
    } finally {
        Remove-Item Env:\STOOD_PACK_CWS_ID, Env:\STOOD_PACK_NEUTTS_DIR, Env:\STOOD_PACK_ALLOW_MISSING_NEUTTS -ErrorAction SilentlyContinue
    }

    # 3. Compilar instalador gráfico Windows (.exe con Go + Fyne)
    $WinInstallerName = "stood-dub-installer-v$Version-windows-amd64.exe"
    $WinInstallerDst = Join-Path $OutDir $WinInstallerName

    if ($SkipInstaller) {
        Write-Host "[3/4] Omitiendo compilación del instalador gráfico Windows (-SkipInstaller)." -ForegroundColor DarkYellow
    } else {
        $goCmd = Get-Command go -ErrorAction SilentlyContinue
        $gccCmd = Get-Command gcc -ErrorAction SilentlyContinue
        if (-not $goCmd -or -not $gccCmd) {
            Write-Host "[3/4] AVISO: 'go' o 'gcc' (MinGW-w64) no encontrados en PATH; se omite $WinInstallerName." -ForegroundColor DarkYellow
            Write-Host "      Para compilarlo en Windows instala: winget install GoLang.Go; winget install BrechtSanders.WinLibs.POSIX.UCRT"
        } else {
            Write-Host "[3/4] Compilando instalador gráfico Windows ($WinInstallerName)..." -ForegroundColor Yellow
            $ldflags = "-H=windowsgui -s -w" +
                " -X github.com/RealHemoglobin/stood/installer/internal/config.AppVersion=$Version" +
                " -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultRepo=$Repo"
            if ($CwsExtensionId) {
                $ldflags += " -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultCWSExtensionID=$CwsExtensionId"
            }
            if ($CwsUrl) {
                $ldflags += " -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultCWSURL=$CwsUrl"
            }

            Push-Location $InstallerDir
            $prevCgo = $env:CGO_ENABLED
            try {
                $env:CGO_ENABLED = "1"
                go vet ./...
                if ($LASTEXITCODE -ne 0) { throw "go vet falló." }
                go test -v ./internal/...
                if ($LASTEXITCODE -ne 0) { throw "go test falló." }
                go build -trimpath -ldflags $ldflags -o $WinInstallerDst ./cmd/stood-dub-installer
                if ($LASTEXITCODE -ne 0) { throw "go build falló." }
            } finally {
                if ($null -eq $prevCgo) {
                    Remove-Item Env:\CGO_ENABLED -ErrorAction SilentlyContinue
                } else {
                    $env:CGO_ENABLED = $prevCgo
                }
                Pop-Location
            }
        }

        # 3b. Cross-compilar instalador gráfico Linux vía WSL si está disponible y preparado
        $wslCmd = Get-Command wsl -ErrorAction SilentlyContinue
        if ($wslCmd) {
            $wslBaseArgs = @()
            if ($WslDistro) { $wslBaseArgs += @("-d", $WslDistro) }

            $wslCheckScriptWin = Join-Path $TempRoot "check_wsl_fyne.sh"
            @'
#!/usr/bin/env bash
GO_BIN="$(command -v go 2>/dev/null || true)"
if [[ -z "$GO_BIN" && -x "$HOME/.local/go/bin/go" ]]; then
  GO_BIN="$HOME/.local/go/bin/go"
fi
[[ -n "$GO_BIN" ]] && command -v gcc >/dev/null 2>&1 && command -v pkg-config >/dev/null 2>&1 && pkg-config --exists gl x11 xkbcommon >/dev/null 2>&1
'@ | ForEach-Object { [System.IO.File]::WriteAllText($wslCheckScriptWin, ($_ -replace "`r`n", "`n"), (New-Object System.Text.UTF8Encoding($false))) }

            $prevEap = $ErrorActionPreference
            $wslReady = $false
            try {
                $ErrorActionPreference = "Continue"
                $wslCheckScriptUnix = (& wsl @wslBaseArgs -- wslpath -a ($wslCheckScriptWin -replace '\\', '/')).Trim()
                & wsl @wslBaseArgs -- bash $wslCheckScriptUnix *> $null
                $wslReady = ($LASTEXITCODE -eq 0)
            } finally {
                $ErrorActionPreference = $prevEap
            }
            if ($wslReady) {
                Write-Host "[3/4] Compilando instalador gráfico Linux ($LinuxInstallerName) vía WSL..." -ForegroundColor Yellow
                $wslInstallerDir = (& wsl @wslBaseArgs -- wslpath -a ($InstallerDir -replace '\\', '/')).Trim()
                $wslOutFile = (& wsl @wslBaseArgs -- wslpath -a ((Join-Path $OutDir $LinuxInstallerName) -replace '\\', '/')).Trim()
                $wslLdflags = "-s -w" +
                    " -X github.com/RealHemoglobin/stood/installer/internal/config.AppVersion=$Version" +
                    " -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultRepo=$Repo"
                if ($CwsExtensionId) {
                    $wslLdflags += " -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultCWSExtensionID=$CwsExtensionId"
                }
                if ($CwsUrl) {
                    $wslLdflags += " -X github.com/RealHemoglobin/stood/installer/internal/config.DefaultCWSURL=$CwsUrl"
                }

                $wslScriptWin = Join-Path $TempRoot "build_linux_installer.sh"
                $wslScriptContent = @"
#!/usr/bin/env bash
set -euo pipefail
GO_BIN="`$(command -v go 2>/dev/null || echo "`$HOME/.local/go/bin/go")"
if [[ ! -x "`$GO_BIN" ]]; then
  echo "Error: no se encontró go en PATH ni en `$HOME/.local/go/bin/go" >&2
  exit 127
fi
cd "$wslInstallerDir"
CGO_ENABLED=1 "`$GO_BIN" build -trimpath -ldflags "$wslLdflags" -o "$wslOutFile" ./cmd/stood-dub-installer
chmod +x "$wslOutFile"
"@
                [System.IO.File]::WriteAllText($wslScriptWin, ($wslScriptContent -replace "`r`n", "`n"), (New-Object System.Text.UTF8Encoding($false)))
                $wslScriptUnix = (& wsl @wslBaseArgs -- wslpath -a ($wslScriptWin -replace '\\', '/')).Trim()
                & wsl @wslBaseArgs -- bash $wslScriptUnix
                if ($LASTEXITCODE -ne 0) {
                    throw "Compilación del instalador Linux vía WSL falló (exit code $LASTEXITCODE)."
                }
            } else {
                Write-Host "[3/4] AVISO: WSL detectado pero sin Go + dependencias Fyne (gl/x11/xkbcommon); se mantiene $LinuxInstallerName si ya existía." -ForegroundColor DarkYellow
                Write-Host "      Para compilar también el binario Linux desde Windows vía WSL, instala en WSL:"
                Write-Host "      sudo apt-get update && sudo apt-get install -y gcc pkg-config libgl1-mesa-dev xorg-dev libxkbcommon-dev (y Go 1.23+)"
            }
        }
    }

    # 4. Generar SHA256SUMS.txt unificado (formato compatible con sha256sum -c)
    Write-Host "[4/4] Generando SHA256SUMS.txt..." -ForegroundColor Yellow
    $orderedCandidates = @(
        "stood-dub-installer-v$Version-windows-amd64.exe",
        "stood-dub-installer-v$Version-linux-amd64",
        "stood-dub-extension-v$Version.zip",
        "stood-dub-server-v$Version-linux.tar.gz",
        "stood-dub-server-v$Version-windows.zip"
    )

    $sumLines = New-Object System.Collections.Generic.List[string]
    foreach ($name in $orderedCandidates) {
        $p = Join-Path $OutDir $name
        if (Test-Path $p) {
            $hash = (Get-FileHash -Path $p -Algorithm SHA256).Hash.ToLowerInvariant()
            $sumLines.Add("$hash  $name")
        }
    }

    $sumsPath = Join-Path $OutDir "SHA256SUMS.txt"
    [System.IO.File]::WriteAllText($sumsPath, (($sumLines -join "`n") + "`n"), (New-Object System.Text.UTF8Encoding($false)))

    Write-Host ""
    Write-Host "[Stood Dub Release] Artefactos generados correctamente en ${OutDir}:" -ForegroundColor Green
    Get-ChildItem $OutDir | Select-Object Name, @{N="SizeMB";E={[math]::Round($_.Length / 1MB, 2)}} | Format-Table -AutoSize
    Write-Host "SHA256SUMS.txt:" -ForegroundColor Cyan
    Get-Content $sumsPath
} finally {
    if (Test-Path $TempRoot) {
        Remove-Item -Recurse -Force $TempRoot -ErrorAction SilentlyContinue
    }
}

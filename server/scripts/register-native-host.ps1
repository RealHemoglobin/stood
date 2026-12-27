[CmdletBinding()]
param(
    [Parameter(Position = 0, ValueFromRemainingArguments = $true)]
    [string[]]$ExtensionId = @(),
    [switch]$Replace,
    [switch]$Unregister,
    [switch]$Status,
    [switch]$Json
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ServerDir = Split-Path -Parent $ScriptDir
$Bin = Join-Path $ServerDir ".venv\Scripts\stood-dub-register-host.exe"
$PythonBin = Join-Path $ServerDir ".venv\Scripts\python.exe"

$cliArgs = @()
if ($Unregister) {
    $cliArgs += "--unregister"
} elseif ($Status) {
    $cliArgs += "--status"
} else {
    foreach ($id in $ExtensionId) {
        if (-not [string]::IsNullOrWhiteSpace($id)) {
            $cliArgs += @("--extension-id", $id)
        }
    }
    if ($Replace) {
        $cliArgs += "--replace"
    }
}
if ($Json) {
    $cliArgs += "--json"
}

if (Test-Path $Bin) {
    & $Bin @cliArgs
    exit $LASTEXITCODE
} elseif (Test-Path $PythonBin) {
    & $PythonBin -m stood_dub.native_host_register @cliArgs
    exit $LASTEXITCODE
} elseif (Get-Command uv -ErrorAction SilentlyContinue) {
    Push-Location $ServerDir
    try {
        & uv run --no-sync stood-dub-register-host @cliArgs
        exit $LASTEXITCODE
    } finally {
        Pop-Location
    }
} else {
    throw "No se encontro el entorno virtual en $ServerDir\.venv. Ejecuta primero server\scripts\install.bat."
}

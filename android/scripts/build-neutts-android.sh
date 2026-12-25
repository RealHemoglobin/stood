#!/usr/bin/env bash
# Compila libneutts.so (neutts.aar con Prefab) para arm64-v8a a partir de neuphonic/neutts
# y deposita los artefactos locales (ignorados en Git) en:
#   - android/app/libs/neutts.aar
#   - android/app/src/main/assets/neutts/neutts-data/
#   - android/app/src/main/assets/neutts/voices/ (voz de prueba + transcripción)
#
# Uso:
#   ./android/scripts/build-neutts-android.sh
#
# Variables opcionales:
#   ANDROID_NDK        Ruta a Android NDK r28+ (obligatorio por alineamiento de 16 KB)
#   ANDROID_HOME       Ruta al Android SDK (para autodetectar NDK y android.jar)
#   NEUTTS_REPO_URL    URL del repositorio (por defecto https://github.com/neuphonic/neutts.git)
#   NEUTTS_REF         Rama/tag/commit opcional a fijar
#   NEUTTS_BUILD_DIR   Directorio temporal de trabajo (por defecto android/.neutts-build)
#   ANDROID_ABI        ABI objetivo (por defecto arm64-v8a)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

REPO_URL="${NEUTTS_REPO_URL:-https://github.com/neuphonic/neutts.git}"
NEUTTS_REF="${NEUTTS_REF:-}"
BUILD_DIR="${NEUTTS_BUILD_DIR:-$ANDROID_DIR/.neutts-build}"
SRC_DIR="$BUILD_DIR/neutts"
OUT_DIR="$BUILD_DIR/dist-android"
TARGET_ABI="${ANDROID_ABI:-arm64-v8a}"

LIBS_DIR="$ANDROID_DIR/app/libs"
ASSETS_DIR="$ANDROID_DIR/app/src/main/assets/neutts"

die() {
    printf 'build-neutts-android.sh: %s\n' "$*" >&2
    exit 1
}

log() {
    printf '==> %s\n' "$*"
}

check_command() {
    command -v "$1" >/dev/null 2>&1 || die "falta el comando requerido: $1"
}

check_ndk() {
    local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
    local ndk="${ANDROID_NDK:-${ANDROID_NDK_HOME:-}}"

    if [[ -z "$ndk" && -d "$sdk/ndk" ]]; then
        # Prioriza la versión más alta instalada en $ANDROID_HOME/ndk/
        local latest
        latest="$(ls -1 "$sdk/ndk" 2>/dev/null | sort -V | tail -n 1 || true)"
        if [[ -n "$latest" ]]; then
            ndk="$sdk/ndk/$latest"
        fi
    fi

    [[ -n "$ndk" && -f "$ndk/source.properties" ]] || {
        die "no se encontró Android NDK. Configura ANDROID_NDK o instala NDK r28+:
  sdkmanager \"ndk;28.2.13676358\""
    }

    local major
    major="$(sed -n 's/^Pkg.Revision *= *\([0-9]*\).*/\1/p' "$ndk/source.properties")"
    if [[ -z "$major" || "$major" -lt 28 ]]; then
        die "NDK detectado en $ndk es r${major:-?}. neuphonic/neutts requiere NDK r28 o superior (páginas de 16 KB).
Instálalo con:
  \$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager \"ndk;28.2.13676358\"
(o en Android CLI: \"ndk/28.2.13676358\") y vuelve a ejecutar este script."
    fi

    export ANDROID_NDK="$ndk"
    export ANDROID_HOME="$sdk"
    log "Usando Android NDK r$major ($ANDROID_NDK)"
}

for cmd in git cmake javac make curl zip unzip python3; do
    check_command "$cmd"
done
check_ndk

mkdir -p "$BUILD_DIR"

if [[ ! -d "$SRC_DIR/.git" ]]; then
    log "Clonando neuphonic/neutts (con submódulos ggml)..."
    git clone --depth 1 --recurse-submodules --shallow-submodules "$REPO_URL" "$SRC_DIR"
else
    log "Repositorio local detectado en $SRC_DIR"
fi

if [[ -n "$NEUTTS_REF" ]]; then
    log "Fijando referencia $NEUTTS_REF..."
    git -C "$SRC_DIR" fetch --depth 1 origin "$NEUTTS_REF"
    git -C "$SRC_DIR" checkout "$NEUTTS_REF"
    git -C "$SRC_DIR" submodule update --init --recursive --depth 1
fi

# Desactivar telemetría en la compilación nativa (política Local-First de Stood)
export NEUTTS_TELEMETRY_DEFAULT=-1
export NEUTTS_TELEMETRY_URL=""

log "Compilando neutts.aar para $TARGET_ABI (sin telemetría)..."
"$SRC_DIR/runtime/scripts/build_android.sh" \
    --abi "$TARGET_ABI" \
    --out "$OUT_DIR"

[[ -f "$OUT_DIR/neutts.aar" ]] || die "no se generó $OUT_DIR/neutts.aar"
[[ -d "$OUT_DIR/neutts-data" ]] || die "no se generó $OUT_DIR/neutts-data"

mkdir -p "$LIBS_DIR" "$ASSETS_DIR"
cp "$OUT_DIR/neutts.aar" "$LIBS_DIR/neutts.aar"

rm -rf "$ASSETS_DIR/neutts-data"
cp -R "$OUT_DIR/neutts-data" "$ASSETS_DIR/neutts-data"

# Copiar voces de referencia ligeras incluidas en el repositorio para pruebas locales
if [[ -d "$SRC_DIR/neutts/voices" ]]; then
    rm -rf "$ASSETS_DIR/voices"
    mkdir -p "$ASSETS_DIR/voices"
    cp "$SRC_DIR/neutts/voices/carmen.mtv" "$ASSETS_DIR/voices/" 2>/dev/null || true
    cp "$SRC_DIR/neutts/voices/amelia.mtv" "$ASSETS_DIR/voices/" 2>/dev/null || true
fi

log "Listo:"
log "  - $LIBS_DIR/neutts.aar ($(du -h "$LIBS_DIR/neutts.aar" | cut -f1))"
log "  - $ASSETS_DIR/neutts-data/"
log "  - $ASSETS_DIR/voices/"
log "Recuerda colocar los pesos de neuphonic/neutts-mini-1 (neutts-backbone-q8_0.gguf y neutts-decoder-q8_0.gguf)"
log "en $ASSETS_DIR/ (o subirlos vía adb push a filesDir/neutts/)."

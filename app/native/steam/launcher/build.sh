#!/usr/bin/env bash
# Build the Windows x64 Steam host into a caller-owned output directory.
# Normal Gradle builds package only steam.exe from generated assets.
# Optional diagnostics include a 32-bit host and interface probes in a separate directory.
set -euo pipefail
export LC_ALL=C TZ=UTC SOURCE_DATE_EPOCH=1
HERE="$(cd "$(dirname "$0")" && pwd -P)"

CXX="${CXX:-x86_64-w64-mingw32-g++-posix}"
STRIP="${STRIP:-x86_64-w64-mingw32-strip}"
OBJDUMP="${OBJDUMP:-x86_64-w64-mingw32-objdump}"

if [[ "${1:-}" == "--compiler-version" ]]; then
    command -v "$CXX"
    "$CXX" --version
    "$CXX" -dumpmachine
    command -v "$STRIP"
    "$STRIP" --version
    command -v "$OBJDUMP"
    "$OBJDUMP" --version
    exit 0
fi

if [[ $# -lt 1 || $# -gt 2 || ( $# -eq 2 && "$2" != "--diagnostics" ) ]]; then
    echo "Usage: $0 <output-directory> [--diagnostics]" >&2
    exit 2
fi
mkdir -p -- "$1"
OUT="$(cd -- "$1" && pwd -P)"
cd "$HERE"
stage="$(mktemp -d "$OUT/.launcher-XXXXXX")"
trap 'rm -rf -- "$stage"' EXIT

compile_host() {
    local compiler="$1" strip="$2" output="$3" build_id
    # Keep a meaningful diagnostic stamp without embedding the wall-clock time.
    build_id="$({
        "$compiler" --version
        "$compiler" -dumpmachine
        "$strip" --version
        sha256sum build.sh src/main.cpp clean_shutdown.cpp
        find . -type f \( -name '*.h' -o -name '*.hpp' \) -print0 | sort -z | xargs -0 sha256sum
    } | sha256sum | cut -d ' ' -f1)"
    "$compiler" -std=c++17 -O2 -Wall -Wextra -Wno-unused-parameter \
        "-DWINLITE_LAUNCHER_BUILD_ID=\"$build_id\"" \
        -static -static-libgcc -static-libstdc++ \
        -Wl,--subsystem,windows -Wl,--no-insert-timestamp -I. \
        -o "$output" src/main.cpp clean_shutdown.cpp \
        -ladvapi32 -lkernel32 -luser32 -lws2_32
    "$strip" "$output"
}

compile_host "$CXX" "$STRIP" "$stage/steam.exe"
# Validate the actual stripped PE, not just the compiler's exit code.
headers="$("$OBJDUMP" -f -p "$stage/steam.exe")"
grep -q 'file format pei-x86-64' <<< "$headers"
grep -q 'Windows GUI' <<< "$headers"
grep -q 'DLL Name: msvcrt.dll' <<< "$headers"
if grep -Ei 'DLL Name: (libgcc|libstdc\+\+|libwinpthread)' <<< "$headers"; then
    echo "Steam launcher unexpectedly depends on a MinGW runtime DLL" >&2
    exit 1
fi
mv -f -- "$stage/steam.exe" "$OUT/steam.exe"
echo "Built: $OUT/steam.exe ($(stat -c '%s' "$OUT/steam.exe") bytes)"

if [[ "${2:-}" != "--diagnostics" ]]; then exit 0; fi

CXX32="${CXX32:-i686-w64-mingw32-g++-posix}"
STRIP32="${STRIP32:-i686-w64-mingw32-strip}"
build_probe() {
    local compiler="$1" strip="$2" output="$3"
    "$compiler" -std=c++17 -O2 -Wall -Wextra -Wno-unused-parameter \
        -static -static-libgcc -static-libstdc++ -Wl,--no-insert-timestamp -I. \
        -o "$output" src/iface_probe.cpp -lkernel32 -lcrypt32 -liphlpapi
    "$strip" "$output"
}

build_probe "$CXX" "$STRIP" "$stage/winlite-iface-probe.exe"
mv -f -- "$stage/winlite-iface-probe.exe" "$OUT/"
if command -v "$CXX32" >/dev/null 2>&1; then
    compile_host "$CXX32" "$STRIP32" "$stage/steam32.exe"
    build_probe "$CXX32" "$STRIP32" "$stage/winlite-iface-probe32.exe"
    mv -f -- "$stage/steam32.exe" "$stage/winlite-iface-probe32.exe" "$OUT/"
else
    echo "Skipped 32-bit diagnostics: $CXX32 not installed"
fi

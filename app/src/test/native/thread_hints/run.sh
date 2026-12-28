#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
src="$PWD/app/native"
test -f "$src/cpu/thread_worker.cpp" || { echo "Run from the WinNext repository root." >&2; exit 2; }
tmp="$(mktemp -d "$PWD/.thread-hints.XXXXXXXX")"
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
# Isolate the actual inline X11 method from Android-only header dependencies.
sed -n '/^    int HintsFpsLimit() const {/,/^    }/p' "$src/x11/include/native_screen.h" > limit.inc
test -s limit.inc
"${CXX:-g++}" -std=c++20 -O1 -Wall -Wextra -pthread -fsanitize=undefined -fno-sanitize-recover=all \
    -Wl,--wrap=opendir -I"$tmp" -I"$src" -I"$src/core" "$here/check.cpp" \
    "$src"/cpu/{thread_scanner,thread_affinity,cpu_topology,thread_placement,thread_hints}.cpp \
    "$src/core/process/process_runtime.cpp" "$src/platform/adpf_api.cpp" -ldl -o check
./check

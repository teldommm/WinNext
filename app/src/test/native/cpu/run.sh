#!/usr/bin/env bash
set -eu
here="$(cd "$(dirname "$0")" && pwd)"
src="$PWD/app/native"
test -f "$src/cpu/thread_placement.cpp" || { echo "Run from the WinNext repository root." >&2; exit 2; }
tmp="$(mktemp -d "$PWD/.placement.XXXXXXXX")"
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
flags=()
if [[ "${SANITIZE:-0}" == 1 ]]; then flags=(-fsanitize=undefined -fno-sanitize-recover=all); fi
"${CXX:-g++}" -std=c++20 "${flags[@]}" -O1 -g -Wall -Wextra -pthread -I"$src" -I"$src/core" \
    "$here/check.cpp" "$src"/cpu/{thread_scanner,thread_affinity,cpu_topology,thread_placement}.cpp \
    "$src/core/process/process_runtime.cpp" -ldl -o check
./check "$@"

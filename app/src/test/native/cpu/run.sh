#!/usr/bin/env bash
set -eu
tmp=$(mktemp -d "$PWD/.cpu-test.XXXXXXXX")
trap 'rm -rf "$tmp"' EXIT
src=app/native
"${CXX:-g++}" -std=c++20 -Wall -Wextra -fno-access-control "$@" -I"$src" -I"$src/core" \
    app/src/test/native/cpu/placement.cpp "$src"/cpu/{thread_scanner,thread_affinity,cpu_topology,thread_placement}.cpp \
    "$src/core/process/process_runtime.cpp" -ldl -pthread -o "$tmp/check"
"$tmp/check"

#!/bin/bash
set -euo pipefail

source_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"

for abi in arm64 armhf; do
    if [[ "$abi" == arm64 ]]; then
        build_dir="$source_dir/build64"
    else
        build_dir="$source_dir/build"
    fi
    cmake -S "$source_dir" -B "$build_dir" -DCMAKE_TOOLCHAIN_FILE="$source_dir/cross-$abi.cmake"
    cmake --build "$build_dir" --parallel 8
done

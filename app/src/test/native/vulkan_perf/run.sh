#!/usr/bin/env bash
# Run from WinNext root. No Android SDK required.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
src="$PWD/app/native"
test -f "$src/renderer/hint/perf_hint.cpp" || { echo "Run from the WinNext root." >&2; exit 2; }
tmp="$(mktemp -d "$PWD/.vulkan-perf.XXXXXXXX")"
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
sed -n '/^void VulkanRendererContext::setPerfFrameRates(/,/^}/p' "$src/renderer/VulkanRendererContext.cpp" > target.inc
sed -n '/^void NativeScreen::UpdateFpsLimit(/,/^}/p' "$src/x11/src/native_screen.cpp" > limit.inc
sed -n '/^    int HintsFpsLimit() const {/,/^    }/p' "$src/x11/include/native_screen.h" > hints.inc
sed -n '/^void NativeScreen::SetHintsDxvkLimit(/,/^}/p' "$src/x11/src/native_screen.cpp" > dxvk.inc
sed -n '/^int NativeScreen::GetProducerFpsLimit(/,/^}/p' "$src/x11/src/native_screen.cpp" > producer.inc
for file in *.inc; do test -s "$file"; done
grep -q 'limit = HintsFpsLimit();' "$src/x11/src/native_screen.cpp"
mkdir incomplete
flags=(-std=c++20 -Wall -Wextra -O2 -pthread -fsanitize=undefined -fno-sanitize-recover=all)
for mode in normal incomplete; do
    path="$tmp"; extra=()
    if [ "$mode" = incomplete ]; then path="$tmp/incomplete"; extra=(-DNO_UPDATE); fi
    "${CXX:-g++}" "${flags[@]}" -fPIC -shared "${extra[@]}" "$here/fake.cpp" -o "$path/libandroid.so"
done
"${CXX:-g++}" "${flags[@]}" -I"$src/renderer/hint" -I"$tmp" -I"$here" -I"$src" "$here/check.cpp" \
    "$src/renderer/hint/perf_hint.cpp" "$src/platform/adpf_api.cpp" -L"$tmp" -landroid -ldl -o check
LD_LIBRARY_PATH="$tmp/incomplete" ./check incomplete
LD_LIBRARY_PATH="$tmp" ./check

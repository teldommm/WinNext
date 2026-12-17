#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
export UBSAN_OPTIONS=halt_on_error=1

c++ -std=c++20 -Wall -Wextra -Werror -fsanitize=undefined -pthread \
  -Icore/engine -Iapp/src/main/cpp \
  core/tests/preparation_test.cpp core/engine/wine/wine_prefix.cpp \
  core/engine/graphics/graphics_config.cpp core/engine/launch/launch_engine.cpp \
  core/engine/launch/gamepad_mode.cpp core/engine/launch/guest_launcher.cpp core/engine/container/container_rules.cpp \
  core/engine/session/game_session.cpp core/engine/process/process_runtime.cpp \
  app/src/main/cpp/platform/owned_descriptor.cpp -ldl -o "$work/preparation"
"$work/preparation"
echo "Core preparation tests passed"
c++ -std=c++20 -pthread -fsanitize=undefined app/src/main/cpp/winlite-xinput/tests/host_test.cpp -o "$work/xinput"
"$work/xinput"

#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
export UBSAN_OPTIONS=halt_on_error=1

c++ -std=c++20 -Wall -Wextra -Werror -fsanitize=undefined -pthread \
  -Iapp/native/core -Iapp/native \
  tools/tests/preparation_test.cpp app/native/core/wine/wine_prefix.cpp \
  app/native/core/graphics/graphics_config.cpp app/native/core/launch/launch_engine.cpp \
  app/native/core/launch/gamepad_mode.cpp app/native/core/launch/guest_launcher.cpp app/native/core/container/container_rules.cpp \
  app/native/core/session/game_session.cpp app/native/core/process/process_runtime.cpp \
  app/native/platform/owned_descriptor.cpp -ldl -o "$work/preparation"
"$work/preparation"
echo "Core preparation tests passed"
c++ -std=c++20 -pthread -fsanitize=undefined app/native/winlite-xinput/tests/host_test.cpp -o "$work/xinput"
"$work/xinput"

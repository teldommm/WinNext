#!/bin/sh
# Removes files replaced by the WinLite Core refactor. Run from the repository root
# after extracting the overlay archive.
set -eu
root=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
for required in core/bridge/kotlin/SessionBridge.kt core/engine/launch/preparation_plan.h core/engine/session/shutdown_sequence.h core/CMakeLists.txt core/engine/session/game_session.cpp core/bridge/game_session_jni.cpp
do
  if [ ! -f "$root/$required" ]; then
    echo "Missing $required. Extract the complete overlay first." >&2
    exit 1
  fi
done
for file in \
  core/bridge/preparation_plan_jni.cpp \
  core/bridge/session_shutdown_jni.cpp \
  core/engine/session/shutdown_sequence.cpp \
  core/engine/launch/preparation_plan.cpp \
  app/kotlin/wl/SessionState.kt \
  app/native/CMakeLists.txt \
  app/native/bridge/audio_settings_jni.cpp \
  app/native/bridge/companion_jni.cpp \
  app/native/bridge/component_lifecycle_jni.cpp \
  app/native/bridge/container_rules_jni.cpp \
  app/native/bridge/game_session_jni.cpp \
  app/native/bridge/gamepad_mode_jni.cpp \
  app/native/bridge/graphics_jni.cpp \
  app/native/bridge/guest_launcher_jni.cpp \
  app/native/bridge/launch_environment_jni.cpp \
  app/native/bridge/launch_policy_jni.cpp \
  app/native/bridge/preparation_plan_jni.cpp \
  app/native/bridge/process_jni.cpp \
  app/native/bridge/process_supervisor_jni.cpp \
  app/native/bridge/runtime_selection_jni.cpp \
  app/native/bridge/save_manager_jni.cpp \
  app/native/bridge/save_rules_jni.cpp \
  app/native/bridge/session_shutdown_jni.cpp \
  app/native/bridge/session_state_jni.cpp \
  app/native/bridge/wine_prefix_jni.cpp \
  app/native/common/component_kind.h \
  app/native/common/entries.h \
  app/native/common/jni_chars.h \
  app/native/container/container_rules.cpp \
  app/native/container/container_rules.h \
  app/native/graphics/graphics_config.cpp \
  app/native/graphics/graphics_config.h \
  app/native/launch/audio_settings.cpp \
  app/native/launch/audio_settings.h \
  app/native/launch/companion.cpp \
  app/native/launch/companion.h \
  app/native/launch/gamepad_mode.cpp \
  app/native/launch/gamepad_mode.h \
  app/native/launch/guest_launcher.cpp \
  app/native/launch/guest_launcher.h \
  app/native/launch/launch_engine.cpp \
  app/native/launch/launch_engine.h \
  app/native/launch/launch_policy.cpp \
  app/native/launch/launch_policy.h \
  app/native/launch/preparation_plan.cpp \
  app/native/launch/preparation_plan.h \
  app/native/launch/runtime_selection.cpp \
  app/native/launch/runtime_selection.h \
  app/native/launch/translator_presets.cpp \
  app/native/launch/translator_presets.h \
  app/native/process/pipeline_cache.h \
  app/native/process/proc_reader.h \
  app/native/process/process_identity.h \
  app/native/process/process_runtime.cpp \
  app/native/process/process_runtime.h \
  app/native/process/supervisor.cpp \
  app/native/process/supervisor.h \
  app/native/save/save_manager.cpp \
  app/native/save/save_manager.h \
  app/native/save/save_rules.cpp \
  app/native/save/save_rules.h \
  app/native/session/component_lifecycle.cpp \
  app/native/session/component_lifecycle.h \
  app/native/session/game_session.cpp \
  app/native/session/game_session.h \
  app/native/session/session_state.cpp \
  app/native/session/session_state.h \
  app/native/session/shutdown_sequence.cpp \
  app/native/session/shutdown_sequence.h \
  app/native/wine/wine_prefix.cpp \
  app/native/wine/wine_prefix.h \
  app/src/main/cpp/winlator/process/process_runtime.cpp \
  app/src/main/cpp/winlator/process/process_runtime.h \
  app/src/main/cpp/winlator/process/proc_reader.h \
  app/src/main/cpp/winlator/process/pipeline_cache.h \
  app/src/main/cpp/winlator/process/supervisor.cpp \
  app/src/main/cpp/winlator/process/process_jni.cpp \
  app/src/main/java/com/winlator/cmod/contentdialog/WineD3DConfig.kt \
  app/native/launch/launch_environment.cpp \
  app/native/process/process_jni.cpp
do
  if [ -e "$root/$file" ]; then
    rm -f -- "$root/$file"
    echo "Removed $file"
  fi
done
rmdir "$root/app/src/main/cpp/winlator/process" 2>/dev/null || true

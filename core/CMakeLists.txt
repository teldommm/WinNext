add_library(winlite_core SHARED
    engine/launch/launch_engine.cpp
    bridge/launch_environment_jni.cpp
    engine/launch/translator_presets.cpp
    engine/launch/runtime_selection.cpp
    engine/launch/audio_settings.cpp
    engine/launch/gamepad_mode.cpp
    engine/launch/launch_policy.cpp
    engine/launch/companion.cpp
    engine/launch/guest_launcher.cpp
    engine/session/game_session.cpp
    engine/session/component_lifecycle.cpp
    engine/process/process_runtime.cpp
    engine/process/supervisor.cpp
    bridge/process_jni.cpp
    engine/graphics/graphics_config.cpp
    engine/wine/wine_prefix.cpp
    engine/save/save_rules.cpp
    engine/save/save_manager.cpp
    engine/container/container_rules.cpp
    bridge/graphics_jni.cpp
    bridge/wine_prefix_jni.cpp
    bridge/runtime_selection_jni.cpp
    bridge/audio_settings_jni.cpp
    bridge/gamepad_mode_jni.cpp
    bridge/save_rules_jni.cpp
    bridge/save_manager_jni.cpp
    bridge/container_rules_jni.cpp
    bridge/component_lifecycle_jni.cpp
    bridge/launch_policy_jni.cpp
    bridge/companion_jni.cpp
    bridge/guest_launcher_jni.cpp
    bridge/game_session_jni.cpp
    bridge/process_supervisor_jni.cpp
)

target_compile_features(winlite_core PRIVATE cxx_std_20)
target_compile_definitions(winlite_core PRIVATE WINLITE_CORE=1)
target_include_directories(winlite_core PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/engine)
target_include_directories(winlite_core PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../app/src/main/cpp)
target_compile_options(winlite_core PRIVATE -Wall -Wextra -Wno-unused-parameter)
target_link_libraries(winlite_core PRIVATE winlite_descriptor winlite_files dl)

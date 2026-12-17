add_library(winlite_core SHARED
    launch/launch_engine.cpp
    ../jni/launch_environment_jni.cpp
    launch/translator_presets.cpp
    launch/runtime_selection.cpp
    launch/audio_settings.cpp
    launch/gamepad_mode.cpp
    launch/launch_policy.cpp
    launch/companion.cpp
    launch/guest_launcher.cpp
    session/game_session.cpp
    session/component_lifecycle.cpp
    process/process_runtime.cpp
    process/supervisor.cpp
    ../jni/process_jni.cpp
    graphics/graphics_config.cpp
    wine/wine_prefix.cpp
    save/save_rules.cpp
    save/save_manager.cpp
    container/container_rules.cpp
    ../jni/graphics_jni.cpp
    ../jni/wine_prefix_jni.cpp
    ../jni/runtime_selection_jni.cpp
    ../jni/audio_settings_jni.cpp
    ../jni/save_rules_jni.cpp
    ../jni/save_manager_jni.cpp
    ../jni/container_rules_jni.cpp
    ../jni/component_lifecycle_jni.cpp
    ../jni/launch_policy_jni.cpp
    ../jni/companion_jni.cpp
    ../jni/guest_launcher_jni.cpp
    ../jni/game_session_jni.cpp
    ../jni/process_supervisor_jni.cpp
)

target_compile_features(winlite_core PRIVATE cxx_std_20)
target_compile_definitions(winlite_core PRIVATE WINLITE_CORE=1)
target_include_directories(winlite_core PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}")
target_include_directories(winlite_core PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/..")
target_compile_options(winlite_core PRIVATE -Wall -Wextra -Wno-unused-parameter)
target_link_libraries(winlite_core PRIVATE winlite_descriptor winlite_files dl)

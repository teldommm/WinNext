target_sources(winlite_core PRIVATE
    launch/launch_engine.cpp
    launch/launch_environment_jni.cpp
    launch/translator_presets.cpp
    launch/runtime_selection.cpp
    launch/gamepad_mode.cpp
    launch/launch_policy.cpp
    launch/companion.cpp
    launch/guest_launcher.cpp
    session/game_session.cpp
    session/component_lifecycle.cpp
    process/process_runtime.cpp
    process/supervisor.cpp
    process/process_jni.cpp
    container/container_rules.cpp
    launch/runtime_selection_jni.cpp
    container/container_rules_jni.cpp
    session/component_lifecycle_jni.cpp
    launch/launch_policy_jni.cpp
    launch/companion_jni.cpp
    launch/guest_launcher_jni.cpp
    session/game_session_jni.cpp
    process/process_supervisor_jni.cpp
)

target_compile_features(winlite_core PRIVATE cxx_std_20)
target_compile_definitions(winlite_core PRIVATE WINLITE_CORE=1)
target_include_directories(winlite_core PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}")
target_include_directories(winlite_core PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/..")
target_compile_options(winlite_core PRIVATE -Wall -Wextra -Wno-unused-parameter)
target_link_libraries(winlite_core PRIVATE winlite_descriptor winlite_files dl)

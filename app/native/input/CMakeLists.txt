add_subdirectory(fakeinput)

target_sources(winlite_x11 PRIVATE
    runtime/input_runtime.cpp
    input_jni.cpp
)

target_sources(winlite_platform PRIVATE
    xinput/host/direct_xinput.cpp
    xinput/host/xinput_install.cpp
    gamepad/gamepad_writer.cpp
)

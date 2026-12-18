file(GLOB CORE_SOURCES CONFIGURE_DEPENDS core/*.cpp core/io/*.cpp core/cursor/*.cpp)
add_library(x11_server SHARED
    ${CORE_SOURCES}
    base/diagnostics.cpp
    src/native_compat.cpp
    src/native_drawable.cpp
    src/native_extensions.cpp
    src/native_glx.cpp
    src/native_jni.cpp
    src/native_randr.cpp
    src/native_renderer.cpp
    src/native_screen.cpp
    src/native_xinput.cpp
)
target_compile_features(x11_server PRIVATE cxx_std_20)
target_compile_definitions(x11_server PRIVATE FMT_HEADER_ONLY=1 NATIVE_X11_ENABLED=1)
target_include_directories(x11_server PRIVATE
    . include ../third_party/xorg ../third_party/fmt/include
    ..
)
target_compile_options(x11_server PRIVATE
    "$<$<COMPILE_LANGUAGE:CXX>:-include;${CMAKE_CURRENT_SOURCE_DIR}/include/common.h>"
    -Wall -Wextra -Wno-unused-parameter -Wno-missing-field-initializers -fvisibility=hidden
)
target_link_libraries(x11_server PRIVATE guest_runtime owned_descriptor android log vulkan adrenotools dl atomic)

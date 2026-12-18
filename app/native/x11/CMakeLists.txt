file(GLOB CORE_SOURCES CONFIGURE_DEPENDS core/*.cpp core/io/*.cpp core/cursor/*.cpp)
add_library(winlite_x11 SHARED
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
target_compile_features(winlite_x11 PRIVATE cxx_std_20)
target_compile_definitions(winlite_x11 PRIVATE FMT_HEADER_ONLY=1 WINLITE_NATIVE_X11=1)
target_include_directories(winlite_x11 PRIVATE
    . include ../third_party/xorg ../third_party/fmt/include
    ..
)
target_compile_options(winlite_x11 PRIVATE
    "$<$<COMPILE_LANGUAGE:CXX>:-include;${CMAKE_CURRENT_SOURCE_DIR}/include/common.h>"
    -Wall -Wextra -Wno-unused-parameter -Wno-missing-field-initializers -fvisibility=hidden
)
target_link_libraries(winlite_x11 PRIVATE winlite_core winlite_descriptor android log vulkan adrenotools dl atomic)

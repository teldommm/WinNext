file(GLOB CORE_SOURCES CONFIGURE_DEPENDS core/*.cpp core/io/*.cpp core/cursor/*.cpp)
add_library(winlite_x11 SHARED
    ${CORE_SOURCES}
    ../renderer/vulkan/VulkanRendererContext.cpp
    ../renderer/vulkan/VulkanRendererFilters.cpp
    ../renderer/vulkan/VulkanRendererLsfg.cpp
    ../renderer/vulkan/vk_dispatch.c
    ../renderer/lsfg/lsfg_dll.cpp
    ../renderer/lsfg/lsfg_jni.cpp
    ../renderer/lsfg/lsfg_common.cpp
    ../renderer/lsfg/lsfg_shaders.cpp
    ../renderer/lsfg/lsfg_mipmaps.cpp
    ../renderer/lsfg/lsfg_generate.cpp
    ../renderer/lsfg/lsfg_alpha.cpp
    ../renderer/lsfg/lsfg_beta.cpp
    ../renderer/lsfg/lsfg_gamma.cpp
    ../renderer/lsfg/lsfg_delta.cpp
    ../renderer/lsfg/lsfg_chain.cpp
    ../renderer/lsfg/lsfg_pacer.cpp
    ../renderer/lsfg/vkr_lsfg.cpp
    ../renderer/perf_hint.cpp
    ../core/cpu/thread_affinity.cpp
    ../core/cpu/thread_scanner.cpp
    ../core/cpu/thread_placement.cpp
    ../core/cpu/thread_hints.cpp
    ../jni/thread_controller_jni.cpp
    ../core/cpu/thread_worker.cpp
    ../jni/input_runtime.cpp
    ../jni/wine_jni.cpp
    ../jni/input_jni.cpp
    ../metrics/sampler.cpp
    ../metrics/kgsl.cpp
    ../jni/metrics_jni.cpp
    base/diagnostics.cpp
    src/native_compat.cpp
    src/native_drawable.cpp
    src/native_extensions.cpp
    src/native_glx.cpp
    ../jni/native_jni.cpp
    ../jni/sysv_server_jni.cpp
    src/native_randr.cpp
    src/native_renderer.cpp
    src/native_screen.cpp
    src/native_xinput.cpp
)
add_dependencies(winlite_x11 winlite_vulkan_shaders)
target_compile_features(winlite_x11 PRIVATE cxx_std_20)
target_compile_definitions(winlite_x11 PRIVATE FMT_HEADER_ONLY=1 WINLITE_NATIVE_X11=1)
target_include_directories(winlite_x11 PRIVATE
    . include ../third_party/xorg ../third_party/fmt/include
    .. ../renderer/vulkan
    "${PROJECT_BINARY_DIR}/renderer/vulkan"
)
target_compile_options(winlite_x11 PRIVATE
    "$<$<COMPILE_LANGUAGE:CXX>:-include;${CMAKE_CURRENT_SOURCE_DIR}/include/common.h>"
    -Wall -Wextra -Wno-unused-parameter -Wno-missing-field-initializers -fvisibility=hidden
)
target_link_libraries(winlite_x11 PRIVATE winlite_core winlite_descriptor android log vulkan adrenotools dl atomic lsfg_dxbc)

cmake_minimum_required(VERSION 3.22.1)

project(WinNext)

# Guest Vulkan layer, loaded by the Wine runtime's Vulkan loader.
add_library(VkLayer_vulkan_pacer SHARED vulkan_pacer/pacer_layer.cpp)
target_compile_features(VkLayer_vulkan_pacer PRIVATE cxx_std_17)
target_compile_options(VkLayer_vulkan_pacer PRIVATE -Wall -Wextra -fvisibility=hidden)
# Keep the loader entry points bound to this layer when libvulkan is already loaded.
target_link_options(VkLayer_vulkan_pacer PRIVATE -Wl,-Bsymbolic-functions -Wl,--exclude-libs,ALL)

set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O2 -Wno-unused-function -Wimplicit-function-declaration")

# Vendored Android driver loader sources:
# https://github.com/Pipetto-crypto/libadrenotools/tree/8483dfdaa2abf97ee89ad0e5f337e7b508550c6b
# https://github.com/Pipetto-crypto/liblinkernsbypass/tree/b10d48548d608dfca38ffc449d0350335b2f3737
set_property(DIRECTORY APPEND PROPERTY COMPILE_OPTIONS
        -Wno-missing-designated-field-initializers -Wno-format-truncation)
add_subdirectory(third_party/adrenotools)
set_property(DIRECTORY PROPERTY COMPILE_OPTIONS "")

include(owned_descriptor.cmake)

# The file engine is built first: WinLite Core reuses its save ZIP implementation
# through the C++ save_archive API.
add_subdirectory(files)

# WinLite Core is an independent C++20 library: session, launch environment and
# guest process control have no dependency on the X11 library.
add_subdirectory(core)

add_library(winlite_platform SHARED
        graphics/vulkan_info.cpp
        input/direct_xinput.cpp
        input/xinput_install.cpp
        input/gamepad_writer.cpp
        graphics/gpu_turbo.c
)

target_compile_features(winlite_platform PRIVATE cxx_std_20)
target_include_directories(winlite_platform PRIVATE ipc)

# JNI entry points have a fixed (env, obj) signature, so unused parameters are expected.
target_compile_options(winlite_platform PRIVATE -Wall -Wextra -Wno-unused-parameter)

target_link_libraries(winlite_platform PRIVATE winlite_descriptor adrenotools liblzma android dl m log)

target_link_options(winlite_platform PRIVATE -Wl,--gc-sections)

# Add Fake Input library for controller emulation (loaded via LD_PRELOAD)
add_library(fakeinput SHARED
        input/fakeinput.cpp
)

target_compile_options(fakeinput PRIVATE -Wall -Wextra -fvisibility=hidden)

target_link_libraries(fakeinput
        log
        dl
)

# Force SSBS: keeps PSTATE.SSBS set across Wine's signal returns on arm64ec layers that were not
# rebuilt with the SSBS fix (loaded via LD_PRELOAD when the container/game toggle is on).
# sigaction/signal/bsd_signal must stay default-visible, so no -fvisibility=hidden here.
add_library(ssbs SHARED
        core/cpu/ssbs_adapter.c
)

target_compile_options(ssbs PRIVATE -Wall -Wextra)

target_link_libraries(ssbs
        dl
)

# Vulkan shader and renderer sources for the WinLite X11 JNI library.
set(VULKAN_RENDERER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/renderer/vulkan)

# Shaders live in their own folder and are compiled to SPIR-V headers at build time
# (glslangValidator); the renderer includes the generated <base>.h from the build directory.
set(VULKAN_SHADER_DIR ${VULKAN_RENDERER_DIR}/shaders)
set(VULKAN_SHADER_HEADERS "")

# vulkan_shader(<source in shaders/> <base name> [USES_POSTFX] [EXTRA_ARGS <flags...>])
#   -> ${CMAKE_CURRENT_BINARY_DIR}/<base>.h defining the array <base>_code.
# USES_POSTFX: the shader #includes postfx_common.glsl, so it is rebuilt when that changes.
# EXTRA_ARGS: extra glslangValidator flags, e.g. -DBL_HALF to build the mediump
#   (fp16 RelaxedPrecision) variant of the same source next to the fp32 one.
function(vulkan_shader SOURCE BASE)
    cmake_parse_arguments(ARG "USES_POSTFX" "" "EXTRA_ARGS" ${ARGN})
    set(_src ${VULKAN_SHADER_DIR}/${SOURCE})
    set(_out ${CMAKE_CURRENT_BINARY_DIR}/${BASE}.h)
    set(_deps ${_src})
    if(ARG_USES_POSTFX)
        list(APPEND _deps ${VULKAN_SHADER_DIR}/postfx_common.glsl)
    endif()
    add_custom_command(
        OUTPUT ${_out}
        COMMAND glslangValidator -V ${ARG_EXTRA_ARGS} --vn ${BASE}_code -x -o ${_out} ${_src}
        DEPENDS ${_deps}
        COMMENT "Compiling ${SOURCE} -> ${BASE}.h"
        VERBATIM
    )
    set(VULKAN_SHADER_HEADERS ${VULKAN_SHADER_HEADERS} ${_out} PARENT_SCOPE)
endfunction()

vulkan_shader(window.vert         window_vert)
vulkan_shader(window.frag         window_frag USES_POSTFX)
vulkan_shader(window_stretch.frag window_stretch_frag)
vulkan_shader(window_sgsr.frag    window_sgsr_frag    USES_POSTFX)
vulkan_shader(window_sgsr_hq.frag window_sgsr_hq_frag USES_POSTFX)
vulkan_shader(window_sgsr_plus.frag window_sgsr_plus_frag USES_POSTFX)
# Relaxed-precision variants preferred by the renderer on Qualcomm Adreno.
vulkan_shader(window_sgsr.frag window_sgsr_half_frag USES_POSTFX EXTRA_ARGS -DBL_HALF)
vulkan_shader(window_sgsr_plus.frag window_sgsr_plus_half_frag USES_POSTFX EXTRA_ARGS -DBL_HALF)
vulkan_shader(window_sgsr_hq.frag window_sgsr_hq_half_frag USES_POSTFX EXTRA_ARGS -DBL_HALF)
vulkan_shader(window_postfx.frag window_postfx_frag USES_POSTFX)

include_directories(
        ${CMAKE_CURRENT_BINARY_DIR}
        ${VULKAN_RENDERER_DIR}
)

# LSFG Native ported from Winlator-Ludashi (3c19563f7c2ed1674d1008f41f9ce7f754fc75be).
add_subdirectory(renderer/lsfg)
set(WINLITE_VULKAN_SOURCES
        renderer/vulkan/VulkanRendererContext.cpp
        renderer/vulkan/VulkanRendererFilters.cpp
        renderer/vulkan/VulkanRendererLsfg.cpp
        renderer/vulkan/vk_dispatch.c
        renderer/lsfg/lsfg_dll.cpp
        renderer/lsfg/lsfg_jni.cpp
        renderer/lsfg/lsfg_common.cpp
        renderer/lsfg/lsfg_shaders.cpp
        renderer/lsfg/lsfg_mipmaps.cpp
        renderer/lsfg/lsfg_generate.cpp
        renderer/lsfg/lsfg_alpha.cpp
        renderer/lsfg/lsfg_beta.cpp
        renderer/lsfg/lsfg_gamma.cpp
        renderer/lsfg/lsfg_delta.cpp
        renderer/lsfg/lsfg_chain.cpp
        renderer/lsfg/lsfg_pacer.cpp
        renderer/lsfg/vkr_lsfg.cpp
        renderer/perf_hint.cpp
)
list(TRANSFORM WINLITE_VULKAN_SOURCES PREPEND "${CMAKE_CURRENT_SOURCE_DIR}/")
add_custom_target(winlite_vulkan_shaders DEPENDS ${VULKAN_SHADER_HEADERS})
add_subdirectory(x11)
# Keep the worker and the X11 source frame reader in one shared object.
target_sources(winlite_x11 PRIVATE
        core/cpu/thread_affinity.cpp
        core/cpu/thread_scanner.cpp
        core/cpu/thread_placement.cpp
        core/cpu/thread_hints.cpp
        jni/thread_controller_jni.cpp
        core/cpu/thread_worker.cpp
        jni/input_runtime.cpp
        jni/wine_jni.cpp
        jni/input_jni.cpp
        metrics/sampler.cpp
        metrics/kgsl.cpp
        jni/metrics_jni.cpp
)

# Optional Steam backend (Rust protocol client, libwinlite_steam.so). Packaged through a separate
# native target so the emulator core never loads Steam as a DT_NEEDED dependency when the
# feature is disabled.
add_subdirectory(steam-client)
add_library(steam_optional SHARED steam_optional.c)
target_link_options(steam_optional PRIVATE "-Wl,--no-as-needed")
target_link_libraries(steam_optional winlite_steam)
add_dependencies(steam_optional winlite_steam_rust_build)

add_subdirectory(midi)

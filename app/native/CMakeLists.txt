cmake_minimum_required(VERSION 3.22.1)

project(WinNext LANGUAGES C CXX)

string(APPEND CMAKE_C_FLAGS " -O2")
add_compile_options("$<$<COMPILE_LANGUAGE:C>:-Wno-unused-function;-Wimplicit-function-declaration>")

# Guest Vulkan layer, loaded by the Wine runtime's Vulkan loader.
add_library(VkLayer_vulkan_pacer SHARED vulkan_pacer/pacer_layer.cpp)
target_compile_features(VkLayer_vulkan_pacer PRIVATE cxx_std_17)
target_compile_options(VkLayer_vulkan_pacer PRIVATE -Wall -Wextra -fvisibility=hidden)
# Keep the loader entry points bound to this layer when libvulkan is already loaded.
target_link_options(VkLayer_vulkan_pacer PRIVATE -Wl,-Bsymbolic-functions -Wl,--exclude-libs,ALL)

# Vendored Android driver loader sources:
# https://github.com/Pipetto-crypto/libadrenotools/tree/8483dfdaa2abf97ee89ad0e5f337e7b508550c6b
# https://github.com/Pipetto-crypto/liblinkernsbypass/tree/b10d48548d608dfca38ffc449d0350335b2f3737
add_subdirectory(third_party/adrenotools)
foreach(target adrenotools linkernsbypass hook_impl main_hook file_redirect_hook gsl_alloc_hook)
    target_compile_options(${target} PRIVATE -Wno-missing-designated-field-initializers -Wno-format-truncation)
endforeach()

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

# LSFG Native ported from Winlator-Ludashi (3c19563f7c2ed1674d1008f41f9ce7f754fc75be).
add_subdirectory(renderer/lsfg)
add_subdirectory(renderer/vulkan)
add_subdirectory(x11)

# Optional Steam backend (Rust protocol client, libwinlite_steam.so). Packaged through a separate
# native target so the emulator core never loads Steam as a DT_NEEDED dependency when the
# feature is disabled.
add_subdirectory(steam-client)
add_library(steam_optional SHARED steam_optional.c)
target_link_options(steam_optional PRIVATE "-Wl,--no-as-needed")
target_link_libraries(steam_optional PRIVATE winlite_steam)

add_subdirectory(midi)

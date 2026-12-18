add_subdirectory(lsfg)
add_subdirectory(vulkan)

target_sources(winlite_core PRIVATE
    config/graphics_config.cpp
    graphics_jni.cpp
)

target_sources(winlite_x11 PRIVATE
    perf_hint.cpp
)

target_sources(winlite_platform PRIVATE
    gpu/vulkan_info.cpp
    gpu/gpu_turbo.c
)

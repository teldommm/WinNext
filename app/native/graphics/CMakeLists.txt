add_subdirectory(pacer)

target_sources(winlite_core PRIVATE
    graphics_config.cpp
    graphics_jni.cpp
)

target_sources(winlite_platform PRIVATE
    vulkan_info.cpp
    gpu_turbo.c
)

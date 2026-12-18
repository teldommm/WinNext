target_sources(guest_runtime PRIVATE
    graphics_config.cpp
    graphics_jni.cpp
)

target_sources(platform_bridge PRIVATE
    vulkan_info.cpp
    gpu_turbo.c
)

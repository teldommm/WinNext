# Guest Vulkan layer, loaded by the Wine runtime's Vulkan loader.
add_library(VkLayer_vulkan_pacer SHARED pacer_layer.cpp)
target_compile_features(VkLayer_vulkan_pacer PRIVATE cxx_std_17)
target_compile_options(VkLayer_vulkan_pacer PRIVATE -Wall -Wextra -fvisibility=hidden)
# Keep the loader entry points bound to this layer when libvulkan is already loaded.
target_link_options(VkLayer_vulkan_pacer PRIVATE -Wl,-Bsymbolic-functions -Wl,--exclude-libs,ALL)

include(owned_descriptor.cmake)

add_library(platform_bridge SHARED)
target_compile_features(platform_bridge PRIVATE cxx_std_20)
target_include_directories(platform_bridge PRIVATE ../ipc)

# JNI entry points have a fixed (env, obj) signature, so unused parameters are expected.
target_compile_options(platform_bridge PRIVATE -Wall -Wextra -Wno-unused-parameter)

target_link_libraries(platform_bridge PRIVATE owned_descriptor adrenotools liblzma android dl m log)

target_link_options(platform_bridge PRIVATE -Wl,--gc-sections)

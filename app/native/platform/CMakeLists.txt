include(owned_descriptor.cmake)

add_library(winlite_platform SHARED)
target_compile_features(winlite_platform PRIVATE cxx_std_20)
target_include_directories(winlite_platform PRIVATE ../ipc)

# JNI entry points have a fixed (env, obj) signature, so unused parameters are expected.
target_compile_options(winlite_platform PRIVATE -Wall -Wextra -Wno-unused-parameter)

target_link_libraries(winlite_platform PRIVATE winlite_descriptor adrenotools liblzma android dl m log)

target_link_options(winlite_platform PRIVATE -Wl,--gc-sections)

target_sources(guest_runtime PRIVATE
    prefix/wine_prefix.cpp
    prefix/wine_prefix_jni.cpp
)

target_sources(x11_server PRIVATE
    wine_jni.cpp
)

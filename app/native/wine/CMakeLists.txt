target_sources(winlite_core PRIVATE
    prefix/wine_prefix.cpp
    prefix/wine_prefix_jni.cpp
)

target_sources(winlite_x11 PRIVATE
    wine_jni.cpp
)

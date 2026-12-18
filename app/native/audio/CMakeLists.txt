add_subdirectory(midi)

target_sources(winlite_core PRIVATE
    audio_settings.cpp
    audio_settings_jni.cpp
)

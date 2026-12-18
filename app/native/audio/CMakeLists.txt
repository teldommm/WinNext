add_subdirectory(midi)

target_sources(guest_runtime PRIVATE
    audio_settings.cpp
    audio_settings_jni.cpp
)

# Optional Steam backend (Rust protocol client, libwinlite_steam.so). Packaged through a separate
# native target so the emulator core never loads Steam as a DT_NEEDED dependency when the
# feature is disabled.
add_subdirectory(client)
add_library(steam_optional SHARED steam_optional.c)
target_link_options(steam_optional PRIVATE "-Wl,--no-as-needed")
target_link_libraries(steam_optional PRIVATE winlite_steam)

find_program(CARGO_EXECUTABLE cargo
    HINTS "$ENV{CARGO_HOME}/bin" "$ENV{HOME}/.cargo/bin" "$ENV{USERPROFILE}/.cargo/bin"
    REQUIRED)

if(NOT CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
    message(FATAL_ERROR "Rust winlite_steam currently supports arm64-v8a; got ${CMAKE_ANDROID_ARCH_ABI}")
endif()
set(WINLITE_STEAM_RUST_TARGET aarch64-linux-android)
set(WINLITE_STEAM_ANDROID_API "${CMAKE_SYSTEM_VERSION}")
if(DEFINED ANDROID_PLATFORM_LEVEL)
    set(WINLITE_STEAM_ANDROID_API "${ANDROID_PLATFORM_LEVEL}")
endif()
get_filename_component(ndk_bin "${CMAKE_C_COMPILER}" DIRECTORY)
set(WINLITE_STEAM_RUST_LINKER
    "${ndk_bin}/${WINLITE_STEAM_RUST_TARGET}${WINLITE_STEAM_ANDROID_API}-clang")
if(CMAKE_HOST_WIN32)
    string(APPEND WINLITE_STEAM_RUST_LINKER ".cmd")
endif()

set(WINLITE_STEAM_RUST_DIR "${CMAKE_CURRENT_SOURCE_DIR}/rust")
file(GLOB_RECURSE WINLITE_STEAM_RUST_SOURCES CONFIGURE_DEPENDS
    "${WINLITE_STEAM_RUST_DIR}/src/*.rs")
set(WINLITE_STEAM_RUST_BUILD_INPUTS
    "${WINLITE_STEAM_RUST_DIR}/Cargo.toml"
    "${WINLITE_STEAM_RUST_DIR}/Cargo.lock"
    ${WINLITE_STEAM_RUST_SOURCES})
set(WINLITE_STEAM_CARGO_TARGET_DIR "${CMAKE_CURRENT_BINARY_DIR}/cargo")
set(WINLITE_STEAM_RUST_LIB
    "${WINLITE_STEAM_CARGO_TARGET_DIR}/${WINLITE_STEAM_RUST_TARGET}/release/libwinlite_steam.so")
set(WINLITE_STEAM_RUST_OUT "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}/libwinlite_steam.so")

add_custom_command(
    OUTPUT "${WINLITE_STEAM_RUST_OUT}"
    COMMAND "${CMAKE_COMMAND}" -E env
        "CARGO_TARGET_DIR=${WINLITE_STEAM_CARGO_TARGET_DIR}"
        "CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=${WINLITE_STEAM_RUST_LINKER}"
        "CC_aarch64_linux_android=${WINLITE_STEAM_RUST_LINKER}"
        "AR_aarch64_linux_android=${CMAKE_AR}"
        "${CARGO_EXECUTABLE}" rustc --locked --release --target "${WINLITE_STEAM_RUST_TARGET}" --lib --
        -Clink-arg=-Wl,-soname,libwinlite_steam.so
    COMMAND "${CMAKE_COMMAND}" -E copy_if_different
        "${WINLITE_STEAM_RUST_LIB}"
        "${WINLITE_STEAM_RUST_OUT}"
    WORKING_DIRECTORY "${WINLITE_STEAM_RUST_DIR}"
    DEPENDS ${WINLITE_STEAM_RUST_BUILD_INPUTS}
    COMMENT "Building Rust winlite_steam for ${WINLITE_STEAM_RUST_TARGET}"
    VERBATIM
)

add_custom_target(winlite_steam_rust_build DEPENDS "${WINLITE_STEAM_RUST_OUT}")
add_library(winlite_steam SHARED IMPORTED GLOBAL)
set_target_properties(winlite_steam PROPERTIES
    IMPORTED_LOCATION "${WINLITE_STEAM_RUST_OUT}"
    IMPORTED_SONAME "libwinlite_steam.so")
add_dependencies(winlite_steam winlite_steam_rust_build)

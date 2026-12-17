# ----------------------------------------------------------------------------
# winlite-steam-client
# Rust native Steam protocol client for WinLite.
# ----------------------------------------------------------------------------

cmake_minimum_required(VERSION 3.22.1)

set(WINLITE_STEAM_CLIENT_VERSION_MAJOR 0)
set(WINLITE_STEAM_CLIENT_VERSION_MINOR 1)
set(WINLITE_STEAM_CLIENT_VERSION_PATCH 0)
set(WINLITE_STEAM_CLIENT_VERSION_STRING
    "${WINLITE_STEAM_CLIENT_VERSION_MAJOR}.${WINLITE_STEAM_CLIENT_VERSION_MINOR}.${WINLITE_STEAM_CLIENT_VERSION_PATCH}")

find_program(CARGO_EXECUTABLE cargo
    HINTS "$ENV{CARGO_HOME}/bin" "$ENV{HOME}/.cargo/bin" "$ENV{USERPROFILE}/.cargo/bin"
    REQUIRED)

if(NOT CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
    message(FATAL_ERROR "Rust winlite_steam currently supports arm64-v8a; got ${CMAKE_ANDROID_ARCH_ABI}")
endif()
if(NOT DEFINED ANDROID_NDK)
    message(FATAL_ERROR "ANDROID_NDK not defined; Rust winlite_steam must be built via Android Gradle/CMake")
endif()

set(WINLITE_STEAM_RUST_TARGET "aarch64-linux-android")
if(DEFINED ANDROID_PLATFORM)
    string(REGEX REPLACE "^android-" "" WINLITE_STEAM_ANDROID_API "${ANDROID_PLATFORM}")
elseif(DEFINED CMAKE_SYSTEM_VERSION)
    set(WINLITE_STEAM_ANDROID_API "${CMAKE_SYSTEM_VERSION}")
else()
    set(WINLITE_STEAM_ANDROID_API "26")
endif()

if(CMAKE_HOST_WIN32)
    set(WINLITE_STEAM_NDK_HOST_TAG "windows-x86_64")
    set(WINLITE_STEAM_LINKER_SUFFIX ".cmd")
    set(WINLITE_STEAM_AR_SUFFIX ".exe")
elseif(CMAKE_HOST_APPLE)
    set(WINLITE_STEAM_NDK_HOST_TAG "darwin-x86_64")
    set(WINLITE_STEAM_LINKER_SUFFIX "")
    set(WINLITE_STEAM_AR_SUFFIX "")
else()
    set(WINLITE_STEAM_NDK_HOST_TAG "linux-x86_64")
    set(WINLITE_STEAM_LINKER_SUFFIX "")
    set(WINLITE_STEAM_AR_SUFFIX "")
endif()

set(WINLITE_STEAM_RUST_DIR "${CMAKE_CURRENT_SOURCE_DIR}/rust")
file(GLOB_RECURSE WINLITE_STEAM_RUST_SOURCES CONFIGURE_DEPENDS
    "${WINLITE_STEAM_RUST_DIR}/src/*.rs")
set(WINLITE_STEAM_RUST_BUILD_INPUTS
    "${WINLITE_STEAM_RUST_DIR}/Cargo.toml"
    "${WINLITE_STEAM_RUST_DIR}/Cargo.lock"
    ${WINLITE_STEAM_RUST_SOURCES})
set(WINLITE_STEAM_RUST_LIB
    "${WINLITE_STEAM_RUST_DIR}/target/${WINLITE_STEAM_RUST_TARGET}/release/libwinlite_steam.so")
set(WINLITE_STEAM_RUST_OUT "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}/libwinlite_steam.so")
set(WINLITE_STEAM_RUST_LINKER
    "${ANDROID_NDK}/toolchains/llvm/prebuilt/${WINLITE_STEAM_NDK_HOST_TAG}/bin/${WINLITE_STEAM_RUST_TARGET}${WINLITE_STEAM_ANDROID_API}-clang${WINLITE_STEAM_LINKER_SUFFIX}")

add_custom_command(
    OUTPUT "${WINLITE_STEAM_RUST_OUT}"
    COMMAND "${CMAKE_COMMAND}" -E env
        "CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=${WINLITE_STEAM_RUST_LINKER}"
        "CC_aarch64_linux_android=${WINLITE_STEAM_RUST_LINKER}"
        "AR_aarch64_linux_android=${ANDROID_NDK}/toolchains/llvm/prebuilt/${WINLITE_STEAM_NDK_HOST_TAG}/bin/llvm-ar${WINLITE_STEAM_AR_SUFFIX}"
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

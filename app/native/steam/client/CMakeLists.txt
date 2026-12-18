find_program(CARGO_EXECUTABLE cargo
    HINTS "$ENV{CARGO_HOME}/bin" "$ENV{HOME}/.cargo/bin" "$ENV{USERPROFILE}/.cargo/bin"
    REQUIRED)

if(NOT CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
    message(FATAL_ERROR "Rust steam_bridge currently supports arm64-v8a; got ${CMAKE_ANDROID_ARCH_ABI}")
endif()
set(STEAM_BRIDGE_RUST_TARGET aarch64-linux-android)
set(STEAM_BRIDGE_ANDROID_API "${CMAKE_SYSTEM_VERSION}")
if(DEFINED ANDROID_PLATFORM_LEVEL)
    set(STEAM_BRIDGE_ANDROID_API "${ANDROID_PLATFORM_LEVEL}")
endif()
get_filename_component(ndk_bin "${CMAKE_C_COMPILER}" DIRECTORY)
set(STEAM_BRIDGE_RUST_LINKER
    "${ndk_bin}/${STEAM_BRIDGE_RUST_TARGET}${STEAM_BRIDGE_ANDROID_API}-clang")
if(CMAKE_HOST_WIN32)
    string(APPEND STEAM_BRIDGE_RUST_LINKER ".cmd")
endif()

set(STEAM_BRIDGE_RUST_DIR "${CMAKE_CURRENT_SOURCE_DIR}/rust")
file(GLOB_RECURSE STEAM_BRIDGE_RUST_SOURCES CONFIGURE_DEPENDS
    "${STEAM_BRIDGE_RUST_DIR}/src/*.rs")
set(STEAM_BRIDGE_RUST_BUILD_INPUTS
    "${STEAM_BRIDGE_RUST_DIR}/.cargo/config.toml"
    "${STEAM_BRIDGE_RUST_DIR}/Cargo.toml"
    "${STEAM_BRIDGE_RUST_DIR}/Cargo.lock"
    ${STEAM_BRIDGE_RUST_SOURCES})
set(STEAM_BRIDGE_CARGO_TARGET_DIR "${CMAKE_CURRENT_BINARY_DIR}/cargo")
set(STEAM_BRIDGE_RUST_LIB
    "${STEAM_BRIDGE_CARGO_TARGET_DIR}/${STEAM_BRIDGE_RUST_TARGET}/release/libsteam_bridge.so")
set(STEAM_BRIDGE_RUST_OUT "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}/libsteam_bridge.so")

add_custom_command(
    OUTPUT "${STEAM_BRIDGE_RUST_OUT}"
    COMMAND "${CMAKE_COMMAND}" -E env
        "CARGO_TARGET_DIR=${STEAM_BRIDGE_CARGO_TARGET_DIR}"
        "CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=${STEAM_BRIDGE_RUST_LINKER}"
        "CC_aarch64_linux_android=${STEAM_BRIDGE_RUST_LINKER}"
        "AR_aarch64_linux_android=${CMAKE_AR}"
        "${CARGO_EXECUTABLE}" rustc --locked --release --target "${STEAM_BRIDGE_RUST_TARGET}" --lib --
        -Clink-arg=-Wl,-soname,libsteam_bridge.so
    COMMAND "${CMAKE_COMMAND}" -E copy_if_different
        "${STEAM_BRIDGE_RUST_LIB}"
        "${STEAM_BRIDGE_RUST_OUT}"
    WORKING_DIRECTORY "${STEAM_BRIDGE_RUST_DIR}"
    DEPENDS ${STEAM_BRIDGE_RUST_BUILD_INPUTS}
    COMMENT "Building Rust steam_bridge for ${STEAM_BRIDGE_RUST_TARGET}"
    VERBATIM
)

add_custom_target(steam_bridge_rust_build DEPENDS "${STEAM_BRIDGE_RUST_OUT}")
add_library(steam_bridge SHARED IMPORTED GLOBAL)
set_target_properties(steam_bridge PROPERTIES
    IMPORTED_LOCATION "${STEAM_BRIDGE_RUST_OUT}"
    IMPORTED_SONAME "libsteam_bridge.so")
add_dependencies(steam_bridge steam_bridge_rust_build)

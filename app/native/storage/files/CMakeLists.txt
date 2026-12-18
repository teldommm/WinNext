if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    cmake_minimum_required(VERSION 3.22.1)
    project(FileOperations LANGUAGES C CXX)
    include(../../platform/owned_descriptor.cmake)
endif()
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)
set(CMAKE_POLICY_DEFAULT_CMP0077 NEW)
set(BUILD_SHARED_LIBS OFF)
set(BUILD_TESTING OFF)

add_subdirectory(../../third_party/archive archive-dependencies)
target_sources(liblzma PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/sha_bridge.c")

add_library(file_operations SHARED
    integrity.cpp download.cpp component.cpp steam_files.cpp steam_cloud.cpp
    filesystem.cpp index.cpp library.cpp tar.cpp zip.cpp
    windows.cpp registry.cpp shortcut.cpp pe.cpp link.cpp bitmap.cpp)
target_compile_features(file_operations PRIVATE cxx_std_20)
target_compile_options(file_operations PRIVATE -Wall -Wextra -Werror)
target_link_libraries(file_operations PRIVATE owned_descriptor archive_static)
target_link_options(file_operations PRIVATE -Wl,--exclude-libs,ALL -Wl,--no-undefined)
if(NOT ANDROID)
    target_include_directories(file_operations PRIVATE "${JNI_INCLUDE}" "${JNI_INCLUDE}/linux")
endif()

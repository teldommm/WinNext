cmake_minimum_required(VERSION 3.22.1)

project(WinNext LANGUAGES C CXX)

string(APPEND CMAKE_C_FLAGS " -O2")
add_compile_options("$<$<COMPILE_LANGUAGE:C>:-Wno-unused-function;-Wimplicit-function-declaration>")

# Vendored Android driver loader sources:
# https://github.com/Pipetto-crypto/libadrenotools/tree/8483dfdaa2abf97ee89ad0e5f337e7b508550c6b
# https://github.com/Pipetto-crypto/liblinkernsbypass/tree/b10d48548d608dfca38ffc449d0350335b2f3737
add_subdirectory(third_party/adrenotools)
foreach(target adrenotools linkernsbypass hook_impl main_hook file_redirect_hook gsl_alloc_hook)
    target_compile_options(${target} PRIVATE -Wno-missing-designated-field-initializers -Wno-format-truncation)
endforeach()

# Preserve the JNI library boundaries. Each subsystem registers its own sources.
add_subdirectory(platform)
add_library(guest_runtime SHARED)
add_subdirectory(storage)
add_subdirectory(core)
add_subdirectory(x11)

add_subdirectory(audio)
add_subdirectory(cpu)
add_subdirectory(graphics)
add_subdirectory(renderer)
add_subdirectory(input)
add_subdirectory(ipc)
add_subdirectory(metrics)
add_subdirectory(steam)
add_subdirectory(wine)

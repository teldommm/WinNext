find_program(GLSLANG_VALIDATOR glslangValidator REQUIRED)

# Shaders live in their own folder and are compiled to SPIR-V headers at build time
# (glslangValidator); the renderer includes the generated <base>.h from the build directory.
set(VULKAN_SHADER_DIR "${CMAKE_CURRENT_SOURCE_DIR}/shaders")
set(VULKAN_SHADER_HEADERS "")

# vulkan_shader(<source in shaders/> <base name> [USES_POSTFX] [EXTRA_ARGS <flags...>])
#   -> ${CMAKE_CURRENT_BINARY_DIR}/<base>.h defining the array <base>_code.
# USES_POSTFX: the shader #includes postfx_common.glsl, so it is rebuilt when that changes.
# EXTRA_ARGS: extra glslangValidator flags, e.g. -DBL_HALF to build the mediump
#   (fp16 RelaxedPrecision) variant of the same source next to the fp32 one.
function(vulkan_shader SOURCE BASE)
    cmake_parse_arguments(ARG "USES_POSTFX" "" "EXTRA_ARGS" ${ARGN})
    set(_src ${VULKAN_SHADER_DIR}/${SOURCE})
    set(_out ${CMAKE_CURRENT_BINARY_DIR}/${BASE}.h)
    set(_deps ${_src})
    if(ARG_USES_POSTFX)
        list(APPEND _deps ${VULKAN_SHADER_DIR}/postfx_common.glsl)
    endif()
    add_custom_command(
        OUTPUT ${_out}
        COMMAND "${GLSLANG_VALIDATOR}" -V ${ARG_EXTRA_ARGS} --vn ${BASE}_code -x -o ${_out} ${_src}
        DEPENDS ${_deps}
        COMMENT "Compiling ${SOURCE} -> ${BASE}.h"
        VERBATIM
    )
    set(VULKAN_SHADER_HEADERS ${VULKAN_SHADER_HEADERS} ${_out} PARENT_SCOPE)
endfunction()

vulkan_shader(window.vert         window_vert)
vulkan_shader(window.frag         window_frag USES_POSTFX)
vulkan_shader(window_stretch.frag window_stretch_frag USES_POSTFX)
vulkan_shader(window_lsr.frag window_lsr_frag USES_POSTFX)
vulkan_shader(window_sgsr.frag    window_sgsr_frag    USES_POSTFX)
vulkan_shader(window_sgsr_hq.frag window_sgsr_hq_frag USES_POSTFX)
vulkan_shader(window_fsr.frag window_fsr_frag USES_POSTFX)
# Relaxed-precision variants preferred by the renderer on Qualcomm Adreno.
vulkan_shader(window_sgsr.frag window_sgsr_half_frag USES_POSTFX EXTRA_ARGS -DBL_HALF)
vulkan_shader(window_fsr.frag window_fsr_half_frag USES_POSTFX EXTRA_ARGS -DBL_HALF)
vulkan_shader(window_sgsr_hq.frag window_sgsr_hq_half_frag USES_POSTFX EXTRA_ARGS -DBL_HALF)
vulkan_shader(window_postfx.frag window_postfx_frag USES_POSTFX)

add_custom_target(vulkan_shaders DEPENDS ${VULKAN_SHADER_HEADERS})

add_subdirectory(lsfg)
add_subdirectory(pacer)

target_sources(x11_server PRIVATE
    VulkanRendererContext.cpp
    VulkanRendererFilters.cpp
    VulkanRendererLsfg.cpp
    vk_dispatch.c
    hint/perf_hint.cpp
)
add_dependencies(x11_server vulkan_shaders)
target_include_directories(x11_server PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")

# Invalidate on renderer or shader edits, including incremental builds.
file(GLOB pipeline_inputs CONFIGURE_DEPENDS
    "${CMAKE_CURRENT_SOURCE_DIR}/VulkanRenderer*"
    "${CMAKE_CURRENT_SOURCE_DIR}/native_pipeline_store.h"
    "${CMAKE_CURRENT_SOURCE_DIR}/lsfg/*.cpp"
    "${CMAKE_CURRENT_SOURCE_DIR}/lsfg/*.hpp"
    "${CMAKE_CURRENT_SOURCE_DIR}/lsfg/*.h"
    "${CMAKE_CURRENT_SOURCE_DIR}/vk_dispatch.*"
    "${CMAKE_CURRENT_SOURCE_DIR}/shaders/*"
    "${CMAKE_CURRENT_SOURCE_DIR}/CMakeLists.txt")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${pipeline_inputs})
set(pipeline_key "")
foreach(source IN LISTS pipeline_inputs)
    file(SHA256 "${source}" digest)
    string(APPEND pipeline_key "${digest}")
endforeach()
string(SHA256 pipeline_key "${pipeline_key}")
string(SUBSTRING "${pipeline_key}" 0 8 pipeline_build)
target_compile_definitions(x11_server PRIVATE XPP_PIPELINE_BUILD=0x${pipeline_build}u)

include_guard(GLOBAL)
add_library(owned_descriptor STATIC "${CMAKE_CURRENT_LIST_DIR}/owned_descriptor.cpp")
target_include_directories(owned_descriptor PUBLIC "$<BUILD_INTERFACE:${CMAKE_CURRENT_LIST_DIR}/..>")
target_compile_features(owned_descriptor PRIVATE cxx_std_17)
set_target_properties(owned_descriptor PROPERTIES POSITION_INDEPENDENT_CODE ON
    CXX_VISIBILITY_PRESET hidden VISIBILITY_INLINES_HIDDEN ON)

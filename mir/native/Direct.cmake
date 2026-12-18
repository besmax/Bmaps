# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set(shader_dir "${CMAKE_CURRENT_SOURCE_DIR}/build/direct")
set(header "#pragma once\n#include <cstdint>\nnamespace mir::direct {\n")
foreach(stage IN ITEMS vert frag)
    set(file "${shader_dir}/${stage}.spv")
    if(NOT EXISTS "${file}")
        message(FATAL_ERROR "Generate the direct shaders with python3 -B verification/direct_shaders.py from mir/")
    endif()
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${file}")
    file(READ "${file}" bytes HEX)
    string(REGEX REPLACE "(..)(..)(..)(..)" "0x\\4\\3\\2\\1," words "${bytes}")
    string(APPEND header "inline constexpr uint32_t ${stage}Code[]{${words}};\n")
endforeach()
file(GENERATE OUTPUT "${CMAKE_CURRENT_BINARY_DIR}/direct_spv.hpp" CONTENT "${header}}\n")
add_library(mir_direct SHARED native/src/graphics/direct/direct_vulkan.cpp native/src/graphics/direct/direct_device.cpp native/src/graphics/direct/direct_pipeline.cpp
    native/src/graphics/direct/direct_upload.cpp native/src/graphics/direct/direct_raster.cpp native/src/platform/android/direct_raster_jni.cpp native/src/platform/android/direct_android.cpp)
target_compile_features(mir_direct PRIVATE cxx_std_20)
target_include_directories(mir_direct PRIVATE native/include "${CMAKE_CURRENT_BINARY_DIR}" "${shader_dir}")
target_link_options(mir_direct PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(mir_direct PRIVATE android log vulkan)

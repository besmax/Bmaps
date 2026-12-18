# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

function(mir_add_bgfx)
    get_filename_component(mir_dir "${CMAKE_CURRENT_FUNCTION_LIST_DIR}/.." ABSOLUTE)
    set(cache "$ENV{MIR_DEPS_DIR}")
    if(cache STREQUAL "")
        set(cache "${mir_dir}/build/deps")
    endif()
    if(NOT IS_ABSOLUTE "${cache}")
        message(FATAL_ERROR "MIR_DEPS_DIR must be absolute")
    endif()

    set(sources "${cache}/bgfx-src")
    set(lock "${mir_dir}/deps/bgfx.lock.json")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${lock}" "${sources}/.lock-sha256")
    file(SHA256 "${lock}" lock_sha)
    if(EXISTS "${sources}/.lock-sha256")
        file(STRINGS "${sources}/.lock-sha256" prepared_sha)
    endif()
    if(NOT "${prepared_sha}" STREQUAL "${lock_sha}"
        OR NOT EXISTS "${sources}/bgfx.cmake/CMakeLists.txt"
        OR NOT EXISTS "${sources}/bgfx/include/bgfx/bgfx.h"
        OR NOT EXISTS "${sources}/bx/include/bx/bx.h"
        OR NOT EXISTS "${sources}/bimg/include/bimg/bimg.h")
        message(FATAL_ERROR "Prepare bgfx at ${cache} with python3 ${mir_dir}/verification/prepare_bgfx.py")
    endif()

    set(MIR_BGFX_CACHE "${cache}" PARENT_SCOPE)
    set(BGFX_DIR "${sources}/bgfx")
    set(BX_DIR "${sources}/bx")
    set(BIMG_DIR "${sources}/bimg")
    set(FETCHCONTENT_FULLY_DISCONNECTED ON)
    set(BGFX_BUILD_TOOLS OFF)
    set(BGFX_BUILD_EXAMPLES OFF)
    set(BGFX_BUILD_TESTS OFF)
    set(BGFX_INSTALL OFF)
    set(BGFX_CONFIG_RENDERER_WEBGPU OFF)
    set(BGFX_CONFIG_VIDEO OFF)
    set(BGFX_LIBRARY_TYPE STATIC)
    set(BGFX_CMAKE_USER_SCRIPT "")
    # Preserve the local choices even if an upstream cache entry already exists.
    set(CMAKE_POLICY_DEFAULT_CMP0126 NEW)
    add_subdirectory("${sources}/bgfx.cmake" "${CMAKE_CURRENT_BINARY_DIR}/bgfx" EXCLUDE_FROM_ALL)
    if(CMAKE_SYSTEM_NAME STREQUAL "iOS")
        include("${mir_dir}/deps/MetalPresentation.cmake")
        mir_metal_presentation()
    endif()
    if(ANDROID)
        # The API 35 ranchu Vulkan driver aborts when naming swapchain objects.
        target_compile_definitions(bgfx PRIVATE BGFX_CONFIG_DEBUG_OBJECT_NAME=0)
        # The optional bx child-process helper calls an API 34 function. Mir targets API 29.
        target_compile_definitions(bx PUBLIC BX_CONFIG_CRT_PROCESS=0)
        if(ANDROID_ABI STREQUAL "x86")
            # The bundled ASTC encoder assumes a 64-bit POPCNT intrinsic on x86.
            target_compile_definitions(bimg PRIVATE ASTCENC_POPCNT=0 ASTCENC_SSE=0)
        endif()
    endif()
endfunction()

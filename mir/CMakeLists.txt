# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

cmake_minimum_required(VERSION 3.22)
project(Mir LANGUAGES C CXX)

option(MIR_BGFX "Make the pinned bgfx target available" OFF)
option(MIR_BGFX_PROBE "Build the disposable sample lifecycle probe" OFF)
if(ANDROID AND NOT CMAKE_BUILD_TYPE STREQUAL "Debug")
    set(MIR_BGFX_PROBE OFF)
endif()
if(MIR_BGFX_PROBE)
    set(BGFX_CONFIG_MULTITHREADED OFF)
endif()
if(MIR_BGFX OR MIR_BGFX_PROBE)
    include(deps/Bgfx.cmake)
    mir_add_bgfx()
endif()

add_library(mir_graphics INTERFACE)
target_compile_features(mir_graphics INTERFACE cxx_std_20)
target_include_directories(mir_graphics INTERFACE "${CMAKE_CURRENT_SOURCE_DIR}/native/include")

option(MIR_HOST_JNI "Build JNI bindings for host JVM tests" OFF)
if(ANDROID OR MIR_HOST_JNI)
    add_library(mir_core SHARED)
    target_sources(mir_core PRIVATE native/src/android_jni.cpp)
    set_target_properties(mir_core PROPERTIES OUTPUT_NAME mir)
    if(ANDROID)
        target_link_options(mir_core PRIVATE "-Wl,-z,max-page-size=16384")
    else()
        find_path(MIR_JNI_INCLUDE jni.h HINTS "$ENV{JAVA_HOME}/include" REQUIRED)
        find_path(MIR_JNI_PLATFORM_INCLUDE jni_md.h HINTS "${MIR_JNI_INCLUDE}"
            PATH_SUFFIXES darwin linux win32 REQUIRED)
        target_include_directories(mir_core PRIVATE "${MIR_JNI_INCLUDE}" "${MIR_JNI_PLATFORM_INCLUDE}")
    endif()
else()
    add_library(mir_core STATIC)
endif()

target_sources(mir_core PRIVATE
    native/src/mir.cpp
    native/src/plane.cpp
    native/src/camera.cpp
    native/src/viewport.cpp
    native/src/session.cpp
)
find_package(Threads REQUIRED)
target_compile_features(mir_core PUBLIC cxx_std_20)
target_include_directories(mir_core
    PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}/native/include"
    PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/native/src"
)
target_link_libraries(mir_core PUBLIC mir_graphics PRIVATE Threads::Threads)

if(MIR_BGFX_PROBE)
    set(MIR_SHADERC "${MIR_BGFX_CACHE}/host/shaderc" CACHE FILEPATH "Pinned shader compiler")
    set(MIR_SHADERC_SHA256 "4c83bf485e849ea824309cbc11e48cea449fb5f04e859f7a9f734eede6583a18"
        CACHE STRING "Pinned shader compiler digest")
    set(MIR_BGFX_SHADER_INCLUDE "${MIR_BGFX_CACHE}/bgfx-src/bgfx/src")
    add_subdirectory(native/shaders)
    target_sources(mir_core PRIVATE native/src/probe.cpp native/src/bgfx_coordinator.cpp)
    target_link_libraries(mir_core PRIVATE bgfx mir_bgfx_shaders)
    if(ANDROID)
        target_sources(mir_core PRIVATE native/src/probe_android.cpp)
        target_link_libraries(mir_core PRIVATE android log EGL GLESv3)
    endif()
endif()

include(CTest)
if(BUILD_TESTING AND NOT CMAKE_CROSSCOMPILING)
    function(mir_test name)
        if(ARGC GREATER 1)
            set(extension "${ARGV1}")
        else()
            set(extension cpp)
        endif()
        add_executable(mir_${name} native/tests/${name}.${extension})
        target_link_libraries(mir_${name} PRIVATE mir_core)
        add_test(NAME mir_${name} COMMAND mir_${name})
        set_tests_properties(mir_${name} PROPERTIES TIMEOUT 20)
    endfunction()
    mir_test(viewport_smoke_test)
    mir_test(session_test)
    add_executable(mir_session_contract_test native/tests/session_contract_test.cpp)
    target_link_libraries(mir_session_contract_test PRIVATE mir_core)
    foreach(action IN ITEMS close detach revision cancel)
        add_test(NAME mir_session_contract_${action} COMMAND mir_session_contract_test ${action})
        set_tests_properties(mir_session_contract_${action} PROPERTIES TIMEOUT 20)
    endforeach()
    mir_test(abi_test c)
    target_compile_features(mir_abi_test PRIVATE c_std_11)
    mir_test(abi_thread_test)
    mir_test(plane_test)
    mir_test(camera_test c)
    target_compile_features(mir_camera_test PRIVATE c_std_11)
    mir_test(camera_replay_test)
    if(MIR_BGFX_PROBE AND UNIX)
        mir_test(bgfx_exclusion_test)
        mir_test(bgfx_coordinator_test)
        target_link_libraries(mir_bgfx_coordinator_test PRIVATE bgfx)
        mir_test(probe_test)
        target_link_libraries(mir_probe_test PRIVATE bgfx)
        if(APPLE)
            enable_language(OBJC)
            add_executable(mir_metal_probe_test iosApp/tests/MetalProbeRunTest.m iosApp/MetalProbeRun.m)
            target_include_directories(mir_metal_probe_test PRIVATE native/include)
            target_compile_options(mir_metal_probe_test PRIVATE -fobjc-arc -fblocks -UNDEBUG)
            target_link_libraries(mir_metal_probe_test PRIVATE "-framework Foundation")
            add_test(NAME mir_metal_probe_test COMMAND mir_metal_probe_test)
        endif()
    endif()
endif()

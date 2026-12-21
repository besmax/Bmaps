# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

cmake_minimum_required(VERSION 3.22)
project(Mir LANGUAGES C CXX)

option(MIR_BGFX "Make the pinned bgfx target available" OFF)
option(MIR_BGFX_PROBE "Build the disposable sample lifecycle probe" OFF)
option(MIR_RENDERER "Build the portable mobile raster renderer" OFF)
set(MIR_BUILD_PROBE ${MIR_BGFX_PROBE})
if(ANDROID AND NOT CMAKE_BUILD_TYPE STREQUAL "Debug")
    set(MIR_BUILD_PROBE OFF)
endif()
if(MIR_BGFX_PROBE OR MIR_RENDERER)
    set(BGFX_CONFIG_MULTITHREADED OFF)
endif()
if(MIR_BGFX OR MIR_BGFX_PROBE OR MIR_RENDERER)
    include(deps/Bgfx.cmake)
    mir_add_bgfx()
endif()

add_library(mir_graphics INTERFACE)
target_compile_features(mir_graphics INTERFACE cxx_std_20)
target_include_directories(mir_graphics INTERFACE "${CMAKE_CURRENT_SOURCE_DIR}/native/include")

option(MIR_HOST_JNI "Build JNI bindings for host JVM tests" OFF)
if(ANDROID OR MIR_HOST_JNI)
    add_library(mir_core SHARED)
    target_sources(mir_core PRIVATE native/src/platform/android/android_jni.cpp
                                    native/src/platform/android/track_jni.cpp)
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
    native/src/raster/tile_plan.cpp
    native/src/tiles/capacity.cpp
    native/src/tiles/plan.cpp
    native/src/core/mir.cpp
    native/src/geometry/track_api.cpp
    native/src/geometry/track_index.cpp
    native/src/camera/plane.cpp
    native/src/camera/perspective.cpp
    native/src/cartography/cartography.cpp
    native/src/markers/clusters.cpp
    native/src/camera/camera.cpp
    native/src/camera/camera_motion.cpp
    native/src/camera/viewport.cpp
    native/src/core/session.cpp
    native/src/raster/raster.cpp
    native/src/raster/tile_decode.cpp
    native/src/vector/mvt.cpp
    native/src/vector/mvt_pipeline.cpp
    native/src/vector/mvt_mesh.cpp
    native/src/vector/mvt_style.cpp
    native/src/vector/glyph_atlas.cpp
    native/src/vector/label_layout.cpp
    native/src/vector/vector_fragments.cpp
    native/src/vector/offline_tile.cpp
    native/src/vector/geometry_tile.cpp
    native/src/vector/offline_scene.cpp
    native/src/vector/vector_api.cpp
    native/src/vector/contours.cpp
    native/src/vector/indexed_tile.cpp
    native/src/vector/hybrid_frame.cpp
)
find_package(Threads REQUIRED)
find_package(ZLIB REQUIRED)
target_compile_features(mir_core PUBLIC cxx_std_20)
target_include_directories(mir_core
    PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}/native/include"
    PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/native/src"
)
target_link_libraries(mir_core PUBLIC mir_graphics PRIVATE Threads::Threads ZLIB::ZLIB)

if(MIR_BGFX_PROBE OR MIR_RENDERER)
    if(MIR_BGFX_PROBE AND NOT DEFINED MIR_SHADERC)
        set(MIR_SHADERC "${MIR_BGFX_CACHE}/host/shaderc")
    endif()
    set(MIR_SHADERC_SHA256 "4c83bf485e849ea824309cbc11e48cea449fb5f04e859f7a9f734eede6583a18"
        CACHE STRING "Pinned shader compiler digest")
    set(MIR_BGFX_SHADER_INCLUDE "${MIR_BGFX_CACHE}/bgfx-src/bgfx/src")
    add_subdirectory(native/shaders)
    target_sources(mir_core PRIVATE native/src/graphics/bgfx/bgfx_coordinator.cpp)
    if(MIR_BUILD_PROBE)
        target_sources(mir_core PRIVATE native/src/samples/probe.cpp)
    endif()
    target_link_libraries(mir_core PRIVATE bgfx mir_bgfx_shaders)
    if(ANDROID)
        if(MIR_BUILD_PROBE)
            target_sources(mir_core PRIVATE native/src/platform/android/probe_android.cpp)
        endif()
        if(MIR_BGFX_PROBE)
            target_sources(mir_core PRIVATE native/src/platform/android/android_backend_jni.cpp)
        endif()
        if(MIR_RENDERER)
            target_sources(mir_core PRIVATE native/src/platform/android/android_raster_jni.cpp)
        endif()
        target_sources(mir_core PRIVATE native/src/platform/android/android_vulkan_preflight.cpp)
        target_link_libraries(mir_core PRIVATE android log EGL GLESv3 vulkan)
    endif()
endif()

option(MIR_DIRECT_SAMPLE "Build the opt-in Android Vulkan renderer" OFF)
if(ANDROID AND MIR_DIRECT_SAMPLE)
    include(native/Direct.cmake)
endif()

include(CTest)
option(MIR_REQUIRE_RASTER_GATE "Require the M40 host replay with exported fixtures" OFF)
if(MIR_REQUIRE_RASTER_GATE AND (NOT BUILD_TESTING OR CMAKE_CROSSCOMPILING OR
   NOT MIR_FIXTURES OR NOT EXISTS "${MIR_FIXTURES}/local.png"))
    message(FATAL_ERROR "M40 requires a host test build and exported MIR_FIXTURES")
endif()
if(MIR_BUILD_PROBE OR (BUILD_TESTING AND NOT CMAKE_CROSSCOMPILING))
    include(native/RasterSample.cmake)
endif()
if(MIR_BUILD_PROBE)
    target_sources(mir_core PRIVATE native/src/samples/raster_sample.cpp native/src/samples/marker_sample.cpp native/src/samples/dense_sample.cpp native/src/samples/track_sample.cpp native/src/samples/polygon_sample.cpp)
    target_include_directories(mir_core PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")
    target_compile_definitions(mir_core PRIVATE MIR_RASTER_SAMPLE=1)
endif()
if(BUILD_TESTING AND NOT CMAKE_CROSSCOMPILING)
    function(mir_test domain name)
        if(ARGC GREATER 2)
            set(extension "${ARGV2}")
        else()
            set(extension cpp)
        endif()
        add_executable(mir_${name} native/tests/${domain}/${name}.${extension})
        target_link_libraries(mir_${name} PRIVATE mir_core)
        add_test(NAME mir_${name} COMMAND mir_${name})
        set_tests_properties(mir_${name} PROPERTIES TIMEOUT 20)
    endfunction()
    set(MIR_FIXTURES "" CACHE PATH "Directory exported by RasterFixtureExporter")
    if(MIR_FIXTURES)
        mir_test(raster raster_gate_test)
        set_tests_properties(mir_raster_gate_test PROPERTIES ENVIRONMENT "MIR_FIXTURES=${MIR_FIXTURES}")
    endif()
    mir_test(samples transition_board_test)
    target_compile_definitions(mir_transition_board_test PRIVATE mir_raster_sample=mir_transition_board)
    target_sources(mir_transition_board_test PRIVATE verification/transition_board.cpp)
    target_include_directories(mir_transition_board_test PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")
    mir_test(samples raster_sample_test)
    target_sources(mir_raster_sample_test PRIVATE native/src/samples/raster_sample.cpp)
    target_include_directories(mir_raster_sample_test PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")
    mir_test(platform/android android_quad_buffer_test)
    target_compile_options(mir_android_quad_buffer_test PRIVATE -UNDEBUG)
    mir_test(markers marker_clip_test)
    target_compile_options(mir_marker_clip_test PRIVATE -UNDEBUG)
    mir_test(samples marker_sample_test)
    target_sources(mir_marker_sample_test PRIVATE native/src/samples/marker_sample.cpp)
    target_include_directories(mir_marker_sample_test PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")
    mir_test(samples dense_sample_test)
    target_sources(mir_dense_sample_test PRIVATE native/src/samples/dense_sample.cpp)
    mir_test(raster tile_fallback_test)
    mir_test(camera viewport_smoke_test)
    mir_test(core frame_scheduler_test)
    mir_test(core session_test)
    add_executable(mir_session_contract_test native/tests/core/session_contract_test.cpp)
    target_link_libraries(mir_session_contract_test PRIVATE mir_core)
    foreach(action IN ITEMS close detach revision cancel)
        add_test(NAME mir_session_contract_${action} COMMAND mir_session_contract_test ${action})
        set_tests_properties(mir_session_contract_${action} PROPERTIES TIMEOUT 20)
    endforeach()
    mir_test(raster tile_plan_test)
    foreach(test IN ITEMS plane_coverage_test footprint_test footprint_budget_test perspective_tiles_test)
        mir_test(raster ${test})
        target_compile_options(mir_${test} PRIVATE -UNDEBUG)
    endforeach()
    mir_test(graphics/bgfx plane_patch_test)
    target_compile_options(mir_plane_patch_test PRIVATE -UNDEBUG)
    mir_test(tiles capacity_test)
    mir_test(raster tile_border_test)
    mir_test(core abi_test c)
    target_compile_features(mir_abi_test PRIVATE c_std_11)
    mir_test(core abi_thread_test)
    mir_test(camera plane_test)
    foreach(test IN ITEMS perspective_test perspective_scale_test perspective_gesture_test anchor_range_test)
        mir_test(camera ${test})
        target_compile_options(mir_${test} PRIVATE -UNDEBUG)
    endforeach()
    mir_test(cartography cartography_test)
    foreach(test IN ITEMS geometry_cache geometry_tile contours indexed_tile vector_api hybrid_frame offline_tile vector_fragments label_layout glyph_atlas mvt_style mvt_mesh mvt_pipeline mvt)
        mir_test(vector ${test}_test)
        target_include_directories(mir_${test}_test PRIVATE native/src)
        target_compile_options(mir_${test}_test PRIVATE -UNDEBUG)
    endforeach()
    add_executable(mir_offline_scene_test native/tests/vector/offline_scene_test.cpp)
    target_link_libraries(mir_offline_scene_test PRIVATE mir_core)
    target_include_directories(mir_offline_scene_test PRIVATE native/src)
    target_compile_options(mir_offline_scene_test PRIVATE -UNDEBUG)
    add_test(NAME mir_offline_scene_test COMMAND mir_offline_scene_test "${CMAKE_CURRENT_BINARY_DIR}")
    target_link_libraries(mir_offline_tile_test PRIVATE ZLIB::ZLIB)
    mir_test(markers clusters_test)
    target_compile_options(mir_clusters_test PRIVATE -UNDEBUG)
    mir_test(markers symbols_test)
    mir_test(markers symbol_motion_test)
    mir_test(markers scene_motion_test)
    mir_test(markers symbol_frame_test)
    mir_test(markers marker_images_test)
    mir_test(geometry polygon_test)
    target_compile_options(mir_polygon_test PRIVATE -UNDEBUG)
    mir_test(samples polygon_sample_test)
    target_compile_options(mir_polygon_sample_test PRIVATE -UNDEBUG)
    target_sources(mir_polygon_sample_test PRIVATE native/src/samples/polygon_sample.cpp)
    foreach(track_test IN ITEMS track_blocks_test track_clip_test track_raster_test
                                track_coverage_test track_gradient_test track_detail_test track_missing_test
                                track_pick_test track_frame_test track_overlap_test track_scale_test
                                track_animation_test track_index_test track_api_test track_phase_frame_test)
        mir_test(geometry ${track_test})
        target_compile_options(mir_${track_test} PRIVATE -UNDEBUG)
    endforeach()
    mir_test(samples track_sample_test)
    target_compile_options(mir_track_sample_test PRIVATE -UNDEBUG)
    target_sources(mir_track_sample_test PRIVATE native/src/samples/track_sample.cpp)
    mir_test(markers photo_stack_test)
    target_compile_options(mir_photo_stack_test PRIVATE -UNDEBUG)
    mir_test(cartography geographic_lookup_test)
    mir_test(raster tile_requests_test)
    mir_test(raster tile_prefetch_test)
    mir_test(raster tile_decode_test)
    target_compile_definitions(mir_tile_decode_test PRIVATE MIR_TEST_PNG="${CMAKE_CURRENT_SOURCE_DIR}/native/tests/raster/png")
    mir_test(raster tile_cache_test)
    mir_test(raster raster_test)
    mir_test(camera camera_test c)
    target_compile_features(mir_camera_test PRIVATE c_std_11)
    mir_test(camera camera_motion_test)
    mir_test(camera camera_replay_test)
    target_compile_definitions(mir_camera_replay_test PRIVATE
        MIR_CAMERA_REPLAY="${CMAKE_CURRENT_SOURCE_DIR}/mir-test-support/src/main/resources/bes/max/mir/replay/m02-dense.tsv")
    mir_test(raster tile_transition_test)
    if(MIR_BGFX_PROBE AND UNIX)
        mir_test(graphics/bgfx bgfx_fatal_test)
        target_link_libraries(mir_bgfx_fatal_test PRIVATE bgfx)
        add_library(mir_test_start OBJECT native/tests/graphics/bgfx/bgfx_test_start.cpp)
        target_link_libraries(mir_test_start PRIVATE mir_graphics)
        mir_test(graphics/bgfx bgfx_exclusion_test)
        mir_test(graphics/bgfx bgfx_coordinator_test)
        mir_test(graphics/bgfx bgfx_geometry_test)
        mir_test(graphics/bgfx bgfx_roads_test)
        mir_test(graphics/bgfx bgfx_raster_test)
        mir_test(graphics/bgfx bgfx_composition_test)
        mir_test(graphics/bgfx bgfx_blend_test)
        mir_test(graphics/bgfx bgfx_theme_test)
        mir_test(graphics/bgfx bgfx_effect_test)
        mir_test(graphics/bgfx bgfx_comparison_test)
        mir_test(graphics/bgfx bgfx_relief_test)
        mir_test(graphics/bgfx bgfx_revision_patch_test)
        foreach(test IN ITEMS mir_bgfx_roads_test mir_bgfx_geometry_test mir_bgfx_raster_test mir_bgfx_composition_test mir_bgfx_blend_test mir_bgfx_theme_test mir_bgfx_effect_test mir_bgfx_comparison_test mir_bgfx_relief_test mir_bgfx_revision_patch_test)
            target_link_libraries(${test} PRIVATE bgfx mir_bgfx_shaders)
            target_compile_options(${test} PRIVATE -Wall -Wextra -Werror -UNDEBUG)
        endforeach()
        foreach(test IN ITEMS mir_bgfx_exclusion_test mir_bgfx_coordinator_test
                              mir_bgfx_roads_test mir_bgfx_geometry_test mir_bgfx_raster_test mir_bgfx_composition_test mir_bgfx_blend_test mir_bgfx_theme_test mir_bgfx_effect_test mir_bgfx_comparison_test mir_bgfx_relief_test mir_bgfx_revision_patch_test)
            target_compile_definitions(${test} PRIVATE mir_bgfx_start=mir_test_start)
            target_link_libraries(${test} PRIVATE mir_test_start)
        endforeach()
        target_link_libraries(mir_bgfx_coordinator_test PRIVATE bgfx)
        mir_test(samples probe_test)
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

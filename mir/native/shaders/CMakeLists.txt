# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

cmake_minimum_required(VERSION 3.22)
if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    project(MirBgfxShaders LANGUAGES CXX)
endif()

set(MIR_SHADERC "" CACHE FILEPATH "Pinned host shaderc executable")
set(MIR_SHADERC_SHA256 "" CACHE STRING "Expected SHA-256 of the host shaderc executable")
set(MIR_BGFX_SHADER_INCLUDE "" CACHE PATH "src directory of the pinned bgfx source tree")

if(NOT IS_ABSOLUTE "${MIR_SHADERC}" OR NOT EXISTS "${MIR_SHADERC}")
    message(FATAL_ERROR "Set MIR_SHADERC to the absolute path of the pinned host executable")
endif()
if(NOT IS_ABSOLUTE "${MIR_BGFX_SHADER_INCLUDE}"
   OR NOT EXISTS "${MIR_BGFX_SHADER_INCLUDE}/bgfx_shader.sh")
    message(FATAL_ERROR "Set MIR_BGFX_SHADER_INCLUDE to the pinned bgfx src directory")
endif()
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${MIR_SHADERC}")
file(SHA256 "${MIR_SHADERC}" shaderc_digest)
if(NOT shaderc_digest STREQUAL MIR_SHADERC_SHA256)
    message(FATAL_ERROR "shaderc SHA-256 mismatch (expected ${MIR_SHADERC_SHA256}, got ${shaderc_digest})")
endif()
execute_process(
    COMMAND "${MIR_SHADERC}" --version
    OUTPUT_VARIABLE shaderc_version
    OUTPUT_STRIP_TRAILING_WHITESPACE
    RESULT_VARIABLE shaderc_status
)
if(NOT shaderc_status STREQUAL "0"
   OR NOT shaderc_version STREQUAL "shaderc, bgfx shader compiler tool, version 1.19.176.")
    message(FATAL_ERROR "shaderc version mismatch (expected 1.19.176, got '${shaderc_version}')")
endif()
find_package(Python3 REQUIRED COMPONENTS Interpreter)

function(mir_compile_shader_variants program output_dir result)
    set(vulkan android spirv10-10)
    set(gles android 300_es)
    set(metal ios metal20-11)
    set(vs vertex)
    set(fs fragment)
    set(varying "${CMAKE_CURRENT_FUNCTION_LIST_DIR}/${program}.varying.def.sc")
    set(binaries)

    foreach(backend IN ITEMS vulkan gles metal)
        list(GET ${backend} 0 platform)
        list(GET ${backend} 1 profile)
        foreach(stage IN ITEMS vs fs)
            set(source "${CMAKE_CURRENT_FUNCTION_LIST_DIR}/${program}.${stage}.sc")
            set(binary "${output_dir}/${program}.${backend}.${stage}.bin")
            add_custom_command(
                OUTPUT "${binary}"
                COMMAND "${CMAKE_COMMAND}" -E make_directory "${output_dir}"
                COMMAND "${MIR_SHADERC}" -f "${source}" -o "${binary}.tmp"
                    --type "${${stage}}" --platform "${platform}" --profile "${profile}"
                    --varyingdef "${varying}" -i "${MIR_BGFX_SHADER_INCLUDE}" --Werror
                COMMAND "${CMAKE_COMMAND}" -E rename "${binary}.tmp" "${binary}"
                DEPENDS "${source}" "${varying}" "${MIR_SHADERC}"
                    "${MIR_BGFX_SHADER_INCLUDE}/bgfx_shader.sh" ${ARGN}
                VERBATIM
                COMMENT "Compiling ${program} ${backend} ${stage} shader"
            )
            list(APPEND binaries "${binary}")
        endforeach()
    endforeach()
    set("${result}" "${binaries}" PARENT_SCOPE)
endfunction()

set(variants "${CMAKE_CURRENT_BINARY_DIR}/variants")
mir_compile_shader_variants(fixture "${variants}" binaries)
set(embed "${CMAKE_CURRENT_SOURCE_DIR}/embed_shader_variants.py")
set(bundle "${CMAKE_CURRENT_BINARY_DIR}/bgfx_shaders.cpp")
add_custom_command(
    OUTPUT "${bundle}"
    COMMAND "${Python3_EXECUTABLE}" -B "${embed}" "${variants}" "${bundle}"
    DEPENDS "${embed}" ${binaries}
    VERBATIM
    COMMENT "Embedding bgfx fixture shader variants"
)

add_library(mir_bgfx_shaders STATIC "${bundle}")
target_compile_features(mir_bgfx_shaders PUBLIC cxx_std_20)
target_include_directories(mir_bgfx_shaders PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}/include")
set_target_properties(mir_bgfx_shaders PROPERTIES POSITION_INDEPENDENT_CODE ON)

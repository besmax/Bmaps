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

if(MIR_RENDERER AND "${MIR_SHADERC}" STREQUAL "")
    set(binaries "")
    function(mir_verify_shader_input relative expected)
        get_filename_component(path "${relative}" ABSOLUTE BASE_DIR "${CMAKE_CURRENT_SOURCE_DIR}")
        set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${path}")
        file(SHA256 "${path}" digest)
        if(NOT digest STREQUAL expected)
            message(FATAL_ERROR "Stale pinned shader input: ${relative}")
        endif()
        if(relative MATCHES "[.]bin$")
            set(binaries ${binaries} "${path}" PARENT_SCOPE)
        endif()
    endfunction()
    mir_verify_shader_input("fixture.fs.sc" "fa715f7d9c51c6b48827b53097576fe5c4461cffa0ca4f3022d4dd771f5f6d91")
    mir_verify_shader_input("fixture.varying.def.sc" "29c05623f49effa945e73f47cfa580dfc9739bba2fe822d1883aa35b868fc446")
    mir_verify_shader_input("fixture.vs.sc" "9c28868d2de02316e0ee91ed4745ffdc778ff76e000bc5be63c70cbc1512ad31")
    mir_verify_shader_input("prebuilt/fixture.gles.fs.bin" "f511ab8b85519651f3104e65f7413e61a2202ce2d04125f071a34339952f8975")
    mir_verify_shader_input("prebuilt/fixture.gles.vs.bin" "c47b4946684987de2232dea03db7b201b6e0a2f9177a93e4a317e71e0d954692")
    mir_verify_shader_input("prebuilt/fixture.metal.fs.bin" "9cb6599a2086800617842570f8011429ba90be2a1f1e29655a19e03206c5bdd4")
    mir_verify_shader_input("prebuilt/fixture.metal.vs.bin" "748377efdec97b103e85311027d522c80c72c2ba4b4c72b1e17fd5b21d9d0694")
    mir_verify_shader_input("prebuilt/fixture.vulkan.fs.bin" "9e9f29fc813d0fbc2620ed16e43fe936b67fcaf3f1040a39f5a23c0cd3ddd7c3")
    mir_verify_shader_input("prebuilt/fixture.vulkan.vs.bin" "a39e86d7ae6cee3df68af2a8ce2b4e31b8583f84029790d74efe35cfbab6f301")
    mir_verify_shader_input("../../deps/bgfx.lock.json" "6e847ff350b918b84dfe67c85f5b102803a25af5bdbb0441fd052f692b407b2b")
    set(variants "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt")
else()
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
endif()
find_package(Python3 REQUIRED COMPONENTS Interpreter)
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

if(TARGET mir_core)
    set(effect_manifest "${CMAKE_CURRENT_SOURCE_DIR}/effect.sha256")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${effect_manifest}")
    file(STRINGS "${effect_manifest}" entries)
    foreach(entry IN LISTS entries)
        string(SUBSTRING "${entry}" 0 64 expected)
        string(SUBSTRING "${entry}" 66 -1 relative)
        set(path "${CMAKE_CURRENT_SOURCE_DIR}/${relative}")
        set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${path}")
        file(SHA256 "${path}" digest)
        if(NOT digest STREQUAL expected)
            message(FATAL_ERROR "Stale effect shader: ${relative}")
        endif()
    endforeach()
    set(source "#include <mir/bgfx_shaders.hpp>\nnamespace mir::bgfx_shaders {\n")
    string(APPEND source "ProgramShaders effect(Backend backend) noexcept {\nswitch(backend) {\n")
    foreach(backend IN ITEMS Vulkan Gles Metal)
        string(TOLOWER "${backend}" stem)
        file(READ "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/effect.${stem}.fs.bin" bytes HEX)
        string(REGEX REPLACE "(..)" "0x\\1," bytes "${bytes}")
        string(APPEND source "case Backend::${backend}: { static constexpr uint8_t bytes[]{${bytes}}; return {fixture(backend).vertex, bytes}; }\n")
    endforeach()
    string(APPEND source "} return {}; }\n}\n")
    file(GENERATE OUTPUT "${CMAKE_CURRENT_BINARY_DIR}/effect.cpp" CONTENT "${source}")
    target_sources(mir_bgfx_shaders PRIVATE "${CMAKE_CURRENT_BINARY_DIR}/effect.cpp")
endif()

# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

# Adapt only the generated iOS translation unit. Keep the pinned source cache intact.
function(mir_metal_presentation)
    set(original "${BGFX_DIR}/src/renderer_mtl.cpp")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${original}")
    file(READ "${original}" source)
    set(allocate "MTL::CommandBuffer* presentCommandBuffer = m_cmd.alloc();")
    set(present "presentCommandBuffer->presentDrawable( (MTL::Drawable*)frameBuffer.m_swapChain->m_drawable);")
    set(commit "m_cmd.kick(false, false);")
    set(previous -1)
    foreach(site IN ITEMS allocate present commit)
        string(FIND "${source}" "${${site}}" first)
        string(FIND "${source}" "${${site}}" last REVERSE)
        if(first LESS_EQUAL previous OR NOT first EQUAL last)
            message(FATAL_ERROR "Review the pinned Metal flip implementation: missing, repeated or out-of-order ${site}")
        endif()
        set(previous ${first})
    endforeach()
    get_target_property(files bgfx SOURCES)
    list(LENGTH files before)
    list(REMOVE_ITEM files "${original}")
    list(LENGTH files after)
    math(EXPR removed "${before} - ${after}")
    if(NOT removed EQUAL 1)
        message(FATAL_ERROR "bgfx SOURCES must contain exactly one ${original}, found ${removed}")
    endif()

    string(REPLACE "${allocate}" "${allocate}
            MTL::Drawable* transactionDrawables[BGFX_CONFIG_MAX_FRAME_BUFFERS];
            uint32_t transactionCount = 0;" source "${source}")
    string(REPLACE "${present}" [=[
                        auto* drawable = (MTL::Drawable*)frameBuffer.m_swapChain->m_drawable;
                        if (MtlObjAccess::send<bool>(frameBuffer.m_swapChain->m_metalLayer, sel_registerName("presentsWithTransaction")))
                        {
                            drawable->retain();
                            transactionDrawables[transactionCount++] = drawable;
                        }
                        else
                        {
                            presentCommandBuffer->presentDrawable(drawable);
                        }]=] source "${source}")
    string(REPLACE "${commit}" [=[
            if (transactionCount) presentCommandBuffer->retain();
            m_cmd.kick(false, false);
            if (transactionCount)
            {
                presentCommandBuffer->waitUntilScheduled();
                for (uint32_t i = 0; i < transactionCount; ++i)
                {
                    transactionDrawables[i]->present();
                    transactionDrawables[i]->release();
                }
                presentCommandBuffer->release();
            }]=] source "${source}")
    set(output "${CMAKE_CURRENT_BINARY_DIR}/mir_renderer_mtl.cpp")
    # Substitute once so the C++ itself is never interpreted as a CMake template.
    file(CONFIGURE OUTPUT "${output}" CONTENT "@source@" @ONLY)
    list(APPEND files "${output}")
    set_property(TARGET bgfx PROPERTY SOURCES "${files}")
    set_source_files_properties("${output}" TARGET_DIRECTORY bgfx PROPERTIES
        COMPILE_OPTIONS "-ObjC++" INCLUDE_DIRECTORIES "${BGFX_DIR}/src")
endfunction()

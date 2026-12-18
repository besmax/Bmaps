# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


# Freeze the same M02 PNG payloads into both probes. No file IO during a frame.
set(images
    replay/local
    grid replay/dense-grid-1-1-0 replay/dense-grid-1-0-1 replay/dense-grid-1-1-1
    tint replay/dense-tint-1-1-0 replay/dense-tint-1-0-1
    replay/dense-labels-1-0-0 replay/dense-labels-1-1-0
    replay/sparse-base-17-65536-65536 replay/sparse-base-17-65537-65536
    replay/date-line-base-2-3-1 replay/date-line-base-2-0-1
)
set(data "")
set(views "")
foreach(image IN LISTS images)
    set(file "${CMAKE_CURRENT_LIST_DIR}/tests/raster/png/${image}.png")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${file}")
    file(READ "${file}" hex HEX)
    string(REGEX REPLACE "(..)" "0x\\1," pixels "${hex}")
    string(MAKE_C_IDENTIFIER "${image}" symbol)
    string(APPEND data "constexpr std::uint8_t ${symbol}[]{${pixels}};\n")
    string(APPEND views "${symbol},")
endforeach()
file(CONFIGURE OUTPUT raster_images.inc CONTENT
    "${data}constexpr std::span<const std::uint8_t> images[]{${views}};\n" @ONLY)

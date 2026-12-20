/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir

import bes.max.mir.cinterop.mir_track_render
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned

internal actual fun nativeTrackRender(
    xy: DoubleArray, runs: IntArray, values: DoubleArray, stops: DoubleArray, color: Int,
    scale: Double, angle: Double, stroke: Double, width: Int, height: Int, output: ByteArray,
): Boolean = xy.usePinned { points ->
    runs.usePinned { starts ->
        values.usePinned { samples ->
            stops.usePinned { ramp ->
                output.usePinned { pixels ->
                    mir_track_render(
                        points.addressOf(0), xy.size.toULong(), starts.addressOf(0), runs.size.toULong(),
                        if (values.isEmpty()) null else samples.addressOf(0), values.size.toULong(),
                        if (stops.isEmpty()) null else ramp.addressOf(0), stops.size.toULong(),
                        color, scale, angle, stroke, width, height,
                        pixels.addressOf(0).reinterpret(), output.size.toULong(),
                    ) == 0
                }
            }
        }
    }
}

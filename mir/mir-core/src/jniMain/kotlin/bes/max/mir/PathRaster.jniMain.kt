/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

internal actual fun nativeTrackRender(
    xy: DoubleArray, runs: IntArray, values: DoubleArray, stops: DoubleArray, color: Int,
    scale: Double, angle: Double, stroke: Double, width: Int, height: Int, output: ByteArray,
): Boolean = MirJni.available && MirJni.trackRender(xy, runs, values, stops, color, scale, angle, stroke, width, height, output)

internal actual fun nativeTrackIndex(xy: DoubleArray, values: DoubleArray, tolerance: Double, errors: DoubleArray) =
    MirJni.available && MirJni.trackIndex(xy, values, tolerance, errors)

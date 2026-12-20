/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import bes.max.mir.graphics.TextureImage

/**
 * Renders this path to a transparent premultiplied RGBA8 texture using the native CPU reference.
 * The [viewport] determines the world projection and the exact texture size. Returns null for
 * unsupported texture dimensions, unrepresentable geometry or an exhausted native draw budget.
 * [maxBytes] limits output storage in bytes, defaulting to 16 MiB. Over-budget requests return null.
 * This synchronous operation allocates a new image. Reuse it for unchanged paths and cameras.
 */
fun StyledPath.rasterize(viewport: SceneViewport, maxBytes: Int = 16 * 1024 * 1024): TextureImage? {
    val width = viewport.width
    val height = viewport.height
    if (width > 65535 || height > 65535 || width.toLong() * height > maxBytes / 4) return null
    if (geometry.vertexCount > Int.MAX_VALUE / 2) return null
    val camera = viewport.camera
    val xy = DoubleArray(geometry.vertexCount * 2)
    for (i in 0 until geometry.vertexCount) {
        val point = geometry[i]
        xy[2 * i] = point.x - camera.centerX
        xy[2 * i + 1] = point.y - camera.centerY
    }
    val runs = IntArray(geometry.runCount, geometry::runStart)
    val paint = style.paint
    val color = when (paint) {
        is StrokePaint.Solid -> paint.argb
        is StrokePaint.Gradient -> paint.missingColor
    }
    val ramp = (paint as? StrokePaint.Gradient)?.ramp
    if (ramp != null && ramp.stopCount > Int.MAX_VALUE / 2) return null
    val stops = if (ramp == null) doubleArrayOf() else ramp.packedStops()
    val rgba = ByteArray(width * height * 4)
    if (!nativeTrackRender(xy, runs, samples(), stops, color, camera.pixelsPerUnit,
            camera.clockwiseDegrees, style.widthPx, width, height, rgba)) return null
    return TextureImage(width, height, rgba)
}

private fun ColorRamp.packedStops(): DoubleArray {
    val packed = DoubleArray(stopCount * 2)
    for (i in 0 until stopCount) {
        val (level, argb) = this[i]
        packed[2 * i] = level
        packed[2 * i + 1] = argb.toDouble()
    }
    return packed
}

internal expect fun nativeTrackRender(
    xy: DoubleArray, runs: IntArray, values: DoubleArray, stops: DoubleArray, color: Int,
    scale: Double, angle: Double, stroke: Double, width: Int, height: Int, output: ByteArray,
): Boolean

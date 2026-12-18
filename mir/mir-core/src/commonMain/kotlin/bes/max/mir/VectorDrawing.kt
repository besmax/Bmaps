/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

internal class VectorPass(val paint: VectorPaint, val features: List<VectorFeature>)

/** Matching contours and paints for either CPU rendering or indexed submission. */
class VectorContours internal constructor(
    /** Coordinates in the original tile, including buffered vertices. */
    val paths: VectorPaths,
    /** Ordered paints with layer names bound to [paths]. */
    val style: VectorStyle,
)

/** Evaluate a palette over retained geometry without reading or decoding source bytes. */
fun VectorFeatures.evaluate(style: VectorStyle): VectorDrawing {
    val grouped = features.groupBy { it.layer to it.kind }
    val passes = style.paints.map { paint ->
        VectorPass(paint, grouped[paint.layer to paint.kind()].orEmpty())
    }
    return VectorDrawing(style.background, passes, VectorContours(paths, style))
}

private fun VectorPaint.kind() = if (width == null) VectorKind.POLYGON else VectorKind.LINE

/** Apply feature predicates and zoom stops to an immutable tile snapshot. */
fun VectorFeatures.evaluate(style: VectorFeatureStyle, zoom: Double): VectorDrawing {
    require(zoom.isFinite())
    val grouped = features.groupBy { it.layer to it.kind }
    val passes = style.visible(zoom).mapNotNull { rule ->
        val paint = rule.width?.let { rule.paint.copy(width = it.at(zoom)) } ?: rule.paint
        val candidates = grouped[paint.layer to paint.kind()].orEmpty()
        val selected = when (val filter = rule.filter) {
            VectorFilter.All -> candidates
            is VectorFilter.Has -> candidates.filter { filter.key in it.properties }
            is VectorFilter.Equal -> candidates.filter { it.properties[filter.key] == filter.value }
        }
        if (selected.isEmpty()) null else VectorPass(paint, selected)
    }
    return VectorDrawing(style.background, passes)
}

/** A snapshot of ordered paints and the source features selected by each pass. */
class VectorDrawing internal constructor(
    private val background: Int,
    internal val passes: List<VectorPass>,
    private val original: VectorContours? = null,
) {
    /** Overpaint this exact visible feature. Source IDs alone cannot disambiguate repeated IDs.
     * Reserve one of the 64 passes for the highlight. Input colors must be opaque.
     */
    fun highlight(feature: VectorFeature, argb: Int): VectorDrawing {
        require(argb ushr 24 == 255 && passes.size < 64)
        val pass = requireNotNull(passes.lastOrNull { it.features.any { item -> item === feature } })
        return VectorDrawing(background, passes + VectorPass(pass.paint.copy(argb = argb), listOf(feature)))
    }

    /** Return the original paths for an unfiltered palette. Filtered passes share a limit
     * of 1,048,576 packed floats. Return null if expanding the drawing would exceed it.
     */
    fun contours(): VectorContours? {
        original?.let { return it }
        var size = 0L
        for (pass in passes) for (feature in pass.features) {
            feature.forEachPath { _, count -> size += 2L + 2L * count }
            if (size > 1048576) return null
        }
        val values = FloatArray(size.toInt())
        var cursor = 0
        val paints = passes.mapIndexed { index, pass ->
            val header = (index + 1).toFloat() * if (pass.paint.width == null) -1 else 1
            for (feature in pass.features) {
                feature.forEachPath { start, count ->
                    values[cursor++] = header
                    values[cursor++] = count.toFloat()
                    for (i in start until start + count) {
                        values[cursor++] = feature.x(i)
                        values[cursor++] = feature.y(i)
                    }
                }
            }
            pass.paint.copy(layer = index.toString())
        }
        val paths = VectorPaths(values, cursor, paints.map { it.layer }, emptyList())
        return VectorContours(paths, VectorStyle(background, paints))
    }

    /** Paint one child using the same grid and limits as [VectorPaths.renderRgba]. */
    fun renderRgba(scale: Int = 1, x: Int = 0, y: Int = 0): ByteArray? {
        val pair = contours() ?: return null
        return pair.paths.renderRgba(pair.style, scale, x, y)
    }
}

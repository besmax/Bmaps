/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/** Immutable style for dense path rendering. Use opaque ARGB colors and up to 64 ordered paints. */
class VectorStyle private constructor(
    /** Opaque background underneath all visible layers. */
    val background: Int,
    private val rules: List<VectorPaint>,
    private val hidden: Set<String>,
) {
    /** Snapshot [paints] in draw order. Line widths are in output pixels from 0.001 through 64. */
    constructor(background: Int, paints: List<VectorPaint>) : this(background, paints.toList(), emptySet()) {
        require(background ushr 24 == 255 && rules.size <= 64)
        require(rules.all {
            it.layer.isNotEmpty() && '\u0000' !in it.layer && it.argb ushr 24 == 255 &&
                (it.width == null || it.width in 0.001..64.0)
        })
    }

    /** Snapshot of currently visible paints, preserving repeated passes over each layer. */
    val paints: List<VectorPaint> get() = rules.filterNot { it.layer in hidden }

    /** Return a style with all passes over the named source [layer] enabled or disabled.
     * Throws [IllegalArgumentException] when the layer has no paint.
     */
    fun withVisibility(layer: String, visible: Boolean): VectorStyle {
        require(rules.any { it.layer == layer })
        return VectorStyle(background, rules, if (visible) hidden - layer else hidden + layer)
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.roundToInt

/** A typed test on a source feature. Missing keys never equal a value. */
sealed interface VectorFilter {
    /** Accept every feature in the layer. */
    data object All : VectorFilter
    /** Match the presence of [key], including false and zero. */
    data class Has(
        /** Exact property key. */
        val key: String,
    ) : VectorFilter
    /** Compare both the MVT value type and the value. */
    data class Equal(
        /** Exact property key. */
        val key: String,
        /** Required value without numeric or string coercion. */
        val value: VectorValue,
    ) : VectorFilter
}

/** Linearly interpolated physical stroke width with clamped endpoints. */
data class VectorWidth(
    /** Lower zoom stop. */
    val fromZoom: Double,
    /** Width at and below the lower stop. */
    val fromPixels: Double,
    /** Upper zoom stop. */
    val toZoom: Double,
    /** Width at and above the upper stop. */
    val toPixels: Double,
) {
    init {
        require(fromZoom.isFinite() && toZoom.isFinite() && fromZoom < toZoom && (toZoom - fromZoom).isFinite())
        require(fromPixels in .001..64.0 && toPixels in .001..64.0)
    }

    internal fun at(zoom: Double): Double {
        val fraction = ((zoom - fromZoom) / (toZoom - fromZoom)).coerceIn(0.0, 1.0)
        return (fromPixels + (toPixels - fromPixels) * fraction).coerceIn(.001, 64.0)
    }
}

/** One back-to-front pass over matching source features. */
data class VectorRule(
    /** Layer, color and optional stroke. */
    val paint: VectorPaint,
    /** Additional property constraint. */
    val filter: VectorFilter = VectorFilter.All,
    /** Inclusive zoom threshold. */
    val minZoom: Double = Double.NEGATIVE_INFINITY,
    /** Exclusive zoom threshold. */
    val maxZoom: Double = Double.POSITIVE_INFINITY,
    /** Optional override for line paints. */
    val width: VectorWidth? = null,
) {
    init {
        require(minZoom < maxZoom && (width == null || paint.width != null))
    }
}

/** Immutable ordered style. Call [interpolate] for each animated theme sample. */
class VectorFeatureStyle private constructor(
    /** Opaque background color. */
    val background: Int,
    private val rules: List<VectorRule>,
    private val hidden: Set<String>,
) {
    /** Snapshot up to 64 ordered [rules], including repeated road passes. */
    constructor(background: Int, rules: List<VectorRule>) : this(background, rules.toList(), emptySet())

    init { VectorStyle(background, rules.map { it.paint }) }

    /** Compare visible and hidden rules so equivalent styles share cache entries. */
    override fun equals(other: Any?): Boolean = other is VectorFeatureStyle &&
        background == other.background && rules == other.rules && hidden == other.hidden

    /** Structural hash of the palette, ordered rules and hidden layers. */
    override fun hashCode(): Int = 31 * (31 * background + rules.hashCode()) + hidden.hashCode()

    /** Preserve rule order while hiding or restoring an entire source layer. */
    fun withVisibility(layer: String, visible: Boolean): VectorFeatureStyle {
        require(rules.any { it.paint.layer == layer })
        return VectorFeatureStyle(background, rules, if (visible) hidden - layer else hidden + layer)
    }

    /** Replace the background and every rule color, including currently hidden rules. */
    fun recolor(background: Int, colors: List<Int>): VectorFeatureStyle {
        require(colors.size == rules.size)
        return VectorFeatureStyle(background, rules.mapIndexed { i, r ->
            r.copy(paint = r.paint.copy(argb = colors[i]))
        }, hidden)
    }

    /** Blend compatible opaque RGB palettes at [fraction] in 0..1. Layout and visibility must match. */
    fun interpolate(other: VectorFeatureStyle, fraction: Double): VectorFeatureStyle {
        require(fraction in 0.0..1.0 && rules.size == other.rules.size && hidden == other.hidden)
        fun mix(a: Int, b: Int): Int {
            fun channel(shift: Int): Int {
                val start = a ushr shift and 255
                val end = b ushr shift and 255
                return (start + (end - start) * fraction).roundToInt() shl shift
            }
            return 0xff000000.toInt() or channel(16) or channel(8) or channel(0)
        }
        return recolor(mix(background, other.background), rules.mapIndexed { index, rule ->
            val target = other.rules[index]
            require(rule.copy(paint = rule.paint.copy(argb = target.paint.argb)) == target)
            mix(rule.paint.argb, target.paint.argb)
        })
    }

    internal fun visible(zoom: Double) = rules.filter {
        it.paint.layer !in hidden && zoom >= it.minZoom && zoom < it.maxZoom
    }
}

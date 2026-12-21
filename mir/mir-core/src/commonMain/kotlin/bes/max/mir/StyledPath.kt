/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * Immutable source for sampling a styled line across one or more continuous runs.
 * @property id Stable nonblank object identifier shared by all runs.
 * @property geometry Original world coordinates and breaks.
 * @property style Stroke appearance and selected paint.
 */
class StyledPath private constructor(
    val id: String,
    val geometry: PathGeometry,
    val style: StrokeStyle,
    private val channels: Map<String, PathValues>,
) {
    /**
     * Binds channels once. All channels must fit the supplied geometry.
     * @param id Stable object identifier.
     * @param geometry Source vertices and run boundaries.
     * @param style Initial style referencing an available channel or a solid color.
     * @param values Uniquely named channels, copied by reference into a private index.
     */
    constructor(id: String, geometry: PathGeometry, style: StrokeStyle, values: List<PathValues> = emptyList()) :
        this(id, geometry, style, values.associateBy { it.name }) {
        require(channels.size == values.size) { "Duplicate channel on path $id" }
        for (channel in values) {
            require(channel.fits(geometry)) { "Wrong sample count for channel ${channel.name} on path $id" }
        }
    }

    internal val selected = (style.paint as? StrokePaint.Gradient)?.let { paint ->
        requireNotNull(channels[paint.channel]) { "Missing channel ${paint.channel} on path $id" }
    }

    init { require(id.isNotBlank()) { "Blank path ID" } }

    internal fun samples(): DoubleArray = selected?.copySamples() ?: doubleArrayOf()

    /** Returns whether a gradient can reference [name] on this path. */
    fun hasChannel(name: String): Boolean = name in channels

    /** Returns a view with [style] sharing the original identity, geometry and channels. */
    fun withStyle(style: StrokeStyle): StyledPath = StyledPath(id, geometry, style, channels)

    /**
     * Samples straight ARGB8 at [fraction] in [0, 1] on a zero-based original [segment].
     * Fractions at a shared vertex belong to the explicitly selected edge.
     */
    fun colorAt(segment: Int, fraction: Double): Int {
        require(segment in 0 until geometry.segmentCount) { "Invalid segment $segment on path $id" }
        require(fraction in 0.0..1.0) { "Invalid segment fraction $fraction" }
        return when (val paint = style.paint) {
            is StrokePaint.Solid -> paint.argb
            is StrokePaint.Gradient -> {
                val value = checkNotNull(selected).sample(geometry, segment, fraction)
                if (value.isNaN()) paint.missingColor else paint.ramp.colorAt(value)
            }
        }
    }
}

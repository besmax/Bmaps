/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/** Color source for an open stroke. */
sealed interface StrokePaint {
    /**
     * Uniform stroke color.
     * @property argb Straight ARGB8 color.
     */
    data class Solid(val argb: Int) : StrokePaint

    /**
     * Numeric channel mapped to a color scale.
     * @property channel Name of an attached channel.
     * @property ramp Scale applied after numeric interpolation.
     * @property missingColor Straight ARGB8 color for missing measurements.
     */
    data class Gradient(val channel: String, val ramp: ColorRamp, val missingColor: Int) : StrokePaint {
        init { require(channel.isNotBlank()) { "Blank gradient channel" } }
    }
}

/**
 * Appearance independent of coordinates and sample storage.
 * @property widthPx Positive finite width in physical pixels.
 * @property paint Uniform color or named channel mapping.
 */
data class StrokeStyle(val widthPx: Double, val paint: StrokePaint) {
    internal val brush by lazy { bes.max.mir.graphics.StrokeBrush(this) }

    init { require(widthPx.isFinite() && widthPx > 0) { "Invalid stroke width $widthPx" } }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

enum class ClusterLod { DOT, ICON, DETAIL }

/** Use the same continuous zoom units for thresholds, hysteresis and samples. */
class ClusterLodPolicy(
    private val iconZoom: Double = 3.0,
    private val detailZoom: Double = 6.0,
    private val hysteresis: Double = 0.25,
) {
    init {
        require(iconZoom.isFinite() && detailZoom.isFinite() && iconZoom < detailZoom)
        require(hysteresis.isFinite() && hysteresis >= 0.0)
    }

    /**
     * An explicit override wins. In automatic mode, selected and expanded objects show full detail.
     * Keep [previous] per stable ID and pass null to make a fresh decision after changing policies.
     */
    fun resolve(
        zoom: Double,
        previous: ClusterLod? = null,
        selected: Boolean = false,
        expanded: Boolean = false,
        override: ClusterLod? = null,
    ): ClusterLod {
        require(zoom.isFinite())
        if (override != null) return override
        if (selected || expanded) return ClusterLod.DETAIL
        fun reached(threshold: Double, level: ClusterLod): Boolean = when {
            previous == null -> zoom >= threshold
            previous >= level -> zoom >= threshold - hysteresis
            else -> zoom >= threshold + hysteresis
        }
        return when {
            reached(detailZoom, ClusterLod.DETAIL) -> ClusterLod.DETAIL
            reached(iconZoom, ClusterLod.ICON) -> ClusterLod.ICON
            else -> ClusterLod.DOT
        }
    }
}

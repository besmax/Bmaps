/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/** Artwork levels in order of increasing detail. */
enum class ClusterLod {
    /** Compact point representation for distant or dense views. */
    DOT,

    /** Intermediate symbol representation. */
    ICON,

    /** Full artwork for close views or emphasized objects. */
    DETAIL,
}

/**
 * Chooses marker detail in continuous zoom units.
 * @param iconZoom Threshold for entering icon detail with no previous state.
 * @param detailZoom Threshold for full detail. Must exceed [iconZoom].
 * @param hysteresis Nonnegative offset on either side of each threshold when a previous level exists.
 */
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
     * Chooses an artwork level at finite [zoom]. [override] takes precedence. Otherwise a [selected]
     * or [expanded] object receives full detail. Keep [previous] per stable ID to apply hysteresis,
     * or pass null for a fresh threshold decision after changing policies.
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

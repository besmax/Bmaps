/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose.vector

/** A point or road label in caller coordinates [P]. Keep paths immutable during placement. */
data class LabelCandidate<P : Any>(
    /** Single line to shape. */
    val text: String,
    /** World anchor. */
    val point: P,
    /** Alpha multiplier in [0, 1]. */
    val opacity: Float,
    /** Horizontal axis displacement for straight roads. */
    val dx: Double = 0.0,
    /** Vertical axis displacement for straight roads. */
    val dy: Double = 0.0,
    /** Connected world points for curved roads. */
    val path: List<P> = emptyList(),
    /** Caller namespace separating unrelated fragments. */
    val source: String = "",
    /** Higher values are measured first. */
    val priority: Int = if (path.isEmpty() && dx == 0.0 && dy == 0.0) 2 else 1,
) {
    /** Whether the label follows a road. */
    val road get() = path.isNotEmpty() || dx != 0.0 || dy != 0.0
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose.vector

/**
 * Freeze placement priority at a fixed camera pose. Use immutable source keys [S], pose keys [V]
 * and world points [P]. Keep a separate history for each independently presented surface.
 */
class LabelHistory<S : Any, V : Any, P : Any> {
    private var source: S? = null
    private var pose: V? = null
    private var prior = emptyList<LabelCandidate<P>>()
    private var visible = emptyList<LabelCandidate<P>>()

    /** Return the previous pose's anchors for [nextSource] and [nextPose]. */
    fun anchors(nextSource: S, nextPose: V): List<LabelCandidate<P>> = when {
        source != nextSource -> emptyList()
        pose == nextPose -> prior
        else -> visible
    }

    /** Record immutable [names] for [nextSource] at [nextPose] after successful composition. */
    fun present(nextSource: S, nextPose: V, names: List<LabelCandidate<P>>) {
        prior = anchors(nextSource, nextPose)
        source = nextSource
        pose = nextPose
        visible = names
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ClusterLodPolicyTest {
    private val policy = ClusterLodPolicy(iconZoom = 2.0, detailZoom = 5.0, hysteresis = .25)

    @Test
    fun initialDetailAndLargeJumpsUseTheFullRange() {
        assertEquals(ClusterLod.DOT, policy.resolve(-1.0))
        assertEquals(ClusterLod.ICON, policy.resolve(2.0))
        assertEquals(ClusterLod.DETAIL, policy.resolve(5.0))
        assertEquals(ClusterLod.DETAIL, policy.resolve(9.0, ClusterLod.DOT))
        assertEquals(ClusterLod.DOT, policy.resolve(1.0, ClusterLod.DETAIL))
    }

    @Test
    fun jitterAroundEitherThresholdKeepsTheLastDecisionUntilTheOppositeBoundary() {
        var previous = ClusterLod.DOT
        val zooms = listOf(2.1, 2.25, 1.99, 1.75, 1.74, 4.99, 5.1, 5.25, 5.0, 4.75, 4.74)
        val actual = zooms.map { zoom -> policy.resolve(zoom, previous).also { previous = it } }
        assertEquals(
            listOf(ClusterLod.DOT, ClusterLod.ICON, ClusterLod.ICON, ClusterLod.ICON, ClusterLod.DOT,
                ClusterLod.ICON, ClusterLod.ICON, ClusterLod.DETAIL, ClusterLod.DETAIL, ClusterLod.DETAIL, ClusterLod.ICON),
            actual,
        )
        val exact = ClusterLodPolicy(2.0, 5.0, 0.0)
        for (prior in ClusterLod.entries) {
            assertEquals(ClusterLod.ICON, exact.resolve(2.0, prior))
            assertEquals(ClusterLod.DETAIL, exact.resolve(5.0, prior))
        }
    }

    @Test
    fun manualDetailHasPriorityAndAutomaticSelectionIsLocalToTheCaller() {
        assertEquals(ClusterLod.DETAIL, policy.resolve(.1, selected = true))
        assertEquals(ClusterLod.DETAIL, policy.resolve(.1, expanded = true))
        for (mode in ClusterLod.entries) {
            assertEquals(mode, policy.resolve(12.0, selected = true, expanded = true, override = mode))
        }
        assertEquals(ClusterLod.DOT, policy.resolve(.1))
    }

    @Test
    fun invalidThresholdsAndSamplesAreRejected() {
        assertFailsWith<IllegalArgumentException> { ClusterLodPolicy(5.0, 5.0) }
        assertFailsWith<IllegalArgumentException> { ClusterLodPolicy(Double.NaN, 1.0) }
        assertFailsWith<IllegalArgumentException> { ClusterLodPolicy(hysteresis = -.1) }
        assertFailsWith<IllegalArgumentException> { ClusterLodPolicy(hysteresis = Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { policy.resolve(Double.NaN) }
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.test.Test
import kotlin.test.assertEquals

class MetalSurfaceLifecycleTest {
    private val marker = ProbeFrame(8L, 3f, 4f)
    private val events = mutableListOf<String>()
    private val probe = MetalProbe(
        onDrawableSizeChanged = { width, height -> events.add("size ${width}x$height") },
        draw = {
            events.add("draw ${it.width}x${it.height} at ${it.marker.timestampNanos}")
            true
        },
    )

    @Test
    fun firstDrawableBelongsToAttachedSnapshot() {
        probe.update(false, null)
        probe.layout(40.0, 20.0, 2.0, active = true)
        probe.update(false, marker)
        assertEquals(listOf("size 80x40", "draw 80x40 at 8"), events)
    }

    @Test
    fun publishesPhysicalSizeBeforeDrawingAndOnlyWhenItChanges() {
        probe.layout(40.0, 20.0, 2.0, active = false)
        probe.update(false, marker)
        probe.layout(0.1, 20.0, 2.0, active = true)
        assertEquals(emptyList(), events)

        probe.layout(40.25, 20.0, 2.0, active = true)
        probe.layout(40.3, 20.0, 2.0, active = true)
        probe.layout(40.25, 20.0, 3.0, active = true)

        assertEquals(
            listOf("size 81x40", "draw 81x40 at 8", "size 121x60", "draw 121x60 at 8"),
            events,
        )
    }

    @Test
    fun withdrawsWhenInactiveOrEmptyAndRestoresWithLatestFrame() {
        probe.layout(40.0, 20.0, 2.0, active = true)
        probe.update(false, marker)
        probe.layout(40.0, 20.0, 2.0, active = false)
        probe.layout(40.0, 20.0, 2.0, active = false)
        probe.update(false, marker.copy(timestampNanos = 9))
        probe.layout(40.0, 20.0, 2.0, active = true)
        probe.layout(40.0, 0.0, 2.0, active = true)
        probe.layout(0.0, 20.0, 2.0, active = true)
        probe.layout(40.0, 20.0, 2.0, active = true)

        assertEquals(
            listOf(
                "size 80x40", "draw 80x40 at 8", "size 0x0",
                "size 80x40", "draw 80x40 at 9", "size 0x0",
                "size 80x40", "draw 80x40 at 9",
            ),
            events,
        )
    }

    @Test
    fun releaseWithdrawsOnceAndLateCallbacksCannotRestoreTheOldSurface() {
        probe.layout(40.0, 20.0, 2.0, active = true)
        probe.dispose()
        probe.dispose()
        probe.layout(90.0, 60.0, 3.0, active = true)
        probe.update(false, marker)
        probe.layout(0.0, 0.0, 1.0, active = false)

        assertEquals(listOf("size 80x40", "size 0x0"), events)
    }

    @Test
    fun releaseAfterWithdrawalDoesNotWithdrawAgain() {
        probe.layout(40.0, 20.0, 2.0, active = true)
        probe.layout(40.0, 20.0, 2.0, active = false)
        probe.dispose()

        assertEquals(listOf("size 80x40", "size 0x0"), events)
    }
}

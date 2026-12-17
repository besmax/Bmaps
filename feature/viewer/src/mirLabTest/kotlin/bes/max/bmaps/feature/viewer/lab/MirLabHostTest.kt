/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.model.PackageState
import kotlin.test.*

class MirLabHostTest {
    @Test fun onlyCompletedPackagesMayBeOpened() {
        assertEquals(setOf(PackageState.READY), labPackageQuery().states)
    }

    @Test fun switchPreservesPoseAndSelectionAndIgnoresRetiredCallbacks() {
        val first = MirLabHost(viewport = MapViewport(MapPoint(.65,.4),3.0),
            playback = MirLabPlayback(1890,true,17,17))
        val next = first.switch()
        assertFalse(next.mir)
        assertEquals(first.playback,next.playback)
        assertEquals(first.viewport,next.viewport)
        assertSame(next,next.failed(first.revision))
        assertTrue(next.failed(next.revision).mir)
    }
}

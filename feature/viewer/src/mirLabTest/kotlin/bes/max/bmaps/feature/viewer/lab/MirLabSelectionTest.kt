/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.*
import kotlin.test.*

class MirLabSelectionTest {
    @Test fun expandedContentFollowsTheSceneClockWithoutDependingOnTheRendererBatch() {
        val scene = MirLabScene(41, MirLabPreset.HYBRID_SELECTION, MirLabDensity.N1K)
        val active = MirLabPlayback().select(813)
        repeat(120) { frame ->
            val t = frame * 16L
            val point = requireNotNull(scene.objectById(813, t)).position
            val marker = requireNotNull(labCalloutMarker(scene, active, t))
            assertEquals("813", marker.id)
            assertEquals(point, marker.position)
            assertFalse(marker.gpu)
        }
        assertNull(labCalloutMarker(scene, active.dismissSelection(), 0L))
    }

    @Test fun photoSelectionPreservesTheActualPhotoAndDismissalOnlyClearsTheSelection() {
        val scene = MirLabPlayback(elapsedMillis = 703, paused = true)
        val active = scene.select(7)
        val photo = MapMarker("7", MapPoint(.2,.3), "photo", androidx.compose.ui.graphics.Color.Red, "", gpu = true)
        val open = photo.withSelection(active)
        assertEquals("photo", open.icon)
        assertEquals("files/lab/photo3.jpg", mirLabPhotoPath(open.id))
        assertEquals(MapMarkerAnchor.BOTTOM_CENTER, open.anchor)
        assertEquals(scene, active.dismissSelection())
        assertEquals(scene, scene.dismissSelection())
        assertEquals(photo, photo.withSelection(active.dismissSelection()))
    }

    @Test fun clusterAndLocationRemainIdentifiableInTheCallout() {
        for (icon in listOf("gps", "cluster", "card")) {
            val marker = MapMarker("4", MapPoint(.2,.3), icon, androidx.compose.ui.graphics.Color.Red, "13", gpu = true)
            val chosen = marker.withSelection(MirLabPlayback().select(4))
            assertEquals(icon, chosen.icon)
            assertEquals("13", chosen.label)
            assertFalse(chosen.gpu)
        }
    }

    @Test fun oneOwnerDuringSelectionRetargetAndReturn() {
        val original = MapMarker("7", MapPoint(.2,.3), "pin", androidx.compose.ui.graphics.Color.Red, "", gpu = true)
        val idle = MirLabPlayback()
        val open = idle.select(7)
        val live = original.withSelection(open)
        assertFalse(live.gpu)
        assertEquals("hybrid", live.icon)
        assertEquals(original.position, live.position)
        assertEquals(original.id, live.id)
        assertTrue(original.withSelection(open.select(8)).gpu)
        assertEquals(idle, open.select(7))
    }
}

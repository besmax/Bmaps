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
import kotlin.test.assertNull

class LayerWorkflowTest {
    private val scene = MirScene()
    private val view = SceneViewport(Camera(0.0, 0.0, 1.0, 0.0), 400, 200)
    private val center = ScenePoint(200.0, 100.0)
    private val image = SceneImage(1, 1, byteArrayOf(0, 0, 0, -1))
    private fun pin(id: String) = SceneMarker(id, ScenePoint(0.0, 0.0), image, 20.0)

    @Test fun offlineLayersPickFromTheTopAndKeepPreviousFrames() {
        val places = SceneLayer("places", listOf(pin("hut")))
        val notes = SceneLayer("notes", listOf(pin("photo")))
        scene.replace(listOf(places, notes))
        val before = scene.frame(view)
        scene.replace(listOf(notes, places))
        assertEquals("hut", scene.frame(view).pick(center))
        assertEquals("photo", before.pick(center))
    }

    @Test fun navigationKeepsTheCursorIndependentOfNearbyPlaces() {
        val places = SceneLayer("places", listOf("a", "b").map { pin(it).copy(clusterGroup = "poi") })
        scene.replace(listOf(places, SceneLayer("navigation", listOf(pin("gps")))))
        assertEquals("gps", scene.frame(view).pick(center))
    }

    @Test fun imageInspectionReleasesTheOverlayWhenTheDocumentCloses() {
        scene.replace(listOf(SceneLayer("annotations", listOf(pin("pixel")))))
        assertEquals("pixel", scene.frame(view).pick(center))
        scene.replace(emptyList())
        assertNull(scene.frame(view).pick(center))
    }
}

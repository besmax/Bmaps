/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationEditorState
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationHit
import bmaps.feature.viewer.generated.resources.*
import kotlin.test.*

class ViewerInteractionTest {
    private val vector = ViewerState(vectorOnly = true)
    private val editor = AnnotationEditorState()

    @Test
    fun vectorMapsOfferLocationAndTheObjectPanelWithoutOfflineLayers() {
        val controls = vector.controls
        assertTrue(controls.locationEnabled)
        assertFalse(controls.layersVisible)
        assertFalse(controls.layersEnabled)
        assertTrue(vector.acceptsLongPress(editor, picking = false, navigating = false))
    }

    @Test
    fun longPressRespectsScreenAndEditorOwnership() {
        assertFalse(vector.acceptsLongPress(editor, picking = true, navigating = false))
        assertFalse(vector.acceptsLongPress(editor, picking = false, navigating = true))
        assertFalse(vector.copy(immersive = true).acceptsLongPress(editor, false, false))
        assertFalse(vector.acceptsLongPress(editor.copy(busy = true), false, false))
        assertFalse(ViewerState().controls.locationEnabled)
        assertFalse(vector.copy(error = Res.string.viewer_close_error).controls.locationEnabled)
    }

    @Test
    fun startPickPrecedesImmersionAndCenterModeOnlyAcceptsVertices() {
        val route = "track:object-route:route42~part"
        val hit = AnnotationHit.Vertex(2)
        assertEquals(ViewerTap.PickStart, viewerTap(route, null, picking = true, immersive = true, centerMode = true))
        assertNull(viewerTap(route, null, false, true, false))
        assertNull(viewerTap(route, null, false, false, true))
        assertEquals(ViewerTap.Annotation(hit), viewerTap("vertex", hit, false, false, true))
        assertEquals(ViewerTap.Route("route42"), viewerTap(route, null, false, false, false))
        val track = "track:recorded:part~2"
        assertEquals(ViewerTap.Recording(track), viewerTap(track, null, false, false, false))
        assertNull(viewerTap("unknown", null, false, false, false))
    }
}

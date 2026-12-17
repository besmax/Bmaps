/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import androidx.compose.ui.graphics.Color
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.feature.viewer.annotations.presentation.*
import kotlin.test.*

class ViewerNativeMarkersTest {
    private val point = MapPoint(.3, .7)
    private val pin = MapMarker(objectOverlayId("a"), point, "place", Color(0x807236be), "named", MapMarkerAnchor.CENTER)
    private val hit = AnnotationHit.Object("a")
    private val state = AnnotationEditorState()
    private val image = checkNotNull(MapMarkerImage.rgba(1, 1, byteArrayOf(-1, -1, -1, -1)))

    @Test
    fun onlyMirWithoutAssistiveNavigationMigratesLiveSemantics() {
        assertTrue(useViewerNativeMarkers(mir = true, assistiveNavigation = false))
        assertFalse(useViewerNativeMarkers(mir = false, assistiveNavigation = false))
        assertFalse(useViewerNativeMarkers(mir = true, assistiveNavigation = true))
    }

    @Test
    fun savedAndUnknownIconUseCatalogPlacemarkTintAndGeographicTip() {
        val style = ViewerMarkerStyle.Place(pin.color.copy(alpha = 1f))
        assertEquals(style, viewerMarkerStyle(pin, hit, state))
        assertEquals(style, viewerMarkerStyle(pin.copy(icon = "old-import"), hit, state))
        val art = viewerPlaceArtwork(image, 72f, 24f, 22f)
        val native = viewerNativeMarker(pin, style, art)
        assertEquals(pin.copy(gpu = true, artwork = art), native)
        assertEquals(0f, (22f - 12f) * 72f / 24f + art.pose.offsetY)
        assertSame(pin, viewerNativeMarker(pin, style, null))
    }

    @Test
    fun calloutMoveDeleteDraftAndVertexKeepTheirLiveOwner() {
        for (ui in listOf(AnnotationObjectUiState(calloutOpen = true), AnnotationObjectUiState(moving = true),
            AnnotationObjectUiState(deleteConfirmation = true))) {
            val layer = AnnotationLayerState(AnnotationKind.MARKER, objectStates = mapOf("a" to ui))
            assertNull(viewerMarkerStyle(pin, hit, state.copy(layers = listOf(layer))))
        }
        val draft = Annotation("a", AnnotationKind.MARKER, listOf(GeographicCoordinate(0.0, 0.0)))
        assertNull(viewerMarkerStyle(pin, hit, state.copy(draft = draft)))
        assertNull(viewerMarkerStyle(pin, AnnotationHit.Vertex(0), state))
        assertNull(viewerMarkerStyle(pin, null, state))
    }

    @Test
    fun clusterKeepsMembershipHitIdCenterAndPriorityWithOpaqueArtworkModulation() {
        val group = AnnotationHit.Cluster(listOf("a", "b", "c"))
        val marker = pin.copy(id = clusterOverlayId(group.ids), color = Color.Unspecified, label = "3", zIndex = 1f)
        val style = ViewerMarkerStyle.Cluster(3)
        assertEquals(style, viewerMarkerStyle(marker, group, state))
        val art = MapMarkerArtwork(image, 88f)
        assertEquals(marker.copy(gpu = true, color = Color.White, artwork = art), viewerNativeMarker(marker, style, art))
        assertSame(marker, viewerNativeMarker(marker, style, null))
    }

    @Test
    fun liveFallbackKeepsHigherAndLaterEqualPriorityAnnotationsAboveIt() {
        val style = ViewerMarkerStyle.Place(Color.Red)
        val cluster = ViewerMarkerStyle.Cluster(2)
        val sequence = listOf(pin, pin.copy(id = "live"), pin.copy(id = "later"), pin.copy(id = "cluster", zIndex = 1f))
        val art = MapMarkerArtwork(image)
        val result = viewerMarkerOwners(sequence, listOf(style, null, style, cluster), mapOf(style to art, cluster to art))
        assertEquals(listOf(true, false, false, false), result.map { it.gpu })
        assertEquals(sequence.map { it.id }, result.map { it.id })
    }

    @Test
    fun hiddenCatalogLayerSuppliesNoNativeCandidate() {
        val saved = Annotation("a", AnnotationKind.MARKER, listOf(GeographicCoordinate(0.0, 0.0)))
        val pyramid = TilePyramid(ZoomRange(0, 2))
        val shown = state.copy(catalogReady = true, catalog = listOf(saved))
        val overlays = annotationOverlays(shown, pyramid)
        val marker = overlays.markers.single()
        assertTrue(viewerMarkerStyle(marker, overlays.targets[marker.id], shown) is ViewerMarkerStyle.Place)
        val hidden = shown.copy(layers = shown.layers.map { it.copy(visible = false) })
        assertTrue(annotationOverlays(hidden, pyramid).markers.isEmpty())
    }

    @Test
    fun budgetAccountsForDistinctPathAndExternalImagesBeforeViewerStyles() {
        val path = MapPath("p", emptyList(), Color.Blue)
        val external = pin.copy(gpu = true, artwork = MapMarkerArtwork(image))
        val budget = viewerArtworkBudget(listOf(path, path.copy(id = "copy")), listOf(external, external.copy(id = "other")))
        assertEquals(13, budget.slots)
        assertTrue(budget.accept(64, 64))
        assertEquals(12, budget.slots)
        assertFalse(budget.accept(2048, 2048))
        assertEquals(12, budget.slots)
        repeat(12) { assertTrue(budget.accept(1, 1)) }
        assertFalse(budget.accept(1, 1))
        val bytes = viewerArtworkBudget(emptyList(), emptyList())
        assertTrue(bytes.accept(512, 512))
        assertFalse(bytes.accept(512, 512))
        assertTrue(bytes.accept(256, 256))
    }

    @Test
    fun snapshotConvertsTintAndAntialiasCoverageToPremultipliedRgba() {
        assertContentEquals(byteArrayOf(32, 64, -128, -128, 0, 0, 0, 0),
            viewerMarkerRgba(intArrayOf(0x804080ff.toInt(), 0x00ffffff)))
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapMarkerArtwork
import bes.max.bmaps.core.mapengine.overlay.MapMarkerImage
import bes.max.bmaps.core.mapengine.overlay.MapPath
import androidx.compose.ui.graphics.Color
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.feature.viewer.annotations.presentation.*
import androidx.compose.ui.unit.IntSize
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import bes.max.bmaps.core.sharing.PickedDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlin.test.*

class ViewerNativeMarkersTest {
    private val point = MapPoint(.3, .7)
    private val pin = MapMarker(objectOverlayId("a"), point, "place", Color(0x807236be), "named", MapMarkerAnchor.CENTER)
    private val hit = AnnotationHit.Object("a")
    private val state = AnnotationEditorState()
    private val image = checkNotNull(MapMarkerImage.rgba(1, 1, byteArrayOf(-1, -1, -1, -1)))

    private val pyramid = TilePyramid(ZoomRange(0, 5))
    private val camera = MapCameraSnapshot(1, pyramid, MapViewport(), MapWindow(0.0, 0.0, 1.0, 1.0),
        IntSize(1024, 1024), .125, 4096.0)

    private fun saved(id: String, x: Double) = Annotation(id, AnnotationKind.MARKER,
        listOf(checkNotNull(pyramid.coordinateAt(MapPoint(x, .5)))), name = "Saved $id")

    @Test
    fun photoPickSurvivesSurfaceReplacementButRejectsChangedSelection() {
        val selected = state.copy(items = listOf(saved("a", .5)), layers = listOf(AnnotationLayerState(
            AnnotationKind.MARKER, objectStates = mapOf("a" to AnnotationObjectUiState(calloutOpen = true)))))
        assertTrue(selected.copy(overlayRevision = 42).acceptsPhoto("a"))
        assertFalse(selected.acceptsPhoto("b"))
        assertFalse(selected.copy(items = emptyList()).acceptsPhoto("a"))
        assertFalse(selected.copy(busy = true).acceptsPhoto("a"))
    }

    @Test
    fun sessionPhotosStayWithTheirMarkerAndStopAtFour() = runTest {
        val session = ViewerPhotoSession()
        var disposed = 0
        fun document() = PickedDocument("photo", { Buffer().apply { writeByte(1) } }, { disposed++ })
        repeat(4) { index ->
            assertTrue(session.add("a", document(), { true }) { image })
            val preview = checkNotNull(session.previews["a"])
            assertEquals(index + 1, preview.thumbnails.size)
            assertEquals(if (index == 0) 128 else 192, preview.image.width)
        }
        assertFalse(session.add("a", document(), { true }) { error("Full") })
        assertEquals(5, disposed)
        val selected = state.copy(layers = listOf(AnnotationLayerState(AnnotationKind.MARKER,
            objectStates = mapOf("a" to AnnotationObjectUiState(calloutOpen = true)))))
        val style = assertIs<ViewerMarkerStyle.Photo>(viewerMarkerStyle(pin, hit, selected, photos = session.previews))
        assertSame(session.previews.getValue("a").image, style.image)
        assertTrue(style.selected)
        val moving = selected.copy(layers = listOf(AnnotationLayerState(AnnotationKind.MARKER,
            objectStates = mapOf("a" to AnnotationObjectUiState(moving = true)))))
        assertNull(viewerMarkerStyle(pin, hit, moving, photos = session.previews))
        assertNull(viewerMarkerStyle(pin, hit, selected, photos = ViewerPhotoSession().previews))
        assertIs<ViewerMarkerStyle.Photo>(viewerMarkerStyle(pin, hit, state, photos = session.previews))
        assertIs<ViewerMarkerStyle.Place>(viewerMarkerStyle(pin, AnnotationHit.Object("b"), state, photos = session.previews))
        assertSame(pin, viewerNativeMarker(pin, style, null))
        assertEquals(pin.copy(gpu = true, artwork = MapMarkerArtwork(style.image), color = Color.White),
            viewerNativeMarker(pin, style, MapMarkerArtwork(style.image)))
        assertSame(style.image, session.livePhoto(hit, selected))
        assertNull(session.livePhoto(hit, moving))
        session.reconcile(state.copy(catalogReady = false))
        assertTrue("a" in session.previews)
        session.reconcile(state.copy(catalogReady = true, catalog = listOf(saved("b", .3))))
        assertTrue(session.previews.isEmpty())
        assertTrue(session.add("a", document(), { true }) { image })
        session.clear("a")
        assertNull(viewerMarkerStyle(pin, hit, selected, photos = session.previews))
    }

    @Test
    fun photoFailureRetirementAndCancellationDisposeWithoutPublishing() = runTest {
        val session = ViewerPhotoSession()
        var disposed = 0
        fun document(size: Int = 1) = PickedDocument("photo", { Buffer().apply { write(ByteArray(size)) } }, { disposed++ })
        assertFalse(session.add("a", document(4 * 1024 * 1024 + 1), { true }) { error("Oversize") })
        assertFalse(session.add("a", document(), { true }) { null })
        assertFalse(session.add("a", PickedDocument("closed", { error("Cannot open") }, { disposed++ }), { true }) { image })
        var active = true
        assertFalse(session.add("a", document(), { active }) { active = false; image })
        assertFalse(session.add("a", document(), { false }) { error("Retired") })
        assertFailsWith<CancellationException> {
            session.add("a", document(), { true }) { throw CancellationException() }
        }
        assertEquals(6, disposed)
        assertTrue(session.previews.isEmpty())
    }

    @Test
    fun memberListKeepsOnlyItsOwnGroupLiveEvenWhenCountsMatch() {
        val values = listOf(saved("a", .2), saved("b", .21), saved("c", .7), saved("d", .71))
        val hierarchy = AnnotationClusterer(values.reversed(), pyramid, AnnotationKind.entries.toSet(), null)
        val frame = hierarchy.render(hierarchy.groups(camera, 1f))
        val open = state.copy(catalogReady = true, catalog = values, clusterMembers = values.take(2).reversed())
        val first = frame.markers.single { it.id == clusterOverlayId(listOf("b", "a")) }
        val second = frame.markers.single { it.id == clusterOverlayId(listOf("c", "d")) }
        assertNull(viewerMarkerStyle(first, frame.targets[first.id], open))
        assertEquals(ViewerMarkerStyle.Cluster(2), viewerMarkerStyle(second, frame.targets[second.id], open))
        assertEquals(ViewerMarkerStyle.Cluster(2), viewerMarkerStyle(first, frame.targets[first.id], state))
    }

    @Test
    fun savedHierarchyPreservesSelectionMembershipAndGeometryAcrossDetailLevels() {
        val a = saved("a", .20)
        val b = saved("b", .22)
        val selected = saved("chosen", .21)
        val line = saved("line", .7).copy(kind = AnnotationKind.LINE,
            coordinates = listOf(.6, .61).map { checkNotNull(pyramid.coordinateAt(MapPoint(it, .6))) })
        val polygon = line.copy(id = "area", kind = AnnotationKind.POLYGON,
            coordinates = line.coordinates + checkNotNull(pyramid.coordinateAt(MapPoint(.61, .61))))
        val values = listOf(a, selected, b, line, polygon)
        val layer = AnnotationLayerState(AnnotationKind.MARKER, objectStates = mapOf(selected.id to AnnotationObjectUiState(calloutOpen = true)))
        val editor = state.copy(catalogReady = true, catalog = values, layers = listOf(layer) + state.layers.drop(1))
        val hierarchy = AnnotationClusterer(values, pyramid, AnnotationKind.entries.toSet(), editor.activeObjectId)
        fun frame(view: MapCameraSnapshot) = hierarchy.render(hierarchy.groups(view, 1f))
        val overview = frame(camera)
        assertEquals(overview, frame(camera.copy(viewport = MapViewport(MapPoint(.9, .8), rotation = 73.0))))
        assertEquals(AnnotationHit.Cluster(listOf("a", "b")), overview.targets[clusterOverlayId(listOf("a", "b"))])
        val detail = frame(camera.copy(viewport = MapViewport(scale = 16.0)))
        assertEquals(setOf(false, true), detail.paths.map { it.filled }.toSet())
        assertEquals(values.map { objectOverlayId(it.id) }.toSet(), detail.targets.keys)
        for (overlays in listOf(overview, detail)) {
            val styles = overlays.markers.map { viewerMarkerStyle(it, overlays.targets[it.id], editor) }
            val art = styles.filterNotNull().associateWith { MapMarkerArtwork(image) }
            val pins = viewerMarkerOwners(overlays.markers, styles, art)
            assertEquals(overlays.markers.map { it.id to it.position }, pins.map { it.id to it.position })
            assertFalse(pins.single { it.id == objectOverlayId(selected.id) }.gpu)
            assertTrue(pins.filterNot { it.id == objectOverlayId(selected.id) }.all { it.gpu })
        }
    }

    @Test
    fun importedPhotoMetadataWithoutAnAttachmentKeepsNamedPin() {
        val value = saved("photo", .3).copy(icon = "photo", properties = buildJsonObject { put("photo", "untrusted.jpg") })
        val editor = state.copy(items = listOf(value))
        val overlays = annotationOverlays(editor, pyramid)
        val marker = overlays.markers.single()
        assertEquals(value.name, marker.label)
        assertNull(marker.artwork)
        assertIs<ViewerMarkerStyle.Place>(viewerMarkerStyle(marker, overlays.targets[marker.id], editor))
    }

    @Test
    fun assistiveNavigationRetainsLiveSemantics() {
        assertTrue(useViewerNativeMarkers(assistiveNavigation = false))
        assertFalse(useViewerNativeMarkers(assistiveNavigation = true))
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
    fun artworkRequestsFollowStackOrderAndStopAtLiveContent() {
        val place = ViewerMarkerStyle.Place(Color.Red)
        val badge = ViewerMarkerStyle.Cluster(4)
        val markers = listOf(pin.copy(zIndex = 1f), pin, pin.copy(id = "edit", zIndex = 2f), pin.copy(id = "other"))
        assertEquals(listOf(place, badge), viewerArtworkRequests(markers, listOf(badge, place, null, place)))
        assertEquals(listOf(place), viewerArtworkRequests(markers, listOf(badge, place, null, null)))
    }

    @Test
    fun textureDetailAdaptsToPressureWithoutChangingPinSizeOrTip() {
        val budget = ViewerArtworkBudget(2, 2 * 64 * 64 * 4L)
        assertEquals(64, budget.acceptPlace(128, remaining = 2))
        assertEquals(64, budget.acceptPlace(128, remaining = 1))
        assertNull(budget.acceptPlace(128, remaining = 1))
        assertEquals(128, ViewerArtworkBudget(15, 128 * 128 * 4L).acceptPlace(128, remaining = 1))
        assertNull(ViewerArtworkBudget(1, 16).acceptPlace(128, remaining = 1))
        val art = viewerPlaceArtwork(image, 128f, 24f, 22f)
        assertEquals(128f, art.sizePx)
        assertEquals(0f, art.pose.offsetY + 10f * art.sizePx / 24f)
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

    @Test
    fun handoffAnimatesOnlySharedMembersAndKeepsOneOwnerOnReversal() {
        val motion = ViewerHybridMotion()
        val group = mapOf("a" to "ab", "b" to "ab")
        val split = mapOf("a" to "a", "b" to "b", "c" to "c")
        motion.update(group, 0, false)
        assertTrue(motion.weights(0).isEmpty())
        motion.update(split, 1, false)
        assertEquals(setOf("a", "b"), motion.weights(1).keys)
        val half = motion.weights(81)
        assertTrue(half.getValue("a") in .5f.. .99f)
        motion.update(split, 81, false)
        assertEquals(half, motion.weights(81))
        motion.update(group, 81, false)
        assertEquals(setOf("ab"), motion.weights(81).keys)
        assertTrue(motion.weights(241).isEmpty())
        motion.update(split, 242, true)
        assertTrue(motion.weights(242).isEmpty())
    }

    @Test
    fun handoffLeavesComposeSelectionAndNativeAnchorIntact() {
        val art = viewerPlaceArtwork(image, 36f, 48f, 44f)
        val native = pin.copy(gpu = true, artwork = art)
        val result = viewerHybridFrame(listOf(native, pin), mapOf(pin.id to .8f))
        assertEquals(native.copy(artwork = art.copy(pose = art.pose.copy(opacity = .8f))), result.first())
        assertSame(pin, result.last())
    }

    @Test fun liveToNativeHasInitialWeightAndNoGhostWhenReturningToCompose() {
        val motion = ViewerHybridMotion()
        val live = mapOf("a" to null)
        motion.update(live, 0, false)
        motion.update(mapOf("a" to "a"), 1, false)
        assertEquals(.76f, motion.weights(1)["a"])
        motion.update(live, 4, false)
        assertTrue(motion.weights(4).isEmpty())
    }
}

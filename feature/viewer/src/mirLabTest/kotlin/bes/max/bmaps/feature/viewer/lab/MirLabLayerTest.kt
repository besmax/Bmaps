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
import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import bes.max.bmaps.core.mapengine.overlay.MapMarkerStats
import bes.max.bmaps.core.mapengine.MapPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MirLabLayerTest {
    @Test fun showcaseRetainsFullSizePinsWithProminentPhotoMarkers() {
        val style = LabLayerMarkerStyle(MirLabNativeArt(emptyList()), unit = 2f)
        val pin = style.marker(item(40), null, MapMarkerMode.Hybrid, showcase = true)
        val photo = style.marker(item(4, MirLabKind.PHOTO), null, MapMarkerMode.Hybrid, showcase = true)
        assertEquals(68f, assertNotNull(pin.artwork).sizePx)
        assertTrue(assertNotNull(photo.artwork).sizePx > 68f)
        assertTrue(photo.zIndex > pin.zIndex)
    }

    @Test fun pinsUseSharedArtworkAndBottomAnchorWhilePhotosAndLocationAreCentered() {
        val style = LabLayerMarkerStyle(MirLabNativeArt(emptyList()), unit = 2f)
        val pin = style.marker(item(0), null, MapMarkerMode.Native)
        val nextPin = style.marker(item(1), null, MapMarkerMode.Native)
        val photo = style.marker(item(2, MirLabKind.PHOTO), null, MapMarkerMode.Native)
        val gps = style.marker(item(3, MirLabKind.TRACK_CURSOR), null, MapMarkerMode.Native)

        assertEquals(MapMarkerAnchor.BOTTOM_CENTER, pin.anchor)
        assertSame(assertNotNull(pin.artwork), nextPin.artwork)
        assertEquals(MapMarkerAnchor.CENTER, photo.anchor)
        assertEquals(MapMarkerAnchor.CENTER, gps.anchor)
    }

    @Test fun nativeSelectionKeepsOtherCardsNativeAndPreservesComposeBadgeCounts() {
        val art = MirLabNativeArt(emptyList())
        val style = LabLayerMarkerStyle(art, unit = 1f)
        val card = style.marker(item(0, MirLabKind.CARD), null, MapMarkerMode.Native)
        val cluster = style.marker(item(1, MirLabKind.CLUSTER_MEMBER), 12, MapMarkerMode.Native)
        val photo = style.marker(item(2, MirLabKind.PHOTO), null, MapMarkerMode.Native)
        val batches = RecordingLayer()
        val publisher = LabLayerMarkerPublisher(batches::apply)

        publisher.publish(listOf(card, cluster, photo), expandedId = 2)

        assertEquals(MapMarkerMode.Hybrid, LabOptions(mode = MapMarkerMode.Native).effectiveMode(2))
        assertTrue(batches.markers.getValue("0").gpu)
        assertNotNull(batches.markers.getValue("0").artwork)
        val badge = batches.markers.getValue("1")
        assertFalse(badge.gpu)
        assertEquals("12", badge.label)
        assertEquals("cluster", badge.icon)
        val selected = batches.markers.getValue("2")
        assertEquals("hybrid", selected.icon)
        assertEquals(photo.position, selected.position)
        assertEquals(photo.anchor, selected.anchor)
        assertFalse(selected.gpu)
        assertNull(selected.artwork)
    }

    @Test fun countedBadgesKeepComposeOwnershipEvenWithoutAnExpandedMarker() {
        val native = LabOptions(mode = MapMarkerMode.Native)
        val compose = LabOptions(mode = MapMarkerMode.Compose)
        assertEquals(MapMarkerMode.Hybrid, native.effectiveMode(expandedId = null, hasComposeBadges = true))
        assertEquals(MapMarkerMode.Native, native.effectiveMode(expandedId = null, hasComposeBadges = false))
        assertEquals(MapMarkerMode.Compose, compose.effectiveMode(expandedId = null, hasComposeBadges = true))
        val style = LabLayerMarkerStyle(null, unit = 1f)
        val member = item(0, MirLabKind.CLUSTER_MEMBER)
        assertFalse(style.marker(member, 24, MapMarkerMode.Native).gpu)
        assertTrue(style.marker(member, null, MapMarkerMode.Native).gpu)
    }

    @Test fun capLabelsTrackRendererAdmissionAndTheViewportMarkerLimit() {
        val dense = MirLabPreset.DENSE_POINTS
        assertEquals(LabLayerAdmission.Renderer, labLayerAdmission(dense, bulk = true, editing = false))
        assertEquals(160, labLayerAdmission(dense, bulk = false, editing = false).markerLimit)
        assertEquals(160, labLayerAdmission(MirLabPreset.ANIMATED_CARDS, bulk = false, editing = false).markerLimit)
        assertEquals(LabLayerAdmission.None, labLayerAdmission(MirLabPreset.RASTER_ONLY, bulk = false, editing = false))
        assertEquals(LabLayerAdmission.None, labLayerAdmission(MirLabPreset.EDITING, bulk = false, editing = true))
    }

    @Test fun highDensityViewportWorkUsesTheSameBoundedIdsAndMotionInBothPanes() {
        val scene = MirLabScene(41, MirLabPreset.HYBRID_SELECTION, MirLabDensity.N100K)
        val preview = labLayerQueryScene(scene, LabLayerAdmission.Viewport)
        val peer = labLayerQueryScene(scene, LabLayerAdmission.Viewport)

        assertEquals(1_000, preview.objectCount)
        assertNull(preview.objectById(1_000, 700))
        for (time in listOf(0L, 700L, 2_500L)) {
            assertEquals(scene.objectById(999, time), preview.objectById(999, time))
            assertEquals(preview.objectById(999, time), peer.objectById(999, time))
        }
        val dense = MirLabScene(41, MirLabPreset.DENSE_POINTS, MirLabDensity.N10K)
        assertSame(dense, labLayerQueryScene(dense, LabLayerAdmission.Renderer))
        assertEquals(1_000, labLayerQueryScene(dense, LabLayerAdmission.Viewport).objectCount)
        val small = MirLabScene(41, MirLabPreset.PHOTOS, MirLabDensity.N100)
        assertSame(small, labLayerQueryScene(small, LabLayerAdmission.Viewport))
    }

    @Test fun expandedIdChangesOnlyRepublishThePromotedAndRetiredMarkers() {
        val style = LabLayerMarkerStyle(null, unit = 1f)
        val base = List(1_000) { style.marker(item(it), null, MapMarkerMode.Native) }
        val batches = RecordingLayer()
        val publisher = LabLayerMarkerPublisher(batches::apply)

        publisher.publish(base, expandedId = null)
        publisher.publish(base, expandedId = 7)
        publisher.publish(base, expandedId = 7)
        publisher.publish(base, expandedId = 13)
        publisher.publish(base, expandedId = null)

        assertEquals(listOf(1_000, 1, 2, 1), batches.upsertCounts)
        assertSame(base[7], batches.markers.getValue("7"))
        assertSame(base[13], batches.markers.getValue("13"))
        publisher.publish(listOf(base[13]), expandedId = 13)
        assertEquals(setOf("13"), batches.markers.keys)
        assertFalse(batches.markers.getValue("13").gpu)
    }

    @Test fun editedVerticesReportDraftSizeAndRendererVisibility() {
        val stats = MapMarkerStats(loaded = 4, visible = 2, nativeDrawn = 1, composeMarkers = 1, overflow = 0,
            nativeFallback = false)
        val actual = labLayerDiagnosticStats(stats, sceneCount = 100_000, sceneVisible = 4, bulk = false, draftCount = 4)

        assertEquals(stats, actual)
        assertEquals(stats.copy(loaded = 100_000, visible = 4),
            labLayerDiagnosticStats(stats, 100_000, 4, bulk = false, draftCount = null))
        assertEquals(stats.copy(loaded = 100_000),
            labLayerDiagnosticStats(stats, 100_000, 4, bulk = true, draftCount = null))
    }

    @Test fun pauseKeepsTheSuppliedPhaseAndStaticPresetsIgnoreReplayTicks() {
        val playing = MirLabPlayback(elapsedMillis = 1_200)
        val paused = playing.copy(paused = true).advanceBy(900)
        val style = LabLayerMarkerStyle(MirLabNativeArt(emptyList()), unit = 1f)
        val source = item(0, MirLabKind.HYBRID)
        val before = labLayerElapsed(MirLabPreset.HYBRID_SELECTION, playing)
        val after = labLayerElapsed(MirLabPreset.HYBRID_SELECTION, paused)

        assertEquals(1_200L, after)
        assertEquals(style.marker(source, null, MapMarkerMode.Native, elapsed = before),
            style.marker(source, null, MapMarkerMode.Native, elapsed = after))
        assertEquals(0L, labLayerElapsed(MirLabPreset.DENSE_POINTS, playing))
        assertEquals(0L, labLayerElapsed(MirLabPreset.RASTER_ONLY, playing))
    }

    private fun item(id: Int, kind: MirLabKind = MirLabKind.POINT) =
        MirLabObject(id, MapPoint(.2, .3), kind, 0.0, null, if (kind == MirLabKind.PHOTO) id else null)

    private class RecordingLayer {
        val upsertCounts = mutableListOf<Int>()
        val markers = mutableMapOf<String, MapMarker>()

        fun apply(upserts: List<MapMarker>, removals: Set<String>) {
            upsertCounts.add(upserts.size)
            removals.forEach { markers.remove(it) }
            upserts.forEach { markers[it.id] = it }
        }
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MirLabSceneTest {
    private val world = MapWindow(0.0, 0.0, 1.0, 1.0)

    @Test fun livePinsAndTheirCalloutsStayAnchoredAcrossAnimationFrames() {
        for (preset in listOf(MirLabPreset.HYBRID_SELECTION, MirLabPreset.ANIMATED_CARDS,
            MirLabPreset.PHOTOS, MirLabPreset.CLUSTERS)) {
            val scene = LabOptions(preset = preset, density = MirLabDensity.N10K).liveScene()
            val sample = labLayerQueryScene(scene, LabLayerAdmission.Viewport)
            for (id in listOf(0, 17, 813)) {
                val position = assertNotNull(scene.objectById(id, 0)).position
                for (tick in listOf(900L, 6_000L, 13_900L, 23_999L)) {
                    assertEquals(position, sample.objectById(id, tick)?.position)
                    assertEquals(position, labCalloutMarker(scene, MirLabPlayback(expandedId = id), tick)?.position)
                }
            }
        }
        val track = LabOptions(preset = MirLabPreset.TRACK).liveScene()
        assertNotEquals(track.objectById(0, 0)?.position, track.objectById(0, 6_000)?.position)
    }

    @Test fun openingSceneCombinesNativePointsPhotosCollagesAndComposeCards() {
        val options = LabOptions()
        val scene = options.liveScene()
        assertTrue(options.animated && !options.cluster)
        assertTrue(scene.objectCount >= 1_000)
        assertTrue(options.useBulk())
        assertFalse(options.forPane(MirLabCamera.Pane.Secondary).useBulk())
        val center = scene.query(MapWindow(.29, .29, .71, .71), 0)
        val style = LabLayerMarkerStyle(MirLabNativeArt(emptyList()), 1f)
        val photos = center.filter { it.kind == MirLabKind.PHOTO }
        assertTrue(photos.any { it.photoIndex!! % 7 < 4 })
        assertTrue(photos.any { it.photoIndex!! % 7 >= 4 })
        assertTrue(center.any { it.kind == MirLabKind.CARD })
        assertTrue(center.count { it.kind == MirLabKind.POINT } > 50)
        for (item in center) {
            val marker = style.marker(item, null, options.mode)
            assertEquals(item.kind != MirLabKind.CARD, marker.gpu)
            assertEquals(item.position, scene.objectById(item.id, 12_000)?.position)
        }
    }

    @Test fun replayAndDensityChangesKeepTheSameObjectsForBothConsumers() {
        assertEquals(listOf(100, 1_000, 10_000, 50_000, 100_000), MirLabDensity.entries.map { it.count })
        assertEquals(MirLabPreset.entries.size, MirLabPreset.entries.map { it.id }.distinct().size)
        val dense = MirLabScene(41, MirLabPreset.DENSE_POINTS, MirLabDensity.N100)
        val origin = assertNotNull(dense.objectById(0, 0)).position
        assertEquals(.10309442029525129, origin.x, 1e-15)
        assertEquals(.5905172916490494, origin.y, 1e-15)
        val scene = MirLabScene(41, MirLabPreset.PHOTOS, MirLabDensity.N100)
        val replay = MirLabScene(41, MirLabPreset.PHOTOS, MirLabDensity.N1K)
        val samples = scene.query(world, 4_567)
        assertEquals((0 until 100).toList(), samples.map { it.id })
        assertEquals(samples, samples.map { replay.objectById(it.id, 4_567) })
        assertEquals(samples, scene.query(world, 4_567 + MirLabScene.PERIOD_MILLIS))
        assertNotEquals(samples[0].position, MirLabScene(42, scene.preset, scene.density).objectById(0, 4_567)?.position)
        assertNull(scene.objectById(100, 0))
        assertNull(scene.objectById(-1, 0))
        val baseline = MirLabScene(41, MirLabPreset.RASTER_ONLY, MirLabDensity.N100K)
        assertEquals(0, baseline.objectCount)
        assertTrue(baseline.query(world, 0).isEmpty())
    }

    @Test fun viewportIndexMatchesExactAnimatedPositionsWithStableOrdering() {
        val scene = MirLabScene(9, MirLabPreset.ANIMATED_CARDS, MirLabDensity.N100K)
        val now = 15_673L
        val moving = assertNotNull(scene.objectById(17, now))
        assertNotEquals(moving.position, scene.objectById(17, 0)?.position)
        val (x, y) = moving.position
        val window = MapWindow(x, y, x + .012, y + .008)
        val expected = (0 until scene.objectCount).mapNotNull { scene.objectById(it, now) }.filter {
            it.position.x >= window.left && it.position.x < window.right &&
                it.position.y >= window.top && it.position.y < window.bottom
        }
        assertTrue(expected.any { it.id == moving.id })
        assertEquals(expected, scene.query(window, now))
        assertFalse(scene.query(MapWindow(x - .01, y - .01, x, y), now).any { it.id == moving.id })
        assertTrue(scene.query(MapWindow(-1.0, -1.0, 0.0, 0.0), now).isEmpty())
    }

    @Test fun photosClustersAndTrackCursorHaveRepeatableMembershipAndMotion() {
        for (preset in listOf(MirLabPreset.PHOTOS, MirLabPreset.CLUSTERS)) {
            val scene = MirLabScene(73, preset, MirLabDensity.N100)
            val first = assertNotNull(scene.objectById(0, 0))
            val next = assertNotNull(scene.objectById(0, 3_000))
            assertNotNull(first.groupId)
            assertEquals(first.groupId, scene.objectById(1, 0)?.groupId)
            assertEquals(first.groupId, next.groupId)
            assertNotEquals(first.phase, next.phase)
            if (preset == MirLabPreset.PHOTOS) assertNotNull(first.photoIndex)
        }
        val route = listOf(MapPoint(.2, .4), MapPoint(.6, .4), MapPoint(.6, .8))
        val scene = MirLabScene(73, MirLabPreset.TRACK, MirLabDensity.N100, route)
        val start = assertNotNull(scene.objectById(0, 0))
        assertEquals(MirLabKind.TRACK_CURSOR, start.kind)
        assertEquals(route.first(), start.position)
        val far = assertNotNull(scene.objectById(0, MirLabScene.PERIOD_MILLIS / 2))
        assertEquals(route.last(), far.position)
        assertTrue(scene.query(MapWindow(.59, .79, .61, .81), MirLabScene.PERIOD_MILLIS / 2).contains(far))
        assertFalse(scene.query(MapWindow(.19, .39, .21, .41), MirLabScene.PERIOD_MILLIS / 2).any { it.id == 0 })
    }

    @Test fun cameraReplayAndSelectionSurvivePauseAndSceneRecreation() {
        val scene = MirLabScene(17, MirLabPreset.HYBRID_SELECTION, MirLabDensity.N1K)
        val clock = MirLabPlayback(selectedId = 32, expandedId = 32).advanceBy(2_345)
        val pose = scene.cameraAt(clock.elapsedMillis)
        assertNotEquals(scene.cameraAt(0), pose)
        assertTrue(pose.zoom % 1.0 != 0.0)
        val paused = clock.copy(paused = true)
        assertEquals(paused, paused.advanceBy(30_000))
        val recreated = MirLabScene(17, scene.preset, scene.density)
        assertEquals(pose, recreated.cameraAt(paused.elapsedMillis))
        assertEquals(scene.objectById(32, clock.elapsedMillis), recreated.objectById(paused.selectedId!!, paused.elapsedMillis))
        assertEquals(32, paused.expandedId)
        assertEquals(clock, clock.advanceBy(MirLabScene.PERIOD_MILLIS))
        assertEquals(scene.cameraAt(0), scene.cameraAt(MirLabScene.PERIOD_MILLIS))
    }
}

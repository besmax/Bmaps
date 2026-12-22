/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import bes.max.bmaps.feature.viewer.lab.MirLabCamera.Pane
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class MirLabTrackTest {
    @Test fun trackStartsCleanAndStressDoesNotChangeTheRoute() {
        val track = LabOptions().choose(MirLabPreset.TRACK)
        assertFalse(track.stressMarkers)
        assertEquals(LabTrackSize.ORIGINAL, track.trackSize)
        val loaded = track.copy(trackSize = LabTrackSize.MILLION).withStressMarkers(true)
            .copy(density = MirLabDensity.N10K, cluster = true)
        val clean = loaded.withStressMarkers(false)
        assertFalse(clean.cluster)
        assertEquals(loaded.trackSize, clean.trackSize)
        assertEquals(loaded.density, clean.density)
        for (pane in Pane.entries) {
            assertFalse(clean.forPane(pane).stressMarkers)
            assertTrue(loaded.forPane(pane).stressMarkers)
        }
        assertFalse(loaded.choose(MirLabPreset.TRACK).stressMarkers)
        assertTrue(labBenchmarkWorkloads.single { it.preset == MirLabPreset.TRACK }.stressMarkers)
    }

    @Test fun allSourceVerticesContributeToThePreview() = runTest {
        val base = MirLabScene(41, MirLabPreset.TRACK, MirLabDensity.N100).route
        assertEquals(listOf(5, 10_000, 100_000, 1_000_000), LabTrackSize.entries.map { it.vertices })
        for (size in LabTrackSize.entries) {
            val route = prepareLabTrack(size)
            assertEquals(size.vertices, route.sourceCount)
            assertEquals(base.first(), route.points.first())
            assertEquals(base.last(), route.points.last())
            assertTrue(route.points.containsAll(base))
            assertTrue(route.points.size <= 4096)
            assertTrue(route.points.all { it.isValid })
            assertEquals(route.points.size, route.values.size)
            assertEquals(0.0, route.values.first())
            assertEquals(1.0, route.values.last())
            assertTrue((1..route.values.lastIndex).all { route.values[it] > route.values[it - 1] })
            if (size == LabTrackSize.ORIGINAL) assertEquals(base, route.points)
            else {
                assertTrue(route.points.size > 100)
                assertFalse(labRouteValues(route.points).contentEquals(route.values))
            }
            val scene = LabOptions(preset = MirLabPreset.TRACK, trackSize = size).liveScene(route)
            assertEquals(route.points, scene.route)
            assertEquals(route.points.last(), scene.objectById(0, MirLabScene.PERIOD_MILLIS / 2)?.position)
        }
    }

    @Test fun cursorDrawsAboveOrdinaryLoadMarkers() {
        val scene = LabOptions(preset = MirLabPreset.TRACK).liveScene()
        val style = LabLayerMarkerStyle(null, 1f)
        for (mode in MapMarkerMode.entries) {
            val cursor = style.marker(assertNotNull(scene.objectById(0, 0)), null, mode)
            val point = style.marker(assertNotNull(scene.objectById(1, 0)), null, mode)
            assertTrue(cursor.zIndex > point.zIndex)
        }
    }
}

class MirLabTrackWorkloadTest {
    @Test fun cleanPreviewDoesNotIndexHiddenMarkers() = runTest {
        val track = prepareLabTrack(LabTrackSize.TEN_THOUSAND)
        val options = LabOptions(density = MirLabDensity.N100K).choose(MirLabPreset.TRACK)
        val clean = options.liveScene(track)
        val loaded = options.withStressMarkers(true).liveScene(track)
        assertEquals(1, clean.objectCount)
        assertNull(clean.objectById(1, 0))
        assertEquals(100_000, loaded.objectCount)
        assertEquals(clean.objectById(0, 3_456), loaded.objectById(0, 3_456))
        assertEquals(clean.route, loaded.route)
    }
}

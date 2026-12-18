/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.MapMarkerMode
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.RasterMapConfig
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.ZoomRange
import bes.max.bmaps.feature.viewer.lab.MirLabCamera.Pane
import kotlin.test.*

class MirLabSplitTest {
    @Test fun splitUsesExactlyOneNativeSurface() {
        assertEquals(listOf(Pane.Primary), Pane.entries.filter { !it.canvasPreview })
    }

    @Test fun halvesHaveEqualPhysicalDimensionsAndReserveOddPixelForDivider() {
        assertEquals(IntSize(900, 699), labPaneSize(IntSize(900,1399), true, false))
        assertEquals(IntSize(699, 900), labPaneSize(IntSize(1399,900), true, true))
        assertEquals(IntSize(900, 1399), labPaneSize(IntSize(900,1399), false, false))
    }

    @Test fun splitChangesOnlyTheMarkerModeAndKeepsTheTwoModesDistinctAfterPromotion() {
        for (mode in MapMarkerMode.entries) {
            val options = LabOptions(mode = mode, density = MirLabDensity.N100K, stats = true)
            val primary = options.forPane(Pane.Primary)
            val secondary = options.forPane(Pane.Secondary)
            assertEquals(options, primary)
            val alternate = if (mode == MapMarkerMode.Compose) MapMarkerMode.Hybrid else MapMarkerMode.Compose
            assertEquals(options.copy(mode = alternate), secondary)
            for (selection in listOf(null, 12)) for (badges in listOf(false, true)) {
                assertNotEquals(primary.effectiveMode(selection, badges), secondary.effectiveMode(selection, badges))
            }
        }
    }

    @Test fun mirKeepsTheConfiguredMaximumEvenWhenScaledPixelsExceedIntRange() {
        val pyramid = TilePyramid(ZoomRange(7, 7), columns = 90)
        val config = RasterMapConfig(pyramid, initialViewport = MapViewport(scale = 2_000_000.0), maxScale = 3_000_000.0)
        val layout = IntSize(1473, 900)
        val limits = assertNotNull(labCameraLimits(config, layout, Pane.entries.associateWith { layout }))
        for (pane in Pane.entries) {
            val range = limits.panes.getValue(pane)
            assertEquals(1.0..3_000_000.0, range)
            assertEquals(config, config.withLabScaleLimits(range))
        }
    }

    @Test fun unequalPanesShareAnAbsoluteLimitForZoomAndRendererConfigurations() {
        val pyramid = TilePyramid(ZoomRange(7, 7), columns = 90)
        val config = RasterMapConfig(pyramid, maxScale = 1000.0)
        val wide = IntSize(1200, 900)
        val narrow = IntSize(800, 600)
        val sizes = mapOf(Pane.Primary to wide, Pane.Secondary to narrow)
        val limits = assertNotNull(labCameraLimits(config, wide, sizes))
        val camera = MirLabCamera(pyramid, wide, config.initialViewport,
            limits.reference.start, limits.reference.endInclusive)
        sizes.forEach { (pane, size) ->
            val range = limits.panes.getValue(pane)
            camera.setPane(pane, size, range.start, range.endInclusive)
        }
        camera.setPose(MapViewport(MapPoint(0.5, 0.5), 10_000.0))

        assertEquals(1000.0 * 800 / 1200, camera.viewport.scale, 1e-9)
        val worldWidth = 90 * 256.0
        val expected = 1000.0 * 800 / worldWidth
        for ((pane, size) in sizes) {
            val range = limits.panes.getValue(pane)
            val renderer = config.withLabScaleLimits(range)
            val pose = assertNotNull(camera.viewportFor(pane))
            assertEquals(range.endInclusive, renderer.maxScale)
            assertTrue(pose.scale in range)
            assertEquals(expected, pose.scale * size.width / worldWidth, 1e-9)
            assertEquals(expected, assertNotNull(renderer.maxScale) * size.width / worldWidth, 1e-9)
        }
    }

    @Test fun normalMaximumAndDefaultOverzoomKeepTheirRendererSemantics() {
        val pyramid = TilePyramid(ZoomRange(0, 0))
        val layout = IntSize(128, 128)
        val sizes = mapOf(Pane.Primary to layout, Pane.Secondary to layout)

        assertEquals(1.0..12.0, assertNotNull(labCameraLimits(RasterMapConfig(pyramid, maxScale = 12.0), layout, sizes)).reference)
        assertEquals(1.0..4.0, assertNotNull(labCameraLimits(RasterMapConfig(pyramid), layout, sizes)).reference)
    }

    @Test fun largeSparsePyramidsUseMirLimitsAndWaitForBothLayouts() {
        val layout = IntSize(1000, 1000)
        val config = RasterMapConfig(TilePyramid(ZoomRange(0, 40)), maxScale = 262144.0, availableLevels = setOf(0, 40))
        val sizes = Pane.entries.associateWith { layout }
        assertEquals(1.0..262144.0, assertNotNull(labCameraLimits(config, layout, sizes)).reference)
        assertNull(labCameraLimits(config, layout, sizes + (Pane.Secondary to IntSize.Zero)))
        val fixed = config.copy(maxScale = 1.0)
        assertNull(labCameraLimits(fixed, layout, sizes + (Pane.Secondary to IntSize(500, 500))))
    }
}

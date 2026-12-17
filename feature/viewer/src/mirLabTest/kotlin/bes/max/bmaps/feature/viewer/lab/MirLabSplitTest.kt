/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.RasterMapConfig
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.ZoomRange
import bes.max.bmaps.feature.viewer.lab.MirLabCamera.Pane
import kotlin.test.*

class MirLabSplitTest {
    @Test fun halvesHaveEqualPhysicalDimensionsAndReserveOddPixelForDivider() {
        assertEquals(IntSize(900, 699), labPaneSize(IntSize(900,1399), true, false))
        assertEquals(IntSize(699, 900), labPaneSize(IntSize(1399,900), true, true))
        assertEquals(IntSize(900, 1399), labPaneSize(IntSize(900,1399), false, false))
    }

    @Test fun elongatedPackageCapsBothRenderersAndRoundsTowardTheSafePixelLimit() {
        val pyramid = TilePyramid(ZoomRange(7, 7), columns = 90)
        val config = RasterMapConfig(pyramid, initialViewport = MapViewport(scale = 2_000_000.0), maxScale = 3_000_000.0)
        val layout = IntSize(1473, 900)
        val sizes = Pane.entries.associateWith { layout }
        val limits = assertNotNull(labCameraLimits(config, layout, sizes))
        val fit = 1473.0 / (90 * 256)
        val safeAbsolute = (Int.MAX_VALUE.toDouble() - layout.width) / (90 * 256)

        assertTrue(safeAbsolute / fit * fit > safeAbsolute)
        for (pane in Pane.entries) {
            val paneLimits = limits.panes.getValue(pane)
            val renderer = config.withLabScaleLimits(paneLimits)
            assertEquals(limits.reference, paneLimits)
            assertEquals(1.0, renderer.minScale)
            assertEquals(paneLimits.endInclusive, renderer.initialViewport.scale)
            val maximum = assertNotNull(renderer.maxScale)
            assertTrue(maximum * fit <= safeAbsolute)
            assertTrue(maximum >= safeAbsolute / fit - 1e-8)
        }
    }

    @Test fun unequalPanesShareAnAbsoluteLimitForZoomAndRendererConfigurations() {
        val pyramid = TilePyramid(ZoomRange(7, 7), columns = 90)
        val config = RasterMapConfig(pyramid, maxScale = 1000.0)
        val wide = IntSize(1200, 900)
        val narrow = IntSize(800, 600)
        val sizes = mapOf(Pane.Mir to wide, Pane.MapCompose to narrow)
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
        val sizes = mapOf(Pane.Mir to layout, Pane.MapCompose to layout)

        assertEquals(1.0..12.0, assertNotNull(labCameraLimits(RasterMapConfig(pyramid, maxScale = 12.0), layout, sizes)).reference)
        assertEquals(1.0..4.0, assertNotNull(labCameraLimits(RasterMapConfig(pyramid), layout, sizes)).reference)
    }

    @Test fun packagesWithoutARepresentableCommonRangeAreRejectedBeforeMount() {
        val layout = IntSize(1000, 1000)
        val sizes = mapOf(Pane.Mir to layout, Pane.MapCompose to layout)
        assertNull(labCameraLimits(RasterMapConfig(TilePyramid(ZoomRange(0, 40))), layout, sizes))
        val impossibleMin = RasterMapConfig(TilePyramid(ZoomRange(0, 3)), initialViewport = MapViewport(scale = 3_000_000.0),
            minScale = 3_000_000.0)
        assertNull(labCameraLimits(impossibleMin, layout, sizes))
    }
}

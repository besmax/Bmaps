/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*

class SceneTimelineTest {
    private val clock = SceneTimeline()
    private val viewport = SceneViewport(Camera(0.0, 0.0, 2.0, 90.0), 400, 200)
    private val solid = SceneImage(1, 1, byteArrayOf(0, 0, 0, -1))
    private val clear = SceneImage(1, 1, ByteArray(4))
    private val base = MirScene().apply {
        replace(listOf(SceneLayer("layer", listOf(
            SceneMarker("a", ScenePoint(0.0, 0.0), solid, 20.0),
            ScenePath("track", listOf(ScenePoint(10.0, 0.0), ScenePoint(15.0, 0.0),
                ScenePoint(15.0, 15.0)), -1, 2.0)
        ))))
    }.frame(viewport)
    private fun marker(time: Long) = clock.sample(base, time).items.first() as MarkerItem

    @Test fun retargetAndCancelPreserveVisiblePose() {
        clock.animate("a", ScenePose(x = 10.0, rotation = 90.0, opacity = .5), 0, 100)
        val middle = marker(50)
        assertEquals(110.0, middle.center.y, 1e-8)
        assertEquals(.75, middle.opacity)
        assertEquals(45.0, middle.rotation)
        clock.animate("a", ScenePose(), 50, 100)
        assertEquals(middle, marker(50))
        val stop = marker(80)
        clock.cancel("a", 80)
        assertEquals(stop, marker(200))
        assertFalse(clock.running(200))
        assertFailsWith<IllegalArgumentException> { marker(199) }
    }

    @Test fun imageAndGeometryShareClockAndPickSnapshot() {
        clock.animate("a", ScenePose(imageMix = 0.0), 0, 100, previousImage = clear)
        clock.animate("track", ScenePose(reveal = 0.0), 0, 100)
        val half = clock.sample(base, 50)
        assertEquals(.5, (half.items.first() as MarkerItem).imageMix)
        assertEquals("a", half.pick(ScenePoint(200.0, 100.0)))
        assertEquals("track", half.pick(ScenePoint(191.0, 130.0)))
        assertNull(half.pick(ScenePoint(187.0, 130.0)))
        assertNull(clock.sample(base, 100).pick(ScenePoint(200.0, 100.0)))
        assertFalse(clock.running(100))
    }

    @Test fun pulseAndSpringNeverShiftAnchorAndReducedMotionFinishesImmediately() {
        clock.animate("a", ScenePose(scale = 2.0), 0, 100, pulse = .3, spring = true)
        assertTrue(marker(50).sizePx > 40.0)
        assertEquals(ScenePoint(200.0, 100.0), marker(50).center)
        clock.animate("a", ScenePose(), 50, 200, reducedMotion = true)
        assertFalse(clock.running(50))
        assertEquals(base.items.first(), marker(50))
    }

    @Test fun rotationCrossesNorthAfterMultipleTurns() {
        clock.animate("a", ScenePose(rotation = 1070.0), 0, 0)
        clock.animate("a", ScenePose(rotation = -710.0), 0, 100)
        assertEquals(0.0, marker(50).rotation, 1e-8)
    }

    @Test fun followsNativeEasingAndShortestTurn() {
        clock.animate("a", ScenePose(rotation = 350.0), 0, 100)
        assertEquals(-1.5625, marker(25).rotation, 1e-8)
    }

    @Test fun rapidArtworkReplacementResumesFromDominantImageEvenAfterCancel() {
        clock.animate("a", ScenePose(imageMix = 0.0), 0, 0, previousImage = clear)
        clock.animate("a", ScenePose(), 0, 100)
        clock.animate("a", ScenePose(), 25, 100, previousImage = solid)
        assertSame(clear, marker(25).previousImage)
        assertEquals(0.0, marker(25).imageMix)
        clock.cancel("a", 100)
        clock.animate("a", ScenePose(), 110, 100, previousImage = solid)
        assertSame(solid, marker(110).previousImage)
        assertEquals(0.0, marker(110).imageMix)
        assertFalse(clock.running(210))
    }

    @Test fun repeatedFadeCanReuseAnEarlierSource() {
        clock.animate("a", ScenePose(), 0, 100, previousImage = clear)
        assertFalse(clock.running(100))
        clock.animate("a", ScenePose(), 120, 100, previousImage = clear)
        assertEquals(.5, marker(170).imageMix)
    }

    @Test fun acceptsNegativeClockOriginAndVeryLargeElapsedTimes() {
        clock.animate("a", ScenePose(scale = 2.0), -50, 100)
        assertEquals(30.0, marker(0).sizePx)
        assertFalse(clock.running(Long.MAX_VALUE))
    }

    @Test fun reverseRetainsBothImageWeights() {
        clock.animate("a", ScenePose(), 0, 100, previousImage = clear)
        val mix = marker(25).imageMix
        val reversed = MirScene().apply {
            replace(listOf(SceneLayer("layer", listOf(SceneMarker("a", ScenePoint(0.0, 0.0), clear, 20.0)))))
        }.frame(viewport)
        clock.animate("a", ScenePose(), 25, 100, previousImage = solid)
        val frame = clock.sample(reversed, 25).items.first() as MarkerItem
        assertSame(solid, frame.previousImage)
        assertEquals(1 - mix, frame.imageMix)
    }
}

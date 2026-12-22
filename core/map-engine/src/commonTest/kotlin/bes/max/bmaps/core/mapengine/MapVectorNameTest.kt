/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.core.mapengine.diagnostics.previewCoordinates
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.vector.MapVectorName
import bes.max.bmaps.core.mapengine.vector.NameAtlas
import bes.max.bmaps.core.mapengine.vector.NameHistory
import bes.max.bmaps.core.mapengine.vector.labelFade
import bes.max.bmaps.core.mapengine.vector.projectedName
import bes.max.bmaps.core.mapengine.vector.vectorNameDraws
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import bes.max.mir.VectorName
import bes.max.mir.VectorNamePoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MapVectorNameTest {
    private val camera = MapCameraSnapshot(
        1, TilePyramid(ZoomRange(0, 0)), MapViewport(scale = 2.0), MapWindow(.25, .25, .75, .75),
        IntSize(400, 400), fitScale = 1.0, maxScale = 16.0,
    )
    private val image = MirPixels(100, 18, ByteArray(7200))
    private fun fragment(x: Double, slope: Double = .01): MapVectorName {
        val label = VectorName("Путь", .5, .5, path = listOf(
            VectorNamePoint(.5 + x, .5 + slope), VectorNamePoint(.5, .5)
        ), layer = "roads")
        return label.projectedName(MapPoint(.5,.5), 1f, 1.0, 1.0, "source")
    }

    @Test
    fun partialArrivalsDoNotDetermineFinalLabelsButCameraMotionRetainsPriority() {
        val a = MapVectorName("A", MapPoint(.5, .5), 1f)
        val b = a.copy(text = "B")
        val history = NameHistory()
        fun show(view: MapCameraSnapshot, names: List<MapVectorName>): MapVectorName {
            val placed = mutableListOf<MapVectorName>()
            vectorNameDraws(names, view, history.anchors(view), placed::add) { image }
            history.present(view, placed)
            return placed.single()
        }
        assertEquals(b, show(camera, listOf(b)))
        assertEquals(a, show(camera, listOf(a, b)))
        val moved = camera.copy(viewport = camera.viewport.copy(rotation = 1.0))
        assertEquals(a, show(moved, listOf(b, a)))
        assertEquals(a, show(moved, listOf(b, a)))
        assertEquals(b, show(moved.copy(generation = 2), listOf(b, a)))
    }

    @Test
    fun unrelatedRoadWithTheSameNameCannotStealThePreviousAnchor() {
        fun road(y: Double) = fragment(.2).copy(point = MapPoint(.5, y),
            path = listOf(MapPoint(.3, y), MapPoint(.7, y)))
        val retained = road(.6)
        val placed = mutableListOf<MapVectorName>()
        vectorNameDraws(listOf(road(.4), retained), camera, listOf(retained), placed::add) { image }
        assertTrue(kotlin.math.abs(placed.single().point.y - .6) < .001)
    }

    @Test
    fun offscreenRoadsLeaveTheMeasurementBudgetForVisibleRoads() {
        val road = fragment(.2)
        val hidden = List(32) { road.copy(text = "road $it", point = MapPoint(.1,.1),
            path = listOf(MapPoint(.01,.1), MapPoint(.2,.1))) }
        val measured = mutableListOf<String>()
        val draws = vectorNameDraws(hidden + road, camera) { measured.add(it); image }
        assertEquals(listOf(road.text), measured)
        assertTrue(draws.isNotEmpty())
    }

    @Test
    fun shortReversedFragmentsJoinOnlyWhenCompatibleAndPreserveAtlasSampling() {
        val a = fragment(-.1)
        val b = fragment(.1)
        fun draws(other: MapVectorName) = vectorNameDraws(listOf(a, other), camera) { image }
        val quads = draws(b)
        assertTrue(quads.size > 1)
        assertTrue(draws(b.copy(source = "unrelated")).isEmpty())
        assertTrue(draws(b.copy(text = "Other")).isEmpty())
        assertTrue(draws(fragment(.1,.085)).isEmpty())
        val atlas = NameAtlas().pack(quads + MirGraphicsQuad(MirPixels(1,1,ByteArray(4)), quads.first().xy, 1f))
        val first = atlas[0].previewCoordinates()
        assertEquals(first[1], atlas[1].previewCoordinates()[0])
        assertEquals(Offset(1f,1f), first[0])
        assertEquals(101f, atlas[quads.lastIndex].previewCoordinates()[1].x)
    }

    @Test
    fun prioritiesBeatHistoryDensityAndIconsReserveScreenSpace() {
        val city = MapVectorName("東京", MapPoint(.5,.5), 1f, priority = 100)
        val other = city.copy(text = "other", priority = 1)
        val placed = mutableListOf<MapVectorName>()
        vectorNameDraws(listOf(other, city), camera, listOf(other), placed::add) { image }
        assertEquals(listOf(city), placed)
        assertTrue(vectorNameDraws(listOf(city), camera, obstacles = listOf(Rect(190f,190f,210f,210f))) { image }.isEmpty())
        val crowd = List(48) { city.copy(text = "$it", point = MapPoint(.28 + .07*(it%6), .28 + .06*(it/6))) }
        assertEquals(12, vectorNameDraws(crowd, camera) { MirPixels(6,4,ByteArray(96)) }.size)
    }

    @Test
    fun extendingRoadKeepsPriorWorldAnchorAfterRotationAndLodSwitch() {
        val left = fragment(-.1)
        val original = mutableListOf<MapVectorName>()
        vectorNameDraws(listOf(left, fragment(.1)), camera, placed = original::add) { image }
        val rotated = camera.copy(viewport = camera.viewport.copy(rotation = 113.0))
        val visible = mutableListOf<MapVectorName>()
        val draws = vectorNameDraws(listOf(fragment(.22), left), rotated, original, visible::add) { image }
        assertTrue(draws.first().xy[0] < draws.last().xy[2])
        assertTrue((rotated.screenPosition(visible.single().point) - Offset(200f,200f)).getDistance() < 1f)
        assertEquals(.5f, labelFade(48L))
        assertEquals(1f, labelFade(120L))
    }
}

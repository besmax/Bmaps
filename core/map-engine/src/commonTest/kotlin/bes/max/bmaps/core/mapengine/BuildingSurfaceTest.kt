/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.terrain.BuildingShape
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.terrain.parentWindow
import bes.max.bmaps.core.mapengine.tiles.VectorDetail
import kotlin.math.abs
import kotlin.test.*

class BuildingSurfaceTest {
    private val field = FieldTerrain(1000.0,floatArrayOf(0f,20f,0f,20f), emptyList(),emptyList(),2,2)
    private fun box(a: Double, b: Double) = listOf(MapPoint(a,a),MapPoint(b,a),MapPoint(b,b),MapPoint(a,b))

    @Test fun courtyardAndSlopeUseOnlyRealBoundaryWalls() {
        val shape = BuildingShape(listOf(box(.1,.9),box(.3,.7).reversed()),0.0,12.0)
        val faces = shape.mesh(field, 200)
        val roofs = faces.filter { it.a.metres == it.b.metres && it.a.metres == it.c.metres }
        assertEquals(16,faces.size-roofs.size)
        assertTrue(roofs.all { it.a.metres == 30.0 })
        assertEquals(.48,roofs.sumOf {
            val a = it.a.point
            val b = it.b.point
            val c = it.c.point
            abs((b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x))/2
        },1e-8)
        assertTrue(shape.mesh(field,faces.size-1).isEmpty())
    }

    @Test fun onlyOriginalParentOwnsBuildingsAndBuffersDoNotGetWalls() {
        val shape = BuildingShape(listOf(box(.2,.8)),0.0,10.0)
        assertEquals(10, shape.mesh(field,10).size)
        assertTrue(BuildingShape(listOf(box(.2,.8)),8.0,7.0).mesh(field,100).isEmpty())
        assertTrue(BuildingShape(listOf(box(.2,.8)),0.0,Double.NaN).mesh(field,100).isEmpty())
        assertEquals(MapWindow(.25,.5,.5,1.0), parentWindow(11,11,32.0,16.0,VectorDetail(8,3,3)))
    }
}

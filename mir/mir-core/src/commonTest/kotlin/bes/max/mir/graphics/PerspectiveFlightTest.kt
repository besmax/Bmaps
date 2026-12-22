/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import bes.max.mir.ScenePoint
import kotlin.test.*

class PerspectiveFlightTest {
    @Test fun distanceInterpolationReversalAndMissingAltitude() {
        val path = FlightPath(listOf(
            FlightPoint(ScenePoint(0.0,0.0),10.0), FlightPoint(ScenePoint(3.0,0.0)),
            FlightPoint(ScenePoint(0.0,0.0),40.0), FlightPoint(ScenePoint(0.0,4.0)),
        ))
        assertEquals(25.0, path.sample(.3).height)
        assertEquals(40.0, path.sample(1.0).height)
        assertEquals(ScenePoint(3.0,0.0), path.sample(.3).point)
        assertTrue(path.camera(.3).point.x < 3.0)
        assertEquals(path.sample(0.0),path.camera(0.0))
        assertEquals(path.sample(1.0),path.camera(1.0))
        val flat = FlightPath(listOf(FlightPoint(ScenePoint(0.0,0.0)), FlightPoint(ScenePoint(5.0,0.0))))
        assertEquals(0.0, flat.sample(.5).height)
        val tile = TexturedQuad(TextureImage(1,1,byteArrayOf(-1,-1,-1,-1)),
            floatArrayOf(0f,0f,400f,0f,400f,400f,0f,400f),1f)
        val surface = TerrainGrid(2,2,FloatArray(4)).drape(GraphicsFrame(400,400,listOf(tile)),
            PerspectiveView(400,400,45), ScenePoint(0.0,0.0),ScenePoint(400.0,400.0),1.0)!!
        val data = assertNotNull(surface.decorate { track(path, 1.0, -1) }).packedGroups()
        assertTrue((5 until data.size step 7).any { Float.fromBits(data[it+3]) == 25f })
    }
}

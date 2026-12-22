/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapTiltGesture
import androidx.compose.ui.geometry.Offset
import kotlin.test.*

class MapTiltGestureTest {
    private val gesture = MapTiltGesture(10f, 1100, 0)
    private fun drag(y: Float, second: Float = y, horizontal: Float = 0f) =
        gesture.update(Offset(horizontal,y), Offset(horizontal,second))

    @Test fun waitForBothFingersThenReverseFromLimit() {
        assertTrue(drag(-9f,-6f))
        assertEquals(0, gesture.pitch)
        assertTrue(drag(-200f,-198f))
        assertEquals(20, gesture.pitch)
        assertTrue(drag(-650f))
        assertEquals(55, gesture.pitch)
        assertTrue(drag(-550f))
        assertEquals(45, gesture.pitch)
        assertTrue(drag(60f))
        assertEquals(0, gesture.pitch)
    }

    @Test fun pinchAndRotationNeverTurnIntoTilt() {
        assertFalse(drag(30f,-30f))
        assertFalse(drag(80f))
        assertFalse(MapTiltGesture(10f,600,0).update(Offset(-20f,20f),Offset(20f,20f)))
    }

    @Test fun horizontalPanAndSingleMovingFingerPassThrough() {
        assertFalse(drag(3f,4f,30f))
        assertFalse(MapTiltGesture(10f,600,0).update(Offset.Zero,Offset(0f,30f)))
    }
}

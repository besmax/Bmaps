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
import androidx.compose.ui.input.pointer.*
import kotlin.test.*

class TiltSequenceTest {
    private val tilt = MapTiltGesture(10f, 550, 0)
    private var pitch = 0

    private fun send(vararg positions: Int): Boolean {
        val changes = positions.mapIndexed { i, y ->
            val point = Offset(i * 100f, y.toFloat())
            PointerInputChange(PointerId(i.toLong()), 20L, point, true, 10L, point, true, false)
        }
        return tilt.intercept(PointerEvent(changes)) { pitch = it }
    }

    @Test fun restingSecondFingerDoesNotLockTheFirst() {
        assertTrue(send(100,100))
        assertFalse(send(100))
        assertFalse(send(140))
    }

    @Test fun threeFingersCancelPartialTiltAndKeepTheLastFingerFromPanning() {
        assertTrue(send(200,200))
        assertTrue(send(100,100))
        assertEquals(20, pitch)
        assertTrue(send(90,90,90))
        assertEquals(0, pitch)
        assertTrue(send(70))
    }

    @Test fun zoomCanResumeAfterExtraContact() {
        assertTrue(send(100,100))
        assertFalse(send(50,150))
        send(40,160,20)
        assertFalse(send(30,170))
    }
}

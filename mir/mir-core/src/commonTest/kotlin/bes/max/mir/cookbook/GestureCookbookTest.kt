/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.cookbook

import bes.max.mir.Camera
import bes.max.mir.CameraCommand
import bes.max.mir.ScenePoint
import bes.max.mir.SceneViewport
import kotlin.test.Test
import kotlin.test.assertEquals

/** Replays an input delta without a platform gesture recognizer. */
class GestureCookbookTest {
    /** The world point under the previous centroid follows the new centroid. */
    @Test
    fun pinchTurnAndDrag() {
        val view = SceneViewport(Camera(15.0, -3.0, 4.0, 35.0), 640, 360)
        val before = ScenePoint(400.0, 230.0)
        val after = ScenePoint(390.0, 245.0)
        val held = view.unproject(before)
        val next = transform(view, before, after, zoom = 1.25, turn = 40.0)
        val screen = next.project(held)
        assertEquals(after.x, screen.x, 1e-8)
        assertEquals(after.y, screen.y, 1e-8)
        assertEquals(5.0, next.camera.pixelsPerUnit)
        assertEquals(75.0, next.camera.clockwiseDegrees)
    }
}

private fun transform(
    view: SceneViewport, before: ScenePoint, after: ScenePoint, zoom: Double, turn: Double,
): SceneViewport {
    val x = before.x - view.width * 0.5
    val y = before.y - view.height * 0.5
    return view.apply(CameraCommand.Pinch(x, y, zoom))
        .apply(CameraCommand.Rotate(x, y, turn))
        .apply(CameraCommand.Pan(after.x - before.x, after.y - before.y))
}

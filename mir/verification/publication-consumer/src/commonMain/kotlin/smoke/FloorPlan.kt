/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package smoke

import bes.max.mir.ScenePoint
import bes.max.mir.compose.vector.LabelCandidate
import bes.max.mir.compose.vector.LabelHistory
import bes.max.mir.graphics.OverlayProjection
import bes.max.mir.graphics.PerspectiveView
import bes.max.mir.graphics.extrudeRings
import kotlin.math.abs

/** Checks a floor plan in local units through the published Compose dependency. */
internal fun verifyFloorPlan() {
    val plan = OverlayProjection(640, 480, -20.0, -10.0, 60.0, 50.0, 23.0, PerspectiveView(640, 480, 35))
    val room = listOf(ScenePoint(0.0, 0.0), ScenePoint(30.0, 0.0), ScenePoint(30.0, 25.0), ScenePoint(0.0, 25.0))
    val mesh = extrudeRings(listOf(room), base = 0.0, roof = 3.0, budget = 32) { 0.0 }
    check(mesh.count { it.roof } == 2 && mesh.count { !it.roof } == 8)

    val label = LabelCandidate("Workshop", ScenePoint(15.0, 12.5), 1f)
    val hit = checkNotNull(plan.project(label.point.x, label.point.y))
    val anchor = checkNotNull(plan.ground(hit.x, hit.y))
    check(abs(anchor.x - label.point.x) < 1e-6 && abs(anchor.y - label.point.y) < 1e-6)
    val history = LabelHistory<String, Int, ScenePoint>()
    history.present("ground", 1, listOf(label))
    check(history.anchors("ground", 2) == listOf(label))
    check(history.anchors("upper", 2).isEmpty())
}

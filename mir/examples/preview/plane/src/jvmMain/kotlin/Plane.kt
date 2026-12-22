/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package preview

import bes.max.mir.*
import bes.max.mir.tiles.*
import kotlinx.coroutines.runBlocking

/** Check picking and native capability from a core-only Maven client. */
fun main() {
    check(!mirNativeAvailable())
    val frame = floorPlan(false)
    check(frame.pick(ScenePoint(128.0, 128.0)) == "gate")
    check(frame.pick(ScenePoint(40.0, 40.0)) == null)
    val point = ScenePoint(14.0, 52.0)
    check(frame.viewport.unproject(frame.viewport.project(point)) == point)
    runBlocking {
        val limits = TileLimits(1, 1, 2, 1000, 16, 8, 4096, 4096, 4096, 4096, 4096)
        check(openMirRenderer(this, limits) == MirResult.Err(MirError.DriverFailure))
    }
    println("Plane, picking and missing native runtime verified")
}

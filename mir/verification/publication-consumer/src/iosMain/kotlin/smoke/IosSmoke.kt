/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package smoke

import bes.max.mir.MirIosBgfxRaster
import bes.max.mir.MirResult
import bes.max.mir.createMirSession
import platform.QuartzCore.CAMetalLayer

/** Links the Metal bridge without starting a renderer or submitting a frame. */
fun main() {
    verifyFloorPlan()
    check(MirIosBgfxRaster(CAMetalLayer()).stop())
    check(createMirSession() is MirResult.Ok)
}

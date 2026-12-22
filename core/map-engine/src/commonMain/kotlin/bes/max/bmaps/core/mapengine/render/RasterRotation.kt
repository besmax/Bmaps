/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.render

import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.MirGestureRotation

internal fun MirGraphicsFrame.rotateRaster(camera: MapCameraSnapshot): MirGraphicsFrame {
    if (camera.viewport.rotation == 0.0) return this
    val rotation = MirGestureRotation(camera.viewport.rotation)
    val cx = width / 2.0
    val cy = height / 2.0
    fun rotate(quad: MirGraphicsQuad): MirGraphicsQuad {
        val xy = quad.xy.copyOf()
        for (i in xy.indices step 2) {
            val x = xy[i] - cx
            val y = xy[i+1] - cy
            xy[i] = (cx + rotation.c*x - rotation.s*y).toFloat()
            xy[i+1] = (cy + rotation.s*x + rotation.c*y).toFloat()
        }
        return quad.copy(xy = xy)
    }
    return copy(draws = draws.map(::rotate), outgoing = outgoing.map(::rotate), backdrop = backdrop.map(::rotate))
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad

data class VectorVisibility(
    val candidates: Int,
    val inspected: Int,
    val evicted: Int,
    val zoom: Int?,
    val pitch: Int,
    val labelStrips: Int,
    val icons: Int,
    val rejected: Int,
)

internal fun vectorVisibility(
    frame: MirGraphicsFrame, labels: List<MirGraphicsQuad>, pois: List<PlacedVectorPoi>,
    candidates: Int, inspected: Int, evicted: Int, zoom: Int?, pitch: Int,
): VectorVisibility {
    val submitted = frame.draws.drop(frame.rasterEnd).toHashSet()
    val strips = labels.count { it in submitted }
    val icons = pois.count { it.draw in submitted }
    return VectorVisibility(candidates, inspected, evicted, zoom, pitch, strips, icons,
        labels.size + pois.size - strips - icons)
}

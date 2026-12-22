/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.*

internal data class MirPresentation(
    val camera: MapCameraSnapshot,
    val frame: MirGraphicsFrame,
    val interactions: MapInteractions,
    val move: (MapViewport) -> Unit,
    val tap: (MapPoint) -> Unit,
    val unavailable: () -> Unit,
    val names: List<MapVectorName> = emptyList(),
    val inspected: List<InspectedTile> = emptyList(),
    val evicted: Int = 0,
    val options: VectorOptions = VectorOptions(),
)

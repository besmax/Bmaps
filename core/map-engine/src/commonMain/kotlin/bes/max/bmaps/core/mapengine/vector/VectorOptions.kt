/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

internal data class VectorOptions(
    val economy: Boolean = false,
    val night: Boolean = false,
    val path: MapVectorPath = MapVectorPath.Cpu,
    val inspection: Boolean = false,
)

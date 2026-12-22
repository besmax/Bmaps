/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.mir.VectorMesh
import bes.max.mir.VectorPaint
import bes.max.mir.decodeVectorTile
import bes.max.mir.decodeVectorPaths

/** Frozen geometry passes for package compatibility, independent of display colors. */
object VectorPackageV1 {
    const val MAX_BYTES = 1_048_576

    private val passes = buildList {
        for (layer in listOf("ocean", "land", "landcover", "landuse", "park", "water"))
            add(VectorPaint(layer, -1))
        add(VectorPaint("waterway", -1, 1.5))
        add(VectorPaint("building", -1))
        add(VectorPaint("boundary", -1, 1.25))
        for (width in listOf(4.0, 2.5)) {
            add(VectorPaint("transportation", -1, width))
            add(VectorPaint("road", -1, width))
        }
    }
    private val denseLayers = listOf("place", "transportation_name") + passes.map { it.layer }.distinct()

    fun acceptsDense(bytes: ByteArray): Boolean =
        bytes.isNotEmpty() && decodeVectorPaths(bytes, denseLayers) != null

    enum class Content { INVALID, EMPTY, DRAWABLE }

    fun inspect(bytes: ByteArray): Content {
        val mesh = decodeVectorTile(bytes, passes, pixels = 512, maxTriangles = 16384) as? VectorMesh
            ?: return Content.INVALID
        return if (mesh.size > 0 || mesh.names.isNotEmpty()) Content.DRAWABLE else Content.EMPTY
    }
}

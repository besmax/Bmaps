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

/** Fixed local style for the first offline vector package profile. */
object OfflineVectorStyle {
    const val MAX_BYTES = 1_048_576

    internal val paints = listOf(
        VectorPaint("ocean", 0xff98cce4.toInt()),
        VectorPaint("land", 0xfff1eee4.toInt()),
        VectorPaint("landcover", 0xffc7dfb4.toInt()),
        VectorPaint("landuse", 0xffdfdfce.toInt()),
        VectorPaint("park", 0xffb7daa2.toInt()),
        VectorPaint("water", 0xff98cce4.toInt()),
        VectorPaint("waterway", 0xff7bb6d7.toInt(), 1.5),
        VectorPaint("building", 0xffd5c9bb.toInt()),
        VectorPaint("boundary", 0xff766785.toInt(), 1.25),
        VectorPaint("transportation", 0xffd5bc8d.toInt(), 4.0),
        VectorPaint("road", 0xffd5bc8d.toInt(), 4.0),
        VectorPaint("transportation", 0xfffff8e6.toInt(), 2.5),
        VectorPaint("road", 0xfffff8e6.toInt(), 2.5),
    )

    internal fun mesh(bytes: ByteArray): VectorMesh? =
        decodeVectorTile(bytes, paints, pixels = 512, maxTriangles = 16384) as? VectorMesh

    fun acceptsDense(bytes: ByteArray): Boolean =
        bytes.isNotEmpty() && decodeVectorPaths(bytes, denseVectorLayers) != null

    enum class Content { INVALID, EMPTY, DRAWABLE }

    fun inspect(bytes: ByteArray): Content {
        val mesh = mesh(bytes) ?: return Content.INVALID
        return if (mesh.size > 0 || mesh.names.isNotEmpty()) Content.DRAWABLE else Content.EMPTY
    }
}

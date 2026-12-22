/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.vector.MapVectorTile
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.mir.VectorMesh
import bes.max.mir.VectorPaint
import bes.max.mir.VectorTileBatch
import bes.max.mir.decodeVectorTile
import kotlin.io.encoding.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Original z1 Web Mercator fixtures. The 30° meridians repeat in both columns.
// Each hemisphere contains its tropical band, 15° parallels, tropic and equator.
private const val NORTH = "GiN4AgoHdHJvcGljcyiAIBITGAMiDwkAtjcagEAAAMoI/z8ADxqyAXgCCgRncmlkKIAgEgwYAiIICQ/OOgqgQAASDBgCIggJD+g0CqBAABIMGAIiCAkPhi4KoEAAEgwYAiIICQ+WJQqgQAASDBgCIggJD9gWCqBAABILGAIiBwkADwoAoEASDBgCIggJ1goPCgCgQBIMGAIiCAmqFQ8KAKBAEgwYAiIICYAgDwoAoEASDBgCIggJ1ioPCgCgQBIMGAIiCAmqNQ8KAKBAEgwYAiIICYBADwoAoEAaK3gCCghsYXRpdHVkZSiAIBIMGAIiCAkPgEAKoEAAEgwYAiIICQ+2NwqgQAA="
private const val SOUTH = "GiJ4AgoHdHJvcGljcyiAIBISGAMiDgkAABqAQAAAygj/PwAPGrIBeAIKBGdyaWQogCASDBgCIggJD7IFCqBAABIMGAIiCAkPmAsKoEAAEgwYAiIICQ/6EQqgQAASDBgCIggJD+oaCqBAABIMGAIiCAkPqCkKoEAAEgsYAiIHCQAPCgCgQBIMGAIiCAnWCg8KAKBAEgwYAiIICaoVDwoAoEASDBgCIggJgCAPCgCgQBIMGAIiCAnWKg8KAKBAEgwYAiIICao1DwoAoEASDBgCIggJgEAPCgCgQBoqeAIKCGxhdGl0dWRlKIAgEgsYAiIHCQ8ACqBAABIMGAIiCAkPyggKoEAA"

internal suspend fun labVectorTiles(): List<MapVectorTile> = withContext(Dispatchers.Default) {
    val paints = listOf(
        VectorPaint("tropics", 0x3300cab1),
        VectorPaint("grid", 0x99ffffff.toInt(), 1.0),
        VectorPaint("latitude", 0xffffc45c.toInt(), 2.0),
    )
    buildList<MapVectorTile> {
        for ((row, data) in listOf(NORTH, SOUTH).withIndex()) {
            val result = decodeVectorTile(Base64.decode(data), paints, pixels = 512, maxTriangles = 128)
            if (result !is VectorMesh) return@withContext emptyList<MapVectorTile>()
            val tile = VectorTileBatch(result)
            repeat(2) { column ->
                val x = column * 0.5
                val y = row * 0.5
                add(MapVectorTile(MapWindow(x, y, x + 0.5, y + 0.5), tile))
            }
        }
    }
}

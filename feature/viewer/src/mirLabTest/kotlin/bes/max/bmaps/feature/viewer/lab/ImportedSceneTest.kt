/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.tiles.VectorDetail
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.feature.viewer.map.presentation.LocalOnlyRepository
import kotlinx.coroutines.test.runTest
import kotlinx.io.bytestring.ByteString
import kotlin.test.*

class ImportedSceneTest {
    @Test fun compatibleLocalTilesUseTheSameDetailPathWithoutProviderIdentity() = runTest {
        val layer = LocalOnlyRepository().manifest.layers.single().copy(
            source = null, tileWidth = 512, tileHeight = 512,
            content = TileContentDescriptor(TileContentKind.VECTOR, emptySet(), TileContentDescriptor.BASIC_VECTOR_STYLE),
        )
        assertTrue(listOf(layer).supportsSurfaceDetail())
        assertFalse(listOf(layer,layer).supportsSurfaceDetail())
        assertFalse(listOf(layer.copy(tileWidth = 256)).supportsSurfaceDetail())
        val keys = mutableListOf<TileKey>()
        val source = surfaceTileSource(object : TileSource {
            override suspend fun read(key: TileKey): TileReadResult {
                keys.add(key)
                return TileReadResult.Vector(ByteString(byteArrayOf(1)))
            }
            override suspend fun close() = Unit
        }, 12)
        val child = assertIs<TileReadResult.Vector>(source.read(TileKey(15,100,200)))
        assertTrue(child.dense)
        assertEquals(VectorDetail(8,4,0),child.detail)
        assertEquals(listOf(TileKey(12,12,25)),keys)
        source.close()
    }
}

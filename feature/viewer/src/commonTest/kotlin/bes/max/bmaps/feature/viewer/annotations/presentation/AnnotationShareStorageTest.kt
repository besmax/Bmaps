/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bes.max.bmaps.core.sharing.SharedDocumentStore
import bes.max.bmaps.core.sharing.SharingLocation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationGeoJson
import kotlin.random.Random
import kotlin.test.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlinx.io.files.*

@OptIn(ExperimentalCoroutinesApi::class)
class AnnotationShareStorageTest {
    @Test
    fun cancelledAndOversizeExportsNeverOpenTheDocumentStore() = runTest {
        val root = Path(SystemTemporaryDirectory, "share-limit-${Random.nextLong().toULong()}")
        try {
            withAnnotationOwner { owner ->
                val model = AnnotationFileViewModel(SharedDocumentStore(SharingLocation(root.toString())))
                owner.attach(model)
                model.share("{}")
                model.cancel()
                runCurrent()
                assertFalse(SystemFileSystem.exists(root))
                model.share("Я".repeat(AnnotationGeoJson.MAX_BYTES / 2 + 1))
                val result = model.state.first { !it.busy }
                assertNotNull(result.error)
                assertFalse(SystemFileSystem.exists(root))
            }
        } finally {
            if (SystemFileSystem.exists(root)) SystemFileSystem.delete(root)
        }
    }
}

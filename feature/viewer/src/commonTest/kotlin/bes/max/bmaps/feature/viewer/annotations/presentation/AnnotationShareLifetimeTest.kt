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
import kotlin.test.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlinx.io.files.SystemTemporaryDirectory

@OptIn(ExperimentalCoroutinesApi::class)
class AnnotationShareLifetimeTest {
    @Test
    fun cancelBeforeDispatchReleasesBusyWithoutWritingAFile() = runTest {
        withAnnotationOwner { owner ->
            val files = SharedDocumentStore(SharingLocation("$SystemTemporaryDirectory/bmaps-cancel-${kotlin.random.Random.nextLong()}"))
            val model = AnnotationFileViewModel(files)
            owner.attach(model)
            repeat(2) {
                model.share("{}")
                assertTrue(model.state.value.busy)
                model.cancel()
                runCurrent()
                assertFalse(model.state.value.busy)
                assertNull(model.state.value.error)
            }
        }
    }
}

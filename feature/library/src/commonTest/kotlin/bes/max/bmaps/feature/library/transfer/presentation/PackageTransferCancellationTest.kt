/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.transfer.presentation

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.core.sharing.*
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.transfer.PackageTransfer
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlinx.io.Buffer
import kotlinx.io.RawSink
import kotlinx.io.RawSource

@OptIn(ExperimentalCoroutinesApi::class)
class PackageTransferCancellationTest {
    @Test
    fun cancellationBeforeDispatchReleasesDocumentAndAllowsRetry() = withTransfer { model ->
        var releases = 0
        model.importFile(PickedDocument("map.bmaps", { error("Cancelled before open") }, { releases++ }))
        model.cancel()
        runCurrent()
        assertEquals(1, releases)
        assertFalse(model.state.value.busy)
        model.importFile(PickedDocument("retry.bmaps", { Buffer() }))
        assertTrue(model.state.value.busy)
        model.cancel()
        runCurrent()
    }

    @Test
    fun completedImportReleasesDocumentOnce() = withTransfer { model ->
        var releases = 0
        model.importFile(PickedDocument("map.bmaps", { Buffer() }, { releases++ }))
        model.state.first { !it.busy }
        assertEquals(1, releases)
        assertIs<TransferEvent.Message>(model.events.first())
    }

    private fun withTransfer(check: suspend TestScope.(PackageTransferViewModel) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        try {
            val model = PackageTransferViewModel(Importer, SharedDocumentStore(SharingLocation("unused")))
            owner.put("transfer", model)
            check(model)
        } finally {
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private object Importer : PackageTransfer {
        override suspend fun importPackage(source: RawSource) = PackageResult.Success(PackageId("map"))
        override suspend fun importMbTiles(source: RawSource, name: String) = error("Unexpected MBTiles")
        override suspend fun exportPackage(id: PackageId, destination: RawSink) = error("Unexpected export")
    }
}

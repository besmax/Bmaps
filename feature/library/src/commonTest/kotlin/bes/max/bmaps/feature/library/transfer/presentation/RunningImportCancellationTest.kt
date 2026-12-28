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
import bes.max.bmaps.domain.mapbuilder.transfer.PackageTransfer
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlinx.io.Buffer
import kotlinx.io.RawSink
import kotlinx.io.RawSource

@OptIn(ExperimentalCoroutinesApi::class)
class RunningImportCancellationTest {
    @Test
    fun cancellationWaitsForCleanupAndDoesNotReportAnOutcome() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        val importer = Importer()
        try {
            val model = PackageTransferViewModel(importer, SharedDocumentStore(SharingLocation("unused")))
            owner.put("import", model)
            var released = 0
            var rejected = 0
            val event = async(start = CoroutineStart.UNDISPATCHED) { model.events.first() }
            try {
                model.importFile(PickedDocument("map.bmaps", { Buffer() }, { released++ }))
                importer.started.await()
                model.cancel()
                importer.cleaning.await()
                assertTrue(model.state.value.busy)
                model.importFile(PickedDocument("other.bmaps", { error("Busy") }, { rejected++ }))
                assertEquals(1, rejected)
                assertEquals(0, released)
                importer.finish.complete(Unit)
                model.state.first { !it.busy }
                runCurrent()
                assertEquals(1, released)
                assertFalse(event.isCompleted)
            } finally {
                event.cancel()
            }
        } finally {
            importer.finish.complete(Unit)
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private class Importer : PackageTransfer {
        val started = CompletableDeferred<Unit>()
        val cleaning = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()

        override suspend fun importPackage(source: RawSource): Nothing {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    cleaning.complete(Unit)
                    finish.await()
                }
            }
        }

        override suspend fun importMbTiles(source: RawSource, name: String) = error("Unexpected MBTiles")
        override suspend fun exportPackage(id: PackageId, destination: RawSink) = error("Unexpected export")
    }
}

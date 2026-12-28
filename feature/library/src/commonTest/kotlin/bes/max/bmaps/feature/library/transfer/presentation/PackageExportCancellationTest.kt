/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.transfer.presentation

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.core.sharing.SharedDocumentStore
import bes.max.bmaps.core.sharing.SharingLocation
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.transfer.PackageTransfer
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import kotlinx.io.RawSink
import kotlinx.io.RawSource
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory

@OptIn(ExperimentalCoroutinesApi::class)
class PackageExportCancellationTest {
    @Test
    fun closingOwnerDuringExportRemovesPartialFileBeforeIdle() = runTest {
        val root = Path(SystemTemporaryDirectory, "bmaps-export-${Random.nextLong().toULong()}")
        val started = CompletableDeferred<Unit>()
        val owner = ViewModelStore()
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val files = SharedDocumentStore(SharingLocation(root.toString()))
            val model = PackageTransferViewModel(SuspendedExport(started), files)
            owner.put("export", model)
            model.export(PackageId("map"))
            started.await()
            assertTrue(SystemFileSystem.list(root).single().name.endsWith(".part"))
            owner.clear()
            model.state.first { !it.busy }
            assertTrue(SystemFileSystem.list(root).isEmpty())
        } finally {
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
            SystemFileSystem.delete(root, mustExist = false)
        }
    }

    private class SuspendedExport(private val started: CompletableDeferred<Unit>) : PackageTransfer {
        override suspend fun exportPackage(id: PackageId, destination: RawSink): Nothing {
            started.complete(Unit)
            awaitCancellation()
        }

        override suspend fun importPackage(source: RawSource) = error("Unexpected import")
        override suspend fun importMbTiles(source: RawSource, name: String) = error("Unexpected MBTiles")
    }
}

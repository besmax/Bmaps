/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.catalog.presentation

import androidx.lifecycle.ViewModelStore
import bes.max.bmaps.domain.mapbuilder.model.MapAvatar
import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.model.PackageSummary
import bes.max.bmaps.domain.mapbuilder.repository.LayerPresentation
import bes.max.bmaps.domain.mapbuilder.repository.OpenedPackage
import bes.max.bmaps.domain.mapbuilder.repository.PackagePage
import bes.max.bmaps.domain.mapbuilder.repository.PackageQuery
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import bes.max.bmaps.domain.mapbuilder.repository.PackageVerificationProgress
import bes.max.bmaps.domain.mapbuilder.repository.PackageVerificationStage
import bmaps.feature.library.generated.resources.*
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class VerificationCancellationTest {
    @Test
    fun lateSuccessAndProgressCannotOverrideCancellation() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val owner = ViewModelStore()
        val finish = CompletableDeferred<Unit>()
        try {
            val model = PackageVerificationViewModel(DelayedRepository(finish))
            owner.put("verification", model)
            model.start(PackageId("map"))
            model.cancel()
            assertTrue(model.state.value.cancelling)
            finish.complete(Unit)
            runCurrent()
            assertFalse(model.state.value.running)
            assertEquals(Res.string.verification_cancelled, model.state.value.result)
            assertEquals(PackageVerificationStage.WAITING, model.state.value.progress.stage)
        } finally {
            finish.complete(Unit)
            owner.clear()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private class DelayedRepository(private val finish: Deferred<Unit>) : PackageRepository {
        override suspend fun verifyFully(
            id: PackageId,
            onProgress: suspend (PackageVerificationProgress) -> Unit,
        ): PackageResult<Unit> = withContext(NonCancellable) {
            finish.await()
            onProgress(PackageVerificationProgress(PackageVerificationStage.DATABASE))
            PackageResult.Success(Unit)
        }

        override fun observe(query: PackageQuery): Flow<PackageResult<PackagePage>> = error("Not used")
        override fun observe(id: PackageId): Flow<PackageResult<PackageSummary>> = error("Not used")
        override suspend fun open(id: PackageId): PackageResult<OpenedPackage> = error("Not used")
        override suspend fun delete(id: PackageId): PackageResult<Unit> = error("Not used")
        override suspend fun setLayerPresentation(id: PackageId, layers: List<LayerPresentation>): PackageResult<Unit> = error("Not used")
        override suspend fun setFavourite(id: PackageId, favourite: Boolean): PackageResult<Unit> = error("Not used")
        override suspend fun setAvatar(id: PackageId, avatar: MapAvatar): PackageResult<Unit> = error("Not used")
    }
}

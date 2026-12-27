/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.download.presentation

import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bmaps.feature.constructor.generated.resources.*
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadCapacityTest {
    private val state = MutableStateFlow(DownloadSubmissionState())

    @Test
    fun earlierReadCannotReplaceCurrentCapacity() = runTest {
        val old = CompletableDeferred<Unit>()
        var reads = 0
        val capacity = DownloadCapacity(this, state) {
            if (++reads == 1) {
                withContext(NonCancellable) { old.await() }
                PackageResult.Success(10L)
            } else PackageResult.Success(20L)
        }
        capacity.refresh()
        runCurrent()
        capacity.refresh()
        runCurrent()
        old.complete(Unit)
        advanceUntilIdle()
        assertEquals(20L, state.value.availableBytes)
    }

    @Test
    fun successfulReadCannotDismissSubmissionFailure() = runTest {
        val capacity = DownloadCapacity(this, state) { PackageResult.Success(20L) }
        capacity.refresh()
        state.value = state.value.copy(error = Res.string.download_credentials_required)
        advanceUntilIdle()
        assertEquals(Res.string.download_credentials_required, state.value.error)
    }

    @Test
    fun readingTheSameCapacityDoesNotResolveInsufficientSpaceForSubmission() = runTest {
        val capacity = DownloadCapacity(this, state) { PackageResult.Success(20L) }
        assertFalse(capacity.checkForSubmission(11L))
        capacity.refresh()
        advanceUntilIdle()
        assertEquals(Res.string.download_insufficient_storage, state.value.error)
        assertNull(state.value.capacityError)
    }

    @Test
    fun newReadCanResolveStorageAccessFailure() = runTest {
        var unavailable = true
        val capacity = DownloadCapacity(this, state) {
            if (unavailable) PackageResult.Failure(PackageFailure.NotFound)
            else PackageResult.Success(20L)
        }
        assertFalse(capacity.checkForSubmission(10L))
        assertEquals(Res.string.download_storage_unavailable, state.value.capacityError)
        unavailable = false
        capacity.refresh()
        advanceUntilIdle()
        assertNull(state.value.capacityError)
        assertTrue(capacity.checkForSubmission(10L))
    }

    @Test
    fun submissionCheckRetiresAnyOutstandingDisplayRead() = runTest {
        val old = CompletableDeferred<Unit>()
        var attempts = 0
        val capacity = DownloadCapacity(this, state) {
            if (++attempts == 1) {
                withContext(NonCancellable) { old.await() }
                PackageResult.Success(10L)
            } else PackageResult.Success(50L)
        }
        capacity.refresh()
        runCurrent()
        assertTrue(capacity.checkForSubmission(20L))
        old.complete(Unit)
        advanceUntilIdle()
        assertEquals(50L, state.value.availableBytes)
    }
}

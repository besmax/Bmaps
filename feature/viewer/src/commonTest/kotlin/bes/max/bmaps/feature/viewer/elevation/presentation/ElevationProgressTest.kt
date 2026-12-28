/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.elevation.presentation

import bes.max.bmaps.domain.mapbuilder.model.PackageId
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ElevationProgressTest {
    private val first = PackageId("first")
    private val other = PackageId("other")

    @Test
    fun reopeningAfterObservationFailureRetriesSamePackage() = runTest {
        var attempts = 0
        val progress = ElevationProgress(backgroundScope, {
            flow {
                if (++attempts == 1) error("offline")
                emit(null)
                awaitCancellation()
            }
        }, {})
        progress.open(first)
        runCurrent()
        assertNotNull(progress.state.value.error)
        progress.open(first)
        runCurrent()
        progress.open(first)
        runCurrent()
        assertEquals(2, attempts)
        assertNull(progress.state.value.error)
    }

    @Test
    fun lateCancelFailureCannotReachReopenedPackage() = runTest {
        val release = CompletableDeferred<Unit>()
        val progress = ElevationProgress(backgroundScope, { flow { awaitCancellation() } }) {
            release.await()
            error("late cancellation failure")
        }
        progress.open(first)
        progress.cancel()
        runCurrent()
        progress.open(other)
        progress.open(first)
        runCurrent()
        release.complete(Unit)
        runCurrent()
        assertNull(progress.state.value.error)
    }

    @Test
    fun failedCleanupCannotPublishToNextPackage() = runTest {
        val progress = ElevationProgress(backgroundScope, { id ->
            flow {
                try {
                    awaitCancellation()
                } finally {
                    if (id == first) error("cleanup")
                }
            }
        }, {})
        progress.open(first)
        runCurrent()
        progress.open(other)
        runCurrent()
        assertNull(progress.state.value.error)
    }
}

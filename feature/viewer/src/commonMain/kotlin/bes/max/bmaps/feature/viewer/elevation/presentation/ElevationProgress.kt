/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.elevation.presentation

import bes.max.bmaps.domain.mapbuilder.elevation.relief.ElevationGenerationJob
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class ElevationProgress(
    private val scope: CoroutineScope,
    private val observe: (PackageId) -> Flow<ElevationGenerationJob?>,
    private val cancelGeneration: suspend (PackageId) -> Unit,
) {
    private val mutableState = MutableStateFlow(ElevationProgressState())
    val state = mutableState.asStateFlow()
    private var current: Observation? = null

    fun open(id: PackageId) {
        val previous = current
        if (previous?.id == id && previous.job.isActive) {
            mutableState.update { it.copy(error = null) }
            return
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext.job
            try {
                observe(id).collect { value ->
                    ensureActive()
                    if (current?.job === owner) mutableState.value = ElevationProgressState(value)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                reportFailure(owner)
            }
        }
        current = Observation(id, job)
        previous?.job?.cancel()
        mutableState.value = ElevationProgressState()
        job.start()
    }

    fun cancel() {
        val owner = current ?: return
        scope.launch {
            try {
                cancelGeneration(owner.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                reportFailure(owner.job)
            }
        }
    }

    private fun reportFailure(owner: Job) {
        if (current?.job === owner && scope.isActive) {
            mutableState.update { it.copy(error = Res.string.relief_generation_failed) }
        }
    }

    private class Observation(val id: PackageId, val job: Job)
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.domain.activity.model.ActivityFailure
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal class TrackOperations(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<TrackState>,
    private val error: (ActivityFailure) -> Unit,
) {
    private var pendingLoad: Job? = null

    fun load(block: suspend () -> Unit) = execute(true, block)

    fun command(block: suspend () -> Unit) = execute(false, block)

    fun cancelLoad() {
        val job = pendingLoad ?: return
        pendingLoad = null
        job.cancel()
        state.update { it.copy(busy = false) }
    }

    private fun execute(load: Boolean, block: suspend () -> Unit) {
        if (state.value.busy) return
        state.update { it.copy(busy = true, error = null) }
        // Register a load before a synchronous collapse can overtake it.
        val start = if (load) CoroutineStart.UNDISPATCHED else CoroutineStart.DEFAULT
        scope.launch(start = start) {
            val owner = coroutineContext.job
            if (load) pendingLoad = owner
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                error(ActivityFailure.StorageUnavailable)
            } finally {
                if (!load || pendingLoad === owner) {
                    pendingLoad = null
                    state.update { it.copy(busy = false) }
                }
            }
        }
    }
}

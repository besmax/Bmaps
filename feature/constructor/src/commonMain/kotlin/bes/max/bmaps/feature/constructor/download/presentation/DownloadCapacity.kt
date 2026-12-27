/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.download.presentation

import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bmaps.feature.constructor.generated.resources.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal class DownloadCapacity(
    private val viewModelScope: CoroutineScope,
    private val mutableState: MutableStateFlow<DownloadSubmissionState>,
    private val read: suspend () -> PackageResult<Long>,
) {
    private var reading: Job? = null

    fun refresh() {
        if (mutableState.value.busy) return
        reading?.cancel()
        reading = viewModelScope.launch {
            val result = read()
            ensureActive()
            when (result) {
                is PackageResult.Success -> mutableState.update {
                    it.copy(availableBytes = result.value, capacityError = null)
                }
                is PackageResult.Failure -> mutableState.update {
                    it.copy(availableBytes = null, capacityError = Res.string.download_storage_unavailable)
                }
            }
        }
    }

    suspend fun checkForSubmission(bytes: Long?): Boolean {
        reading?.cancel()
        reading = null
        val capacity = (read() as? PackageResult.Success)?.value
        currentCoroutineContext().ensureActive()
        val submissionError = when {
            bytes == null -> Res.string.selection_estimate_unavailable
            capacity != null && bytes > capacity / 2 -> Res.string.download_insufficient_storage
            else -> null
        }
        mutableState.update {
            it.copy(
                availableBytes = capacity,
                capacityError = if (capacity == null) Res.string.download_storage_unavailable else null,
                error = submissionError,
            )
        }
        return capacity != null && submissionError == null
    }
}

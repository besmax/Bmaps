/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ActivityLimits
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.navigation.ActivityPositionQuery
import bes.max.bmaps.domain.activity.recording.ActivitySession
import bes.max.bmaps.domain.activity.repository.ActivityRepository
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class TrackRecordedPath(
    private val activities: ActivityRepository,
    private val mutableState: MutableStateFlow<TrackState>,
    private val error: (ActivityFailure) -> Unit,
) {
    suspend fun observe(session: ActivitySession) {
        session.active.map { it?.id }.distinctUntilChanged().collectLatest { id ->
            mutableState.update { it.copy(recorded = persistentListOf()) }
            if (id == null) return@collectLatest
            val path = TrackPathBuffer()
            var cursor = 0L
            while (currentCoroutineContext().isActive) {
                when (val page = activities.positions(id, ActivityPositionQuery(cursor))) {
                    is ActivityResult.Failure -> {
                        error(page.reason)
                        delay(3000)
                    }

                    is ActivityResult.Success -> {
                        withContext(Dispatchers.Default) { page.value.items.forEach(path::add) }
                        if (page.value.items.isNotEmpty() && page.value.nextSequence == null) mutableState.update {
                            it.copy(
                                recorded = path.snapshot()
                            )
                        }
                        val next = page.value.lastSequence ?: page.value.nextSequence
                        if (next != null && next > cursor) cursor = next
                        if (page.value.items.size < ActivityLimits.MAX_PAGE_SIZE) delay(1000)
                    }
                }
            }
        }
    }
}

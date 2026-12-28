/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.core.sharing.SharedDocumentStore
import bes.max.bmaps.domain.activity.exchange.ActivityExportException
import bes.max.bmaps.domain.activity.exchange.ActivityExporter
import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ActivityRecord
import bes.max.bmaps.domain.activity.model.ActivityStatus
import bes.max.bmaps.domain.activity.model.ActivityValidation
import bes.max.bmaps.domain.activity.repository.ActivityCommit
import bes.max.bmaps.domain.activity.repository.ActivityRepository
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

internal class ReviewSession(
    parent: CoroutineScope,
    private val state: MutableStateFlow<ReviewState>,
    private val activities: ActivityRepository,
    private val exporter: ActivityExporter,
    private val files: SharedDocumentStore,
    private val shares: Channel<Pair<Job, ActivityReviewEffect>>,
) {
    private val lifetime = SupervisorJob(parent.coroutineContext.job)
    private val scope = CoroutineScope(parent.coroutineContext + lifetime)
    val cursor = ReviewCursor(scope, state, activities)
    private var exportJob: Job? = null

    fun load(id: String, reader: ActivityReviewReader) {
        scope.launch {
            try {
                val review = withContext(Dispatchers.Default) { reader.read(id) }
                ensureActive()
                state.value = review
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ReviewFailure) {
                update { it.copy(loading = false, error = historyFailure(failure.reason)) }
            } catch (_: Exception) {
                update { it.copy(loading = false, error = Res.string.history_error) }
            }
        }
    }

    fun close() {
        lifetime.cancel()
    }

    fun rename() {
        val draft = state.value
        if (!draft.renaming || !draft.editable) return
        mutate {
            val name = draft.draftName.trim()
            if (name.isEmpty() || name.length > 120) throw ReviewFailure(ActivityFailure.InvalidInput("name"))
            val record = editableRecord(draft)
            val changed = record.copy(name = name, revision = record.revision + 1)
            if (ActivityValidation.record(changed) != null) throw ReviewFailure(ActivityFailure.InvalidInput("name"))
            val saved = activities.commit(ActivityCommit(record.revision, changed)).valueOrThrow()
            update { it.copy(name = saved.name, revision = saved.revision, renaming = false) }
        }
    }

    fun delete() {
        val draft = state.value
        if (!draft.deleting || !draft.editable) return
        mutate {
            activities.delete(editableRecord(draft).id).valueOrThrow()
            cursor.cancel()
            update { it.copy(deleting = false, deleted = true, editable = false, exportable = false) }
        }
    }

    fun exportOptions(show: Boolean) {
        if (state.value.deleted) return
        if (state.value.busy) {
            if (!show) exportJob?.cancel()
            return
        }
        update { it.copy(exporting = show, actionError = null) }
    }

    fun export(kind: Int) {
        val current = state.value
        val id = current.activityId ?: return
        if (current.busy || current.loading || !current.exportable || kind !in 0..1) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val document = if (kind == 1) {
                    files.create("json", "application/json") { exporter.telemetry(id, it) }
                } else {
                    files.create("gpx", "application/gpx+xml") { exporter.recordedPath(id, it) }
                }
                ensureActive()
                shares.send(lifetime to ActivityReviewEffect.Share(document))
                update { it.copy(exporting = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ActivityExportException) {
                ensureActive()
                update { it.copy(actionError = historyFailure(failure.reason)) }
            } catch (_: Exception) {
                ensureActive()
                update { it.copy(actionError = Res.string.history_share_error) }
            }
        }
        exportJob = job
        update { it.copy(busy = true, actionError = null) }
        job.invokeOnCompletion {
            exportJob = null
            update { it.copy(busy = false, exporting = it.exporting && !job.isCancelled) }
        }
        job.start()
    }

    private suspend fun editableRecord(draft: ReviewState): ActivityRecord {
        val record = activities.get(requireNotNull(draft.activityId)).valueOrThrow()
        currentCoroutineContext().ensureActive()
        if (record.revision != draft.revision) throw ReviewFailure(ActivityFailure.RevisionConflict)
        if (record.status != ActivityStatus.COMPLETED) throw ReviewFailure(ActivityFailure.ActivityBusy)
        return record
    }

    private fun mutate(block: suspend () -> Unit) {
        if (state.value.busy || state.value.loading) return
        update { it.copy(busy = true, actionError = null) }
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ReviewFailure) {
                val error = if (failure.reason is ActivityFailure.InvalidInput) {
                    Res.string.history_invalid_name
                } else historyFailure(failure.reason)
                update { it.copy(actionError = error) }
            } catch (_: Exception) {
                update { it.copy(actionError = Res.string.history_error) }
            } finally {
                update { it.copy(busy = false) }
            }
        }
    }

    private fun update(change: (ReviewState) -> ReviewState) {
        if (lifetime.isActive) state.update(change)
    }
}

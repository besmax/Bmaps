/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.sharing.*
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationGeoJson
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.io.Buffer

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class AnnotationFileViewModel(private val files: SharedDocumentStore) : ViewModel() {
    private val mutableState = MutableStateFlow(AnnotationFileState())
    internal val state = mutableState.asStateFlow()
    private val channel = Channel<AnnotationFileEvent>(Channel.BUFFERED)
    internal val events = channel.receiveAsFlow()
    private var work: Job? = null

    fun cancel() {
        val active = work ?: return
        work = null
        active.cancel()
        mutableState.update { it.copy(busy = false) }
    }

    fun nativeFailure() { mutableState.update { it.copy(error = Res.string.annotations_file_error) } }

    fun share(text: String) = launch {
        val bytes = withContext(Dispatchers.Default) {
            text.encodeToByteArray().also { require(it.size <= AnnotationGeoJson.MAX_BYTES) }
        }
        val document = files.create("geojson", "application/geo+json") { sink ->
            currentCoroutineContext().ensureActive()
            val buffer = Buffer().apply { write(bytes) }
            sink.write(buffer, bytes.size.toLong())
            currentCoroutineContext().ensureActive()
        }
        currentCoroutineContext().ensureActive()
        channel.send(AnnotationFileEvent.Share(document))
    }

    private fun launch(block: suspend () -> Unit) {
        if (work != null) return
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (work === coroutineContext.job) nativeFailure()
            } finally {
                if (work === coroutineContext.job) {
                    work = null
                    mutableState.update { it.copy(busy = false) }
                }
            }
        }
        work = job
        mutableState.value = AnnotationFileState(busy = true)
        job.start()
    }
}

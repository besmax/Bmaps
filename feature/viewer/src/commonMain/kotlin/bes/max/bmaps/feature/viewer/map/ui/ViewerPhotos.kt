/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import bes.max.bmaps.core.mapengine.overlay.MapMarkerImage
import bes.max.bmaps.core.mapengine.overlay.MapPhotoLayout
import bes.max.bmaps.core.mapengine.overlay.MapPhotoShape
import bes.max.bmaps.core.sharing.PickedDocument
import bes.max.bmaps.core.sharing.rememberNativeDocuments
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationEditorState
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationHit
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.*
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import org.jetbrains.compose.resources.stringResource

private const val MAX_PHOTO_BYTES = 4L * 1024 * 1024
private const val MAX_PHOTOS = 4
private const val MAX_PREVIEWS = 24

internal class ViewerPhotoPreview(val thumbnails: List<MapMarkerImage>, val image: MapMarkerImage)

internal class ViewerPhotoSession {
    var previews by mutableStateOf<Map<String, ViewerPhotoPreview>>(emptyMap())
        private set

    fun reconcile(state: AnnotationEditorState) {
        if (!state.catalogReady || previews.isEmpty()) return
        val ids = state.catalog.mapNotNullTo(mutableSetOf()) { it.id.takeIf(previews::containsKey) }
        previews = previews.filterKeys { it in ids }
    }

    fun livePhoto(target: AnnotationHit?, state: AnnotationEditorState): MapMarkerImage? {
        val id = (target as? AnnotationHit.Object)?.id ?: return null
        val preview = previews[id] ?: return null
        val ui = state.objectUi(id)
        if (state.draft?.id == id || ui?.moving == true || ui?.deleteConfirmation == true) return null
        return preview.image
    }

    fun clear(id: String) {
        previews = previews - id
    }

    suspend fun add(
        id: String,
        document: PickedDocument,
        current: () -> Boolean,
        decode: (ByteArray) -> MapMarkerImage? = { MapMarkerImage.decode(it) },
    ): Boolean {
        try {
            currentCoroutineContext().ensureActive()
            val previous = previews[id]
            if (!current() || (previous == null && previews.size >= MAX_PREVIEWS)) return false
            val existing = previous?.thumbnails.orEmpty()
            if (existing.size >= MAX_PHOTOS) return false
            val bytes = withContext(Dispatchers.IO) { readPhoto(document) } ?: return false
            if (!current()) return false
            val preview = withContext(Dispatchers.Default) {
                val decoded = decode(bytes) ?: return@withContext null
                ensureActive()
                val thumbnail = MapMarkerImage.photo(decoded, MapPhotoShape.SQUARE, borderPx = 0f, shadow = false)
                val thumbnails = existing + thumbnail
                val image = if (existing.isEmpty()) MapMarkerImage.photo(decoded)
                    else MapMarkerImage.group(thumbnails, MapPhotoLayout.GRID)
                ViewerPhotoPreview(thumbnails, image)
            } ?: return false
            currentCoroutineContext().ensureActive()
            if (!current() || previews[id] !== previous || (previous == null && previews.size >= MAX_PREVIEWS)) return false
            previews = previews + (id to preview)
            return true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        } finally {
            document.dispose()
        }
    }

    private suspend fun readPhoto(document: PickedDocument): ByteArray? = document.open().use { source ->
        val buffer = Buffer()
        while (buffer.size <= MAX_PHOTO_BYTES) {
            currentCoroutineContext().ensureActive()
            val count = source.readAtMostTo(buffer, minOf(65_536L, MAX_PHOTO_BYTES + 1 - buffer.size))
            if (count == -1L) return@use if (buffer.size == 0L) null else buffer.readByteArray()
            if (count <= 0L) return@use null
        }
        null
    }
}

internal fun AnnotationEditorState.acceptsPhoto(id: String): Boolean =
    !busy && draft == null && activeObjectId == id && activeObject?.kind == AnnotationKind.MARKER &&
        !hasMovingObject && activeObjectUi?.deleteConfirmation != true

@Composable
internal fun rememberViewerPhotoActions(
    session: ViewerPhotoSession,
    id: String,
    current: () -> Boolean,
): @Composable () -> Unit {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val count = session.previews[id]?.thumbnails?.size ?: 0
    val documents = rememberNativeDocuments({ document ->
        // Enter the disposal guard even if the native picker outlived this callout.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            loading = true
            try {
                failed = !session.add(id, document, current)
            } finally {
                loading = false
            }
        }
    }, { failed = true })
    return {
        if (count == 0 && session.previews.size >= MAX_PREVIEWS) {
            Text(stringResource(Res.string.viewer_photo_limit, MAX_PREVIEWS), style = MaterialTheme.typography.bodySmall)
        } else if (count < MAX_PHOTOS) {
            TextButton(onClick = { failed = false; documents.pick() }, enabled = !loading) {
                Text(stringResource(Res.string.viewer_photo_add, count, MAX_PHOTOS))
            }
        }
        if (count > 0) TextButton(onClick = { session.clear(id); failed = false }, enabled = !loading) {
            Text(stringResource(Res.string.viewer_photo_clear, count))
        }
        if (failed) Text(stringResource(Res.string.viewer_photo_error),
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import bmaps.feature.viewer.generated.resources.lab_previous_photo
import bmaps.feature.viewer.generated.resources.lab_next_photo
import bmaps.feature.viewer.generated.resources.lab_photo_index
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as BitmapCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bmaps.feature.viewer.generated.resources.Res
import bmaps.feature.viewer.generated.resources.lab_close_selection
import bmaps.feature.viewer.generated.resources.lab_cards_short
import bmaps.feature.viewer.generated.resources.lab_selection_id
import bmaps.feature.viewer.generated.resources.lab_cluster_size
import bmaps.feature.viewer.generated.resources.mir_lab_art_cluster
import bmaps.feature.viewer.generated.resources.mir_lab_art_grand_canyon
import bmaps.feature.viewer.generated.resources.mir_lab_art_location
import bmaps.feature.viewer.generated.resources.mir_lab_art_marker
import bmaps.feature.viewer.generated.resources.mir_lab_art_mount_rainier
import bmaps.feature.viewer.generated.resources.mir_lab_art_photo
import bmaps.feature.viewer.generated.resources.mir_lab_art_yellowstone
import bmaps.feature.viewer.generated.resources.mir_lab_art_yosemite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

internal enum class MirLabArtworkKind { Card, Photo, Cluster, Gps, Pin }

internal fun mirLabArtworkKind(icon: String, selected: Boolean): MirLabArtworkKind = when (icon) {
    "card" -> MirLabArtworkKind.Card
    "hybrid" -> if (selected) MirLabArtworkKind.Card else MirLabArtworkKind.Pin
    "photo" -> MirLabArtworkKind.Photo
    "cluster" -> MirLabArtworkKind.Cluster
    "gps" -> MirLabArtworkKind.Gps
    else -> MirLabArtworkKind.Pin
}

internal fun mirLabPhotoPath(id: String): String? {
    val ordinal = id.toLongOrNull()?.takeIf { it >= 0 } ?: return null
    return "files/lab/photo${ordinal % 4}.jpg"
}

internal fun mirLabArtworkPhase(elapsedMillis: Long): Float = (elapsedMillis.coerceAtLeast(0) % 2_400) / 2_400f

@Composable
internal fun MirLabArtwork(marker: MapMarker, selected: Boolean, elapsedMillis: Long, onSelect: () -> Unit) {
    val kind = mirLabArtworkKind(marker.icon, selected)
    val colors = MaterialTheme.colorScheme
    val accent = if (marker.color == Color.Unspecified) colors.primary else marker.color
    val photoPath = if (kind == MirLabArtworkKind.Photo) mirLabPhotoPath(marker.id) else null
    val label = if (marker.label.isNotBlank()) marker.label else stringResource(
        when (kind) {
            MirLabArtworkKind.Photo -> when (photoPath) {
                "files/lab/photo0.jpg" -> Res.string.mir_lab_art_grand_canyon
                "files/lab/photo1.jpg" -> Res.string.mir_lab_art_mount_rainier
                "files/lab/photo2.jpg" -> Res.string.mir_lab_art_yosemite
                "files/lab/photo3.jpg" -> Res.string.mir_lab_art_yellowstone
                else -> Res.string.mir_lab_art_photo
            }
            MirLabArtworkKind.Card -> Res.string.lab_cards_short
            MirLabArtworkKind.Cluster -> Res.string.mir_lab_art_cluster
            MirLabArtworkKind.Gps -> Res.string.mir_lab_art_location
            else -> Res.string.mir_lab_art_marker
        },
    )
    val select = Modifier
        .selectable(selected = selected, role = Role.Button, onClick = onSelect)
        .semantics { contentDescription = label }
    val borderColor = if (selected) colors.primary else colors.outlineVariant
    val borderWidth = if (selected) 2.dp else 1.dp
    if (marker.icon == "dot") {
        Box(Modifier.size(12.dp).clip(CircleShape).background(accent).then(select))
        return
    }
    when (kind) {
        MirLabArtworkKind.Card -> ArtworkCard(label, accent, elapsedMillis, marker.anchor, borderColor, borderWidth, select)
        MirLabArtworkKind.Photo -> PhotoArtwork(photoPath, borderColor, borderWidth, select)
        MirLabArtworkKind.Cluster -> ClusterArtwork(marker.label, borderColor, borderWidth, select)
        MirLabArtworkKind.Pin, MirLabArtworkKind.Gps -> GlyphArtwork(kind, marker.anchor, accent, selected, select)
    }
}

@Composable
internal fun LabCallout(marker: MapMarker, onDismiss: () -> Unit) {
    val pages = remember(marker.icon, marker.id) {
        if (marker.icon == "photo") labPhotoPages(marker.id) else emptyList()
    }
    val gallery = pages.size > 1
    val pager = if (gallery) key(marker.id) { rememberPagerState { pages.size } } else null
    val photo = pages.getOrNull(pager?.currentPage ?: 0)
    val title = when (marker.icon) {
        "cluster" -> stringResource(Res.string.lab_cluster_size, marker.label)
        "gps" -> stringResource(Res.string.mir_lab_art_location)
        "photo" -> stringResource(when (photo) {
            "files/lab/photo0.jpg" -> Res.string.mir_lab_art_grand_canyon
            "files/lab/photo1.jpg" -> Res.string.mir_lab_art_mount_rainier
            "files/lab/photo2.jpg" -> Res.string.mir_lab_art_yosemite
            else -> Res.string.mir_lab_art_yellowstone
        })
        else -> stringResource(Res.string.mir_lab_art_marker)
    }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val dismiss = stringResource(Res.string.lab_close_selection)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.width(if (gallery) 260.dp else if (photo == null) 158.dp else 218.dp).shadow(4.dp, shape)
                .clip(shape).background(colors.surfaceContainerHigh).border(1.dp, colors.primary, shape)
                .pointerInput(Unit) { detectTapGestures(onTap = {}) },
        ) {
            if (pager != null) {
                val scope = rememberCoroutineScope()
                HorizontalPager(pager, Modifier.fillMaxWidth().height(132.dp)) { page ->
                    LabGalleryImage(pages[page])
                }
                val previous = stringResource(Res.string.lab_previous_photo)
                val next = stringResource(Res.string.lab_next_photo)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                        enabled = pager.currentPage > 0 && !pager.isScrollInProgress,
                        modifier = Modifier.semantics { contentDescription = previous }) { Text("‹") }
                    Text(stringResource(Res.string.lab_photo_index, (pager.currentPage + 1).toString(), pages.size.toString()),
                        style = MaterialTheme.typography.labelLarge)
                    IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                        enabled = pager.currentPage < pages.lastIndex && !pager.isScrollInProgress,
                        modifier = Modifier.semantics { contentDescription = next }) { Text("›") }
                }
            }
            Row(Modifier.padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (photo != null && !gallery) PhotoArtwork(photo, colors.outlineVariant, 1.dp, Modifier)
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(title, style = MaterialTheme.typography.labelLarge, color = colors.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(Res.string.lab_selection_id, marker.id), color = colors.primary,
                        style = MaterialTheme.typography.labelMedium)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.semantics { contentDescription = dismiss }) {
                    Text("×", style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        Canvas(Modifier.size(14.dp, 7.dp)) {
            drawPath(Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width / 2, size.height)
                this.close()
            }, colors.primary)
        }
    }
}

@Composable
private fun LabGalleryImage(path: String) {
    val bitmap by produceState<ImageBitmap?>(null, path) { value = MirLabPhotos.image(path) }
    val image = bitmap
    if (image == null) PhotoArtwork(path, MaterialTheme.colorScheme.outlineVariant, 1.dp, Modifier)
    else Image(image, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
}

@Composable
private fun ArtworkCard(
    label: String,
    accent: Color,
    elapsedMillis: Long,
    anchor: MapMarkerAnchor,
    border: Color,
    borderWidth: Dp,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.width(156.dp).heightIn(min = 54.dp).shadow(3.dp, shape).clip(shape)
                .background(colors.surfaceContainerHigh).border(borderWidth, border, shape).then(modifier)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Canvas(Modifier.size(34.dp).background(colors.surface, CircleShape)) {
                val angle = mirLabArtworkPhase(elapsedMillis) * 360f
                val inset = 4.dp.toPx()
                val arcSize = Size(size.width - 2 * inset, size.height - 2 * inset)
                drawCircle(accent.copy(alpha = .18f), radius = arcSize.minDimension / 2, style = Stroke(2.dp.toPx()))
                drawArc(accent, angle - 90, 110f, useCenter = false, topLeft = Offset(inset, inset), size = arcSize,
                    style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                drawCircle(accent, radius = 4.dp.toPx())
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(label, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Canvas(Modifier.fillMaxWidth().height(3.dp)) {
                    val phase = mirLabArtworkPhase(elapsedMillis)
                    val fraction = .55f - .35f * cos(2 * PI * phase).toFloat()
                    val radius = CornerRadius(size.height / 2)
                    drawRoundRect(colors.surface, cornerRadius = radius)
                    drawRoundRect(accent, size = Size(size.width * fraction, size.height), cornerRadius = radius)
                }
            }
        }
        if (anchor == MapMarkerAnchor.BOTTOM_CENTER) {
            Canvas(Modifier.size(width = 14.dp, height = 6.dp)) {
                drawPath(Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width / 2, size.height)
                    close()
                }, border)
            }
        }
    }
}

@Composable
private fun PhotoArtwork(path: String?, border: Color, borderWidth: Dp, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val frameShape = RoundedCornerShape(15.dp)
    val cropShape = RoundedCornerShape(11.dp)
    key(path) {
        val image by produceState<ImageBitmap?>(null) {
            if (path != null) value = MirLabPhotos.image(path)
        }
        Box(Modifier.size(58.dp).shadow(3.dp, frameShape).clip(frameShape)
            .background(colors.surfaceContainerHigh).border(borderWidth, border, frameShape).then(modifier).padding(4.dp)) {
            val bitmap = image
            if (bitmap != null) {
                Image(bitmap, contentDescription = null, modifier = Modifier.fillMaxSize().clip(cropShape),
                    contentScale = ContentScale.Crop)
            } else {
                Canvas(Modifier.fillMaxSize().clip(cropShape).background(colors.secondaryContainer)) {
                    val ink = colors.onSecondaryContainer
                    drawCircle(ink.copy(alpha = .8f), size.minDimension * .08f, Offset(size.width * .72f, size.height * .28f))
                    drawPath(Path().apply {
                        moveTo(0f, size.height)
                        lineTo(size.width * .37f, size.height * .43f)
                        lineTo(size.width * .59f, size.height * .71f)
                        lineTo(size.width * .74f, size.height * .54f)
                        lineTo(size.width, size.height * .86f)
                        lineTo(size.width, size.height)
                        close()
                    }, ink.copy(alpha = .7f))
                }
            }
        }
    }
}

@Composable
private fun ClusterArtwork(label: String, border: Color, borderWidth: Dp, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(48.dp).shadow(2.dp, CircleShape).clip(CircleShape)
        .background(colors.secondaryContainer).border(borderWidth, border, CircleShape).then(modifier),
        contentAlignment = Alignment.Center) {
        if (label.isNotBlank()) {
            Text(label, Modifier.padding(horizontal = 6.dp).clearAndSetSemantics {}, color = colors.onSecondaryContainer,
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Canvas(Modifier.size(17.dp)) {
                val radius = size.minDimension / 5
                drawCircle(colors.onSecondaryContainer, radius, Offset(center.x, radius))
                drawCircle(colors.onSecondaryContainer, radius, Offset(radius, size.height - radius))
                drawCircle(colors.onSecondaryContainer, radius, Offset(size.width - radius, size.height - radius))
            }
        }
    }
}

@Composable
private fun GlyphArtwork(kind: MirLabArtworkKind, anchor: MapMarkerAnchor, accent: Color, selected: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val rim = if (selected) colors.primary else colors.surface
    val contrast = colors.onSurface
    val alignment = if (anchor == MapMarkerAnchor.BOTTOM_CENTER) Alignment.BottomCenter else Alignment.Center
    Box(Modifier.size(48.dp).clip(CircleShape).then(modifier), contentAlignment = alignment) {
        Box(Modifier.size(34.dp).drawWithCache {
            val width = size.width.roundToInt()
            val height = size.height.roundToInt()
            val snapshot = if (width in 1..192 && height in 1..192) {
                val snapshotKey = GlyphSnapshotKey(kind, accent, rim, contrast, selected, width, height)
                glyphSnapshots.getOrCreate(snapshotKey) {
                    val bitmap = ImageBitmap(width, height)
                    val bitmapSize = Size(width.toFloat(), height.toFloat())
                    CanvasDrawScope().draw(this, layoutDirection, BitmapCanvas(bitmap), bitmapSize) {
                        drawGlyph(kind, accent, rim, contrast, selected)
                    }
                    bitmap
                }
            } else null
            onDrawBehind {
                if (snapshot != null) drawImage(snapshot) else drawGlyph(kind, accent, rim, contrast, selected)
            }
        })
    }
}

private fun DrawScope.drawGlyph(kind: MirLabArtworkKind, accent: Color, rim: Color, contrast: Color, selected: Boolean) {
    val unit = size.minDimension
    if (kind == MirLabArtworkKind.Gps) {
        drawCircle(accent.copy(alpha = .28f), radius = unit * .48f)
        drawCircle(rim, radius = unit * .31f)
        drawCircle(accent, radius = unit * .23f)
        drawCircle(rim, radius = unit * .065f)
        if (selected) drawCircle(contrast, radius = unit * .45f, style = Stroke(unit * .04f))
        return
    }

    val w = size.width
    val h = size.height
    val pin = Path().apply {
        moveTo(w * .5f, h * .96f)
        cubicTo(w * .4f, h * .79f, w * .16f, h * .55f, w * .16f, h * .37f)
        cubicTo(w * .16f, h * -.08f, w * .84f, h * -.08f, w * .84f, h * .37f)
        cubicTo(w * .84f, h * .55f, w * .6f, h * .79f, w * .5f, h * .96f)
        close()
    }
    drawPath(pin, contrast.copy(alpha = .55f), style = Stroke(unit * .13f))
    drawPath(pin, accent)
    drawPath(pin, rim, style = Stroke(unit * if (selected) .085f else .064f))
    drawCircle(rim, radius = unit * .095f, center = Offset(w * .5f, h * .35f))
}

private object MirLabPhotos {
    private val lock = Mutex()
    private val images = mutableMapOf<String, ImageBitmap?>()

    suspend fun image(path: String): ImageBitmap? = lock.withLock {
        if (path in images) return@withLock images[path]
        val image = try {
            withContext(Dispatchers.Default) { Res.readBytes(path).decodeToImageBitmap() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        images[path] = image
        image
    }
}

@Immutable
private data class GlyphSnapshotKey(
    val kind: MirLabArtworkKind,
    val accent: Color,
    val rim: Color,
    val contrast: Color,
    val selected: Boolean,
    val width: Int,
    val height: Int,
)

// Only icon pixels are shared. Localized labels and selection actions stay in the live node.
private val glyphSnapshots = MirLabGlyphCache<GlyphSnapshotKey, ImageBitmap>(capacity = 24)

internal class MirLabGlyphCache<K, V : Any>(private val capacity: Int) {
    init { require(capacity > 0) }

    private val values = linkedMapOf<K, V>()

    fun getOrCreate(key: K, create: () -> V): V {
        val value = values.remove(key) ?: create()
        if (values.size == capacity) values.remove(values.keys.first())
        values[key] = value
        return value
    }
}

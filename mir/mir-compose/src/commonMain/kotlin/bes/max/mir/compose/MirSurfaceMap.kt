/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * Hosts a caller-owned [surface] behind measured, upright Compose markers. Apply the supplied
 * fill modifier to the surface and give [modifier] bounded space. The caller manages the native
 * session, submits frames and owns input. Keep the host in composition across camera updates.
 *
 * Supply only Compose-owned [markers] in back-to-front order, for example the labels projected
 * from a [bes.max.mir.SceneFrame]. Replace the list on edits. [markerKey] must return a unique,
 * stable ID per marker. [markerZIndex] defaults to zero. Larger values draw above smaller ones
 * and ties retain list order. All markers are above the surface, even at negative depth.
 *
 * [markerContent] is measured within the viewport. [markerOffset] returns its top left in
 * absolute physical pixels given the measured size. Placement rounds to the nearest pixel
 * and clips to the surface. Keep the list bounded because even offscreen content is measured.
 *
 * [overlayModifier] can install gestures over the entire surface, including when the list is
 * empty. Its read-only size map is updated in place during layout. Read it on the UI thread
 * when handling input, outside composition. By default this host handles no gestures or picks.
 */
@Composable
fun <T> MirSurfaceMap(
    markers: List<T>,
    markerKey: (T) -> String,
    markerOffset: (T, IntSize) -> Offset,
    surface: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    markerZIndex: (T) -> Float = { 0f },
    overlayModifier: @Composable (Map<String, IntSize>) -> Modifier = { Modifier },
    markerContent: @Composable (T) -> Unit,
) {
    Box(modifier) {
        surface(Modifier.fillMaxSize())
        val sizes = remember { mutableMapOf<String, IntSize>() }
        Layout(
            modifier = Modifier.matchParentSize().clipToBounds().then(overlayModifier(sizes)),
            content = {
                KeyedSurfaceMarkers(markers, markerKey) { marker ->
                    Box { markerContent(marker) }
                }
            },
        ) { children, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val placeables = children.map { it.measure(loose) }
            val viewport = IntSize(constraints.maxWidth, constraints.maxHeight)
            layout(viewport.width, viewport.height) {
                placeSurfaceMarkers(
                    markers, viewport, sizes, markerKey, markerOffset, markerZIndex,
                    sizeAt = { placeables[it].let { child -> IntSize(child.width, child.height) } },
                ) { index, offset, depth -> placeables[index].place(offset, depth) }
            }
        }
    }
}

@Composable
internal inline fun <T> KeyedSurfaceMarkers(
    markers: List<T>,
    markerKey: (T) -> String,
    content: @Composable (T) -> Unit,
) {
    for (marker in markers) key(markerKey(marker)) { content(marker) }
}

internal inline fun <T> placeSurfaceMarkers(
    markers: List<T>,
    viewport: IntSize,
    sizes: MutableMap<String, IntSize>,
    markerKey: (T) -> String,
    markerOffset: (T, IntSize) -> Offset,
    markerZIndex: (T) -> Float,
    sizeAt: (Int) -> IntSize,
    place: (Int, IntOffset, Float) -> Unit,
) {
    sizes.clear()
    markers.forEachIndexed { index, marker ->
        val size = sizeAt(index)
        sizes[markerKey(marker)] = size
        val (x, y) = markerOffset(marker, size)
        if (x + size.width > 0 && y + size.height > 0 && x < viewport.width && y < viewport.height) {
            place(index, IntOffset(x.roundToInt(), y.roundToInt()), markerZIndex(marker))
        }
    }
}

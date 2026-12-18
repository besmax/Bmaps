/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key as compositionKey
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints

/**
 * Request a single offscreen draw of static, noninteractive, software-canvas compatible artwork.
 * Advance requestGeneration on a renderer miss after pixel eviction.
 * Place in a drawn overlay. The renderer owns pose, visibility and hit testing.
 */
@Composable
fun MarkerArtwork(
    recorder: MarkerArtworkRecorder,
    key: MarkerArtworkKey,
    requestGeneration: Long = 0,
    artwork: @Composable () -> Unit,
) {
    if (!recorder.accepts(key)) return
    var complete by remember(recorder, key, requestGeneration) { mutableStateOf(false) }
    if (complete) return
    if (key in recorder) {
        SideEffect {
            // Touch LRU order only after Compose commits the request.
            complete = recorder[key] != null
        }
        return
    }

    Box(
        propagateMinConstraints = true,
        modifier = Modifier
            .clearAndSetSemantics {}
            .layout { measurable, constraints ->
                val child = measurable.measure(Constraints.fixed(key.width, key.height))
                layout(constraints.minWidth, constraints.minHeight) { child.place(0, 0) }
            }
            .drawWithContent {
                recorder.record(key) { buffer ->
                    val bitmap = ImageBitmap(key.width, key.height)
                    draw(this, layoutDirection, Canvas(bitmap), size) {
                        this@drawWithContent.drawContent()
                    }
                    bitmap.readPixels(buffer)
                }
                complete = true
            },
    ) {
        compositionKey(key) { artwork() }
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

@OptIn(ExperimentalComposeUiApi::class)
class MarkerArtworkSceneTest {
    @Test
    fun rendererMissReopensAnEvictedRequestOnlyOnce() {
        org.junit.Assume.assumeTrue("Requires native Skiko", System.getProperty("skiko.library.path") != null)
        val key = MarkerArtworkKey(1, 0, 1, 1)
        val request = mutableStateOf(0L)
        val ids = mutableListOf<Long>()
        val recorder = MarkerArtworkRecorder(4) { ids += it.key.id }
        val scene = ImageComposeScene(16, 16, layoutDirection = LayoutDirection.Ltr) {
            MarkerArtwork(recorder, key, request.value) {
                Canvas(Modifier.fillMaxSize()) { drawRect(Color.Red) }
            }
        }
        try {
            scene.render(0L).close()
            recorder.record(key.copy(id = 2)) { it[0] = 0 }
            repeat(3) { scene.render(1L + it).close() }
            assertEquals(listOf(1L, 2L), ids)
            request.value++
            repeat(5) { scene.render(4L + it).close() }
            assertEquals(listOf(1L, 2L, 1L), ids)
        } finally {
            scene.close()
        }
    }

    @Test
    fun capturesOnlyTheRequestedPixelsFromRealComposeContent() {
        org.junit.Assume.assumeTrue("Requires native Skiko", System.getProperty("skiko.library.path") != null)
        val uploads = mutableListOf<MarkerArtworkPixels>()
        val recorder = MarkerArtworkRecorder(64) { uploads += it }
        val key = mutableStateOf(MarkerArtworkKey(3, 0, 2, 1))
        val position = mutableStateOf(0)
        var draws = 0
        val scene = ImageComposeScene(16, 16, layoutDirection = LayoutDirection.Ltr) {
            val x = position.value
            MarkerArtwork(recorder, key.value) {
                Canvas(Modifier.fillMaxSize()) {
                    draws++
                    drawRect(if (x == 0) Color.Red.copy(alpha = .5f) else Color.Blue, size = Size(1f, 1f))
                }
            }
        }
        try {
            for (frame in 0..10) {
                position.value = frame
                scene.render(frame.toLong()).close()
            }
            assertEquals(1, draws)
            assertContentEquals(byteArrayOf(-128, 0, 0, -128, 0, 0, 0, 0), uploads.single().copyRgba())
            key.value = key.value.copy(revision = 1, width = 1)
            scene.render(11L).close()
            assertEquals(2, draws)
            assertEquals(2, uploads.size)
            assertContentEquals(byteArrayOf(0, 0, -1, -1), uploads.last().copyRgba())
        } finally {
            scene.close()
        }
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toRect
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class MarkerHandoffSceneTest {
    private val preview = IntRect(8, 8, 56, 56)
    private val panel = Rect(40f, 112f, 120f, 160f)
    private val activated = mutableListOf<Long>()
    private val mapTaps = mutableListOf<Offset>()

    @Test
    fun oneFocusedActionFollowsThePreviewToThePanelAndBack() {
        assumeTrue("Requires Skiko", !System.getProperty("skiko.library.path").isNullOrBlank())
        val state = MarkerHandoffState(1)
        val ready = mutableStateOf(false)
        assertTrue(state.select(31, MarkerHandoffFrame(1, 1, true), settled = false))
        val scene = ImageComposeScene(160, 160, layoutDirection = LayoutDirection.Ltr) {
            MarkerHandoffHost(
                state = state,
                previewBounds = preview,
                description = "Marker 31",
                actionLabel = "Open",
                onActivate = activated::add,
                map = { selection, activatePreview ->
                    Box(Modifier.fillMaxSize().pointerInput(selection) {
                        detectTapGestures { point ->
                            mapTaps += point
                            if (preview.toRect().contains(point)) activatePreview(31)
                        }
                    })
                },
                panel = { if (ready.value) Box(Modifier.size(80.dp, 48.dp)) },
            )
        }
        try {
            scene.render(0L).close()
            val focusId = scene.verifyAction(preview.toRect())
            assertTrue(state.sample(31, MarkerHandoffFrame(1, 2, true), settled = true))
            scene.render(16L).close()
            assertEquals(focusId, scene.verifyAction(preview.toRect()))

            ready.value = true
            scene.render(32L).close()
            val placed = if (state.selection!!.showPanel) panel else preview.toRect()
            assertEquals(focusId, scene.verifyAction(placed))
            scene.render(48L).close()
            assertTrue(state.selection!!.showPanel)
            assertEquals(focusId, scene.verifyAction(panel))

            ready.value = false
            scene.render(52L).close()
            assertTrue(scene.semanticsOwners.single().getAllSemanticsNodes(mergingEnabled = false)
                .single { SemanticsActions.OnClick in it.config }.boundsInRoot.width > 0)
            scene.render(56L).close()
            assertEquals(focusId, scene.verifyAction(preview.toRect()))

            assertTrue(state.sample(31, MarkerHandoffFrame(1, 3, true), settled = false))
            scene.render(64L).close()
            assertEquals(focusId, scene.verifyAction(preview.toRect()))
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.verifyAction(bounds: Rect): Int {
        val nodes = semanticsOwners.single().getAllSemanticsNodes(mergingEnabled = false)
        val control = nodes.single { SemanticsActions.OnClick in it.config }
        assertTrue(control.config[SemanticsProperties.Focused])
        assertEquals(bounds, control.boundsInRoot)
        val click = control.config[SemanticsActions.OnClick]
        assertEquals("Open", click.label)
        assertTrue(click.action!!.invoke())
        assertEquals(listOf(31L), activated)
        activated.clear()

        mapTaps.clear()
        tap(preview.toRect().center)
        assertEquals(if (bounds == panel) emptyList() else listOf(31L), activated)
        tap(panel.center)
        assertEquals(listOf(31L), activated)
        activated.clear()
        val expected = if (bounds == panel) listOf(preview.toRect().center) else listOf(preview.toRect().center, panel.center)
        assertEquals(expected, mapTaps)
        return control.id
    }

    private fun ImageComposeScene.tap(point: Offset) {
        sendPointerEvent(PointerEventType.Press, point)
        sendPointerEvent(PointerEventType.Release, point)
    }
}

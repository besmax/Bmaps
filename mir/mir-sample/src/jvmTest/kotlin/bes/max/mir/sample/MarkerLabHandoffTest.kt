/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class MarkerLabHandoffTest {
    @Test
    fun labTransfersOneSaveActionBetweenTheFixedPanelAndMovingBeacon() {
        assumeTrue("Requires Skiko", !System.getProperty("skiko.library.path").isNullOrBlank())
        val scene = ImageComposeScene(640, 720, layoutDirection = LayoutDirection.Ltr) { MarkerLab() }
        try {
            scene.frames(0..32)
            assertEquals("Show details", scene.beacon().actionLabel)
            scene.tapControl("Handoff")
            scene.frames(33..36)
            val panel = scene.beacon()
            val fixed = panel.boundsInRoot
            assertEquals("Save", panel.actionLabel)
            assertTrue(panel.config[SemanticsProperties.Focused])
            assertEquals(320f, fixed.center.x, 1f)
            scene.tap(fixed.center)
            scene.frames(37..38)
            assertEquals("Unsave", scene.beacon().actionLabel)

            scene.tap(Offset(540f, 160f))
            scene.frames(39..46)
            val moving = scene.beacon()
            val preview = moving.boundsInRoot
            assertEquals(panel.id, moving.id)
            assertTrue(moving.config[SemanticsProperties.Focused])
            assertTrue(preview.bottom < fixed.top)
            scene.tap(preview.center)
            scene.frames(47..51)
            assertEquals("Save", scene.beacon().actionLabel)
            assertTrue(scene.beacon().boundsInRoot.left > preview.left)

            scene.frames(52..71)
            val settled = scene.beacon()
            assertEquals(panel.id, settled.id)
            assertTrue(settled.config[SemanticsProperties.Focused])
            assertEquals(fixed, settled.boundsInRoot)
            assertTrue(settled.config[SemanticsActions.OnClick].action!!.invoke())
            scene.frames(72..73)
            assertEquals("Unsave", scene.beacon().actionLabel)
            scene.tapControl("Exit handoff")
            scene.frames(74..76)
            assertEquals("Show details", scene.beacon().actionLabel)
        } finally {
            scene.close()
        }
    }

    private val SemanticsNode.actionLabel get() = config[SemanticsActions.OnClick].label

    private fun ImageComposeScene.beacon() = nodes().single { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("North Beacon") } == true
    }

    private fun ImageComposeScene.nodes() = semanticsOwners.single().getAllSemanticsNodes(mergingEnabled = false)

    private fun ImageComposeScene.tapControl(label: String) {
        val button = nodes().singleOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
        }
        assertTrue(button != null, "Missing lab control $label")
        tap(button.boundsInRoot.center)
    }

    private fun ImageComposeScene.tap(point: Offset) {
        sendPointerEvent(PointerEventType.Press, point)
        sendPointerEvent(PointerEventType.Release, point)
    }

    private fun ImageComposeScene.frames(range: IntRange) {
        for (frame in range) render(frame * 16_000_000L).close()
    }
}

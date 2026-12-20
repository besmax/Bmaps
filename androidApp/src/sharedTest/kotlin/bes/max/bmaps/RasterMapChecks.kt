/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test

abstract class RasterMapChecks {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @org.junit.Before
    fun useOfflineFixture() {
        compose.activity.intent.putExtra("fixture-map", true)
        compose.activityRule.scenario.recreate()
    }

    @Test fun fixturePixelsRenderAfterNavigationAndRecreation() {
        compose.onNodeWithContentDescription("Add map").performClick()
        compose.onNodeWithText("Build a map").performClick()
        compose.onNodeWithText("Open map").performClick()
        assertFixtureRendered()
        compose.activityRule.scenario.recreate()
        assertFixtureRendered()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Open map").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Your maps").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add map").performClick()
        compose.onNodeWithText("Build a map").performClick()
        compose.onNodeWithText("Open map").performClick()
        assertFixtureRendered()
    }

    private fun assertFixtureRendered() {
        compose.waitUntil(10_000) {
            val map = compose.onAllNodesWithTag("sample-map").fetchSemanticsNodes().singleOrNull()
                ?: return@waitUntil false
            val bounds = map.boundsInWindow
            val offset = compose.runOnIdle {
                IntArray(2).also { compose.activity.window.decorView.getLocationOnScreen(it) }
            }
            // Mir's SurfaceView is composited separately from the Compose window.
            val screen = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                ?: return@waitUntil false
            try {
                val left = (offset[0] + bounds.left.toInt()).coerceAtLeast(0)
                val top = (offset[1] + bounds.top.toInt()).coerceAtLeast(0)
                val width = minOf(screen.width, offset[0] + bounds.right.toInt()) - left
                val height = minOf(screen.height, offset[1] + bounds.bottom.toInt()) - top
                if (width <= 0 || height <= 0) return@waitUntil false
                hasFixtureWater(screen.asImageBitmap().toPixelMap(left, top, width, height))
            } finally {
                screen.recycle()
            }
        }
    }

    private fun hasFixtureWater(pixels: PixelMap): Boolean {
        var waterPixels = 0
        for (y in 0 until pixels.height step 12) for (x in 0 until pixels.width step 12) {
            val color = pixels[x, y]
            if (color.red in 0.45f..0.57f && color.green in 0.70f..0.82f && color.blue in 0.79f..0.91f) waterPixels++
        }
        return waterPixels > 20
    }
}

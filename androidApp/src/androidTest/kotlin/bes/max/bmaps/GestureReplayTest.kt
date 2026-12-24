/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.security.MessageDigest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GestureReplayTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun fling() = replay(hold = false)

    @Test fun stationaryRelease() = replay(hold = true)

    private fun replay(hold: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, MainActivity::class.java).putExtra("fixture-map", true)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            replayOnMap(scenario, hold)
        }
    }

    private fun replayOnMap(scenario: ActivityScenario<MainActivity>, hold: Boolean) {
        compose.onNodeWithContentDescription("Add map").performClick()
        compose.onNodeWithText("Build a map").performClick()
        compose.onNodeWithText("Open map").performClick()
        val map = compose.onNodeWithTag("sample-map")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("sample-map").fetchSemanticsNodes().size == 1
        }
        val bounds = map.fetchSemanticsNode().boundsInWindow
        val origin = IntArray(2)
        scenario.onActivity { it.window.decorView.getLocationOnScreen(origin) }
        val x = origin[0] + bounds.center.x.toInt()
        val y = origin[1] + bounds.center.y.toInt()
        val before = stableFrame(x, y, null)
        compose.mainClock.autoAdvance = false
        try {
            map.performTouchInput { replaySwipe(hold) }
            compose.mainClock.advanceTimeBy(4_000)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.waitForIdle()
        val after = stableFrame(x, y, before)
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
            putString("mirReplay", "$before/$after")
        })
    }

    private fun TouchInjectionScope.replaySwipe(hold: Boolean) {
        val start = center + Offset(127f, -78f)
        val delta = Offset(-233f, 155f)
        down(start)
        for (step in 1..23) {
            moveTo(start + delta * (step / 23f), delayMillis = 20)
        }
        advanceEventTime(if (hold) 601 else 1)
        up()
    }

    private fun stableFrame(x: Int, y: Int, excluded: String?): String {
        var previous: String? = null
        var matches = 0
        var sampleAt = 0L
        compose.waitUntil(15_000) {
            if (SystemClock.elapsedRealtime() < sampleAt) return@waitUntil false
            sampleAt = SystemClock.elapsedRealtime() + 200
            val current = fixtureDigest(x, y)
            matches = if (current != null && current != excluded && current == previous) matches + 1 else 0
            previous = current
            matches >= 3
        }
        return checkNotNull(previous)
    }

    private fun fixtureDigest(x: Int, y: Int): String? {
        val screen = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return null
        try {
            require(x >= 128 && y >= 128 && x + 128 <= screen.width && y + 128 <= screen.height)
            val pixels = IntArray(256 * 256)
            screen.getPixels(pixels, 0, 256, x - 128, y - 128, 256, 256)
            val water = pixels.count { color ->
                (color shr 16 and 255) in 115..145 && (color shr 8 and 255) in 178..210 &&
                    (color and 255) in 201..233
            }
            if (water < 500) return null
            val bytes = ByteBuffer.allocate(pixels.size * 4)
            bytes.asIntBuffer().put(pixels)
            return MessageDigest.getInstance("SHA-256").digest(bytes.array()).toHexString()
        } finally {
            screen.recycle()
        }
    }
}

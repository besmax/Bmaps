/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClearProbeRunTest {
    private val calls = mutableListOf<String>()
    private var failAt: String? = null
    private val driver = object : ClearProbeDriver<String> {
        private fun record(call: String): Int {
            calls += call
            return if (call == failAt) 17 else 0
        }

        override fun start(backend: Int, surface: String, width: Int, height: Int) =
            record("start $backend $surface $width $height")

        override fun add(surface: String, width: Int, height: Int) = record("add $surface $width $height")
        override fun replace(surface: String, width: Int, height: Int) = record("replace $surface $width $height")
        override fun frame() = record("frame")
        override fun stop() { calls += "stop" }
        override fun loss() { calls += "loss" }
    }

    private fun runFor(action: String) = ClearProbeRun(
        checkNotNull(ClearProbeAction.parse(action, debuggable = true, fresh = true)),
        driver,
        framesPerPhase = 2,
    )

    @Test
    fun onlyExplicitFreshDebugActionsAreAccepted() {
        for (backend in listOf("vulkan", "gles")) {
            for (scenario in listOf("surfaces", "loss", "reinit")) {
                val value = "$backend-$scenario"
                assertEquals(if (backend == "vulkan") 1 else 2, ClearProbeAction.parse(value, true, true)?.backend)
                assertNull(ClearProbeAction.parse(value, false, true))
                assertNull(ClearProbeAction.parse(value, true, false))
            }
        }
        assertEquals(ClearProbeAction.INSPECT, ClearProbeAction.parse("inspect", true, true))
        assertNull(ClearProbeAction.parse("inspect", false, true))
        for (value in listOf(null, "", "loss", "metal-loss", "vulkan", "gles-unknown", "vulkan-loss ")) {
            assertNull(ClearProbeAction.parse(value, true, true))
        }
    }

    @Test
    fun waitsForThreeDistinctSizedWindowsThenFramesBeforeAndAfterEachChange() {
        val run = runFor("vulkan-surfaces")
        run.available(2, "third", 300, 400)
        run.available(0, "primary", 100, 0)
        run.available(1, "second", 200, 300)
        assertTrue(run.tick())
        assertTrue(calls.isEmpty())
        run.available(0, "primary", 100, 200)
        repeat(5) {
            assertTrue(run.tick())
            assertEquals(it + 1, calls.count { call -> call == "frame" })
        }
        assertFalse(run.tick())
        assertFalse(run.tick())
        run.cancel()
        assertEquals(
            listOf(
                "start 1 primary 100 200", "frame", "frame",
                "add second 200 300", "frame", "frame",
                "replace third 300 400", "frame", "frame", "stop",
            ),
            calls,
        )
    }

    @Test
    fun duplicateSurfaceCannotStandInForReplacement() {
        val run = runFor("gles-surfaces")
        run.available(0, "a", 1, 2)
        run.available(1, "b", 1, 2)
        run.available(2, "b", 1, 2)
        repeat(8) { run.tick() }
        assertTrue(calls.isEmpty())
    }

    @Test
    fun reinitializesExactlyOnceWithTheSameWindowAfterCleanStop() {
        val run = runFor("gles-reinit")
        run.available(0, "a", 7, 9)
        repeat(3) { assertTrue(run.tick()) }
        assertFalse(run.tick())
        assertEquals(
            List(2) { listOf("start 2 a 7 9", "frame", "frame", "stop") }.flatten(),
            calls,
        )
    }

    @Test
    fun delaysLossUntilSuccessfulFramesAndNeverRetriesIfInjectionReturns() {
        val run = runFor("vulkan-loss")
        run.available(0, "a", 7, 9)
        assertTrue(run.tick())
        assertFalse(run.tick())
        assertFalse(run.tick())
        assertEquals(listOf("start 1 a 7 9", "frame", "frame", "loss", "stop"), calls)
    }

    @Test
    fun cancelsBeforeSurfaceDestructionAndIgnoresQueuedFramesAndRepeatedStops() {
        for (resize in listOf(false, true)) {
            calls.clear()
            val run = runFor("gles-loss")
            run.available(0, "a", 7, 9)
            assertTrue(run.tick())
            run.available(0, "a", 7, 9)
            assertEquals(2, calls.size)
            if (resize) run.available(0, "a", 8, 9) else run.cancel()
            assertEquals(listOf("start 2 a 7 9", "frame", "stop"), calls)
            run.cancel()
            run.available(0, "a", 7, 9)
            assertFalse(run.tick())
            assertEquals(3, calls.size)
        }
    }

    @Test
    fun failedStartOrSubmissionCannotReachLossOrRetry() {
        for (failure in listOf("start 2 a 7 9", "frame")) {
            calls.clear()
            failAt = failure
            val run = runFor("gles-loss")
            run.available(0, "a", 7, 9)
            assertFalse(run.tick())
            assertFalse(run.tick())
            val expected = if (failure == "frame") listOf("start 2 a 7 9", "frame", "stop") else listOf(failure)
            assertEquals(expected, calls)
        }
    }

    @Test
    fun failedWindowOperationStopsWithoutAnotherFrame() {
        for (failure in listOf("add b 2 3", "replace c 3 4")) {
            calls.clear()
            failAt = failure
            val run = runFor("gles-surfaces")
            run.available(0, "a", 1, 2)
            run.available(1, "b", 2, 3)
            run.available(2, "c", 3, 4)
            repeat(8) { run.tick() }
            assertEquals(listOf(failure, "stop"), calls.takeLast(2))
            assertEquals(1, calls.count { it == "stop" })
        }
    }
}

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

class ClearProbeReplacementTest {
    @Test
    fun replacementIsReachableEvenOnRenderersWithoutConcurrentSwapchains() {
        for (backend in listOf("vulkan", "gles")) {
            val action = checkNotNull(ClearProbeAction.parse("$backend-replace", true, true))
            val calls = mutableListOf<String>()
            val driver = object : ClearProbeDriver<String> {
                override fun start(backend: Int, surface: String, width: Int, height: Int): Int {
                    calls += "start $surface"
                    return 0
                }

                override fun replace(surface: String, width: Int, height: Int): Int {
                    calls += "replace $surface"
                    return 0
                }

                override fun frame(): Int {
                    calls += "frame"
                    return 0
                }

                override fun stop() { calls += "stop" }
                override fun add(surface: String, width: Int, height: Int) = error("No concurrent swapchains")
                override fun loss() = error("Unexpected injection")
            }
            val run = ClearProbeRun(action, driver, framesPerPhase = 1)
            run.available(0, "primary", 100, 200)
            run.available(1, "other", 120, 210)
            repeat(3) { run.tick() }
            assertEquals(listOf("start primary", "frame", "replace other", "frame", "stop"), calls)
        }
    }
}

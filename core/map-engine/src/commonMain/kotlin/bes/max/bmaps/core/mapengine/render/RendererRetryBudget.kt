/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.render

import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Limits automatic restarts after closely spaced surface failures. Owned by one screen. */
class RendererRetryBudget(private val clock: TimeSource = TimeSource.Monotonic) {
    private var last: TimeMark? = null
    private var attempts = 0

    fun reset() {
        last = null
        attempts = 0
    }

    fun tryRestart(): Boolean {
        if (last?.hasPassedNow() == true) reset()
        if (attempts >= 2) return false
        attempts++
        last = clock.markNow() + 30.seconds
        return true
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.render.RendererRetryBudget
import kotlin.test.*
import kotlin.time.TestTimeSource
import kotlin.time.Duration.Companion.seconds

class RendererRetryBudgetTest {
    @Test fun rapidRestartsStopButIsolatedFailuresRecover() {
        val time = TestTimeSource()
        val budget = RendererRetryBudget(time)
        assertTrue(budget.tryRestart())
        assertTrue(budget.tryRestart())
        assertFalse(budget.tryRestart())
        time += 30.seconds
        assertTrue(budget.tryRestart())
        assertTrue(budget.tryRestart())
        assertFalse(budget.tryRestart())
        budget.reset()
        assertTrue(budget.tryRestart())
    }
}

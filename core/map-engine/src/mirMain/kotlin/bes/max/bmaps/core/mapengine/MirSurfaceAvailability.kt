/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal sealed interface MirSurfaceStart<out T> {
    data class Started<T>(val owner: T) : MirSurfaceStart<T>
    data class Busy(val waitForOwner: Boolean) : MirSurfaceStart<Nothing>
    data object Failed : MirSurfaceStart<Nothing>
}

/** The UI thread owns both surface lifecycle callbacks and native start/stop. */
internal class MirSurfaceAvailability {
    private val stops = MutableStateFlow(0L)

    fun notifyStopAttempt() {
        stops.value++
    }

    fun retry(scope: CoroutineScope, busy: MirSurfaceStart.Busy, action: () -> Unit): Job {
        val observed = stops.value
        return scope.launch {
            // External native owners cannot notify this host. A pending stop also needs another attempt.
            if (busy.waitForOwner) stops.first { it != observed } else delay(250)
            action()
        }
    }
}

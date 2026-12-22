/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.render

import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame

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

internal enum class MirSurfaceUpdate { Render, Clear, Ignore }

internal class MirSurfaceSession {
    private class Failure(val session: Long, var pending: Boolean = true)

    private var foreignRetries = 0

    // Known owners signal teardown. Only foreign owners require polling at 250 ms intervals.
    fun allowRetry(busy: MirSurfaceStart.Busy): Boolean {
        if (busy.waitForOwner) return true
        if (foreignRetries >= 8) return false
        foreignRetries++
        return true
    }

    fun acquired() { foreignRetries = 0 }

    private var current: Long? = null
    private var failure: Failure? = null
    val canRender: Boolean get() = current != null && current != failure?.session

    fun update(
        session: Long?, frame: MirGraphicsFrame?, pending: MirGraphicsFrame?, submitted: MirGraphicsFrame?,
    ): MirSurfaceUpdate {
        if (session != null && current == session && frame != null && frame === pending && frame === submitted) {
            return MirSurfaceUpdate.Ignore
        }
        return update(if (frame == null) null else session)
    }

    fun update(session: Long?): MirSurfaceUpdate {
        val previous = current
        if (previous != session) foreignRetries = 0
        current = session
        if (session == null) {
            cancelFailureReport()
            return if (previous == null) MirSurfaceUpdate.Ignore else MirSurfaceUpdate.Clear
        }
        if (session == failure?.session) return MirSurfaceUpdate.Ignore
        failure = null
        return MirSurfaceUpdate.Render
    }

    fun fail(unavailable: () -> Unit): (() -> Unit)? {
        val session = current ?: return null
        if (failure != null) return null
        val failed = Failure(session)
        failure = failed
        return {
            if (failure === failed && failed.pending) {
                failed.pending = false
                unavailable()
            }
        }
    }

    fun cancelFailureReport() {
        failure?.pending = false
    }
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

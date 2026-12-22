/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.graphics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal class FrameSubmission {
    class Accepted(
        val identity: Any,
        val staged: MirGraphicsFrame?,
        val projection: MapGraphicsHandle?,
        val token: Any = Any(),
    )

    private val current = MutableStateFlow<Accepted?>(null)
    private val handles = MutableStateFlow<MapGraphicsHandle?>(null)
    val projection = handles.asStateFlow()

    // A concurrent replacement must win even if an old surface finishes detaching last.
    private fun publishProjection() {
        do {
            val record = current.value
            handles.value = record?.projection
        } while (record !== current.value)
    }

    fun accepted(frame: MirGraphicsFrame) = current.value?.takeIf { it.identity === frame.identity }

    fun wasSubmitted(frame: MirGraphicsFrame) = accepted(frame) != null

    fun confirm(source: MirGraphicsFrame, staged: MirGraphicsFrame, handle: MapGraphicsHandle?, inspect: Boolean): Any {
        val record = Accepted(source.identity, staged.takeIf { inspect }, handle)
        current.value = record
        publishProjection()
        return record.token
    }

    fun detach(token: Any): Boolean {
        while (true) {
            val record = current.value ?: return false
            if (record.token !== token) return false
            if (current.compareAndSet(record, null)) break
        }
        publishProjection()
        return true
    }

    fun stopInspection() {
        current.update { record -> record?.let { Accepted(it.identity, null, it.projection, it.token) } }
        publishProjection()
    }

    fun clear() {
        current.value = null
        publishProjection()
    }
}

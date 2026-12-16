/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

@Immutable
data class MarkerHandoffFrame(val generation: Long, val revision: Long, val confirmed: Boolean)

enum class MarkerHandoffOwner { Gpu, Panel }

// Identity distinguishes repeated visits to the same ID, including interrupted placement.
@Immutable
class MarkerHandoffTarget internal constructor(val id: Long, val settled: Boolean)

@Immutable
class MarkerHandoffSelection internal constructor(
    val target: MarkerHandoffTarget,
    val owner: MarkerHandoffOwner,
    internal val ownership: Any = Any(),
) {
    val showGpuPreview get() = owner == MarkerHandoffOwner.Gpu
    val showPanel get() = owner == MarkerHandoffOwner.Panel
}

/**
 * Use one instance per surface generation on the UI thread. Feed picks and motion
 * samples from the same SymbolHistory policy. Confirmation concerns only the GPU
 * frame. Panel placement gives no evidence about physical presentation.
 */
@Stable
class MarkerHandoffState(
    private val generation: Long,
    private val allowApproximate: Boolean = false,
) {
    var selection by mutableStateOf<MarkerHandoffSelection?>(null)
        private set
    var frame by mutableStateOf<MarkerHandoffFrame?>(null)
        private set
    private var invalidThrough = 0L
    private var detached = false

    /** Supply a still-existing ID from a GPU hit. A panel already owns its ID. */
    fun select(id: Long, frame: MarkerHandoffFrame, settled: Boolean): Boolean {
        val current = selection
        if (current?.target?.id == id && current.showPanel) return false
        return applyFrame(id, frame, settled)
    }

    fun sample(id: Long, frame: MarkerHandoffFrame, settled: Boolean): Boolean {
        if (selection?.target?.id != id) return false
        return applyFrame(id, frame, settled)
    }

    private fun applyFrame(id: Long, next: MarkerHandoffFrame, settled: Boolean): Boolean {
        if (detached || next.generation != generation || next.revision <= invalidThrough) return false
        if (!next.confirmed && !allowApproximate) return false
        val last = frame
        if (last != null && next.revision < last.revision) return false
        if (last?.revision == next.revision && last.confirmed && !next.confirmed) return false

        val target = selection?.target
        if (target?.id == id && last?.revision == next.revision && target.settled != settled) return false
        frame = next
        if (target?.id != id || target.settled != settled) {
            val sameOwner = selection?.takeIf { it.target.id == id && it.showGpuPreview }
            selection = MarkerHandoffSelection(
                MarkerHandoffTarget(id, settled), MarkerHandoffOwner.Gpu, sameOwner?.ownership ?: Any(),
            )
        }
        return true
    }

    internal fun panelPlaced(target: MarkerHandoffTarget, ready: Boolean) {
        val current = selection ?: return
        if (current.target !== target || !target.settled || current.showPanel == ready) return
        val owner = if (ready) MarkerHandoffOwner.Panel else MarkerHandoffOwner.Gpu
        selection = MarkerHandoffSelection(target, owner)
    }

    /** Dispatch a completed gesture against the selection captured at press time. */
    fun activate(
        pressed: MarkerHandoffSelection,
        source: MarkerHandoffOwner,
        action: (Long) -> Unit,
    ): Boolean {
        if (pressed.ownership !== selection?.ownership || pressed.owner != source) return false
        action(pressed.target.id)
        return true
    }

    fun remove(id: Long) {
        if (selection?.target?.id == id) selection = null
    }

    /** Call on lost or evicted evidence. A known dropped frame preserves the prior display. */
    fun invalidateThrough(revision: Long) {
        invalidThrough = maxOf(invalidThrough, revision)
        if ((frame?.revision ?: return) <= invalidThrough) {
            selection = null
            frame = null
        }
    }

    fun detach() {
        detached = true
        frame = null
        selection = null
    }
}

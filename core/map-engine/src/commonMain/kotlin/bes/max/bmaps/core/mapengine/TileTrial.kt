/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.mir.tiles.TileWorkBudget
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class TileTrial(val cpu: Int, val outer: Int) {
    Standard(2, 4),
    Cpu2Outer4(2, 4), Cpu4Outer4(4, 4), Cpu8Outer4(8, 4),
    Cpu2Outer8(2, 8), Cpu4Outer8(4, 8), Cpu8Outer8(8, 8),
    Adaptive(4, 4), Feedback(8, 8);

    val effective get() = minOf(cpu, outer)
}

internal expect fun activeTileProcessors(): Int

internal fun trialCeiling(processors: Int) = processors.coerceIn(2, 5) - 1

internal class PreparationPool {
    private val lock = Mutex()
    private val owner = MutableStateFlow<Any?>(null)
    private val capacity = TileWorkBudget(1, 8)
    private var initialized = false

    val active get() = owner.value != null

    fun owns(token: Any) = owner.value === token

    suspend fun select(token: Any, trial: TileTrial, painters: Int = trial.effective): Boolean = lock.withLock {
        require(painters in 1..trial.effective)
        if (owner.value != null && !owns(token)) return@withLock trial == TileTrial.Standard
        withContext(NonCancellable) {
            capacity.resize(1, painters)
            initialized = true
            owner.value = token.takeUnless { trial == TileTrial.Standard }
        }
        true
    }

    suspend fun client(): TileWorkBudget.Client = lock.withLock {
        if (!initialized) {
            capacity.resize(1, 2)
            initialized = true
        }
        capacity.client()
    }
}

internal class TileTrialControls {
    var probe: () -> DeviceLoad = { DeviceLoad() }
    val requested = MutableStateFlow(TileTrial.Adaptive)
    val applied = MutableStateFlow(TileTrial.Standard)
    val painters = MutableStateFlow(2)
    val busy = MutableStateFlow(false)
}

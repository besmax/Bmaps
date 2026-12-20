/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

internal enum class CapacityEvent(val code: Int) { Demand(0), FirstUseful(1), Window(2) }

/** Confined to a single budget owner. Discard the instance when the epoch retires. */
internal class TileCapacity(private val epoch: Long) {
    private val state = IntArray(5)

    fun update(
        generation: Long,
        limit: Int,
        demand: Int,
        event: CapacityEvent = CapacityEvent.Demand,
        saturated: Boolean = false,
        benefit: Boolean = false,
        pressure: Boolean = false,
    ): Int? {
        if (generation != epoch) return null
        require(limit >= 0 && demand >= 0)
        val flags = (if (saturated) 1 else 0) or (if (benefit) 2 else 0) or (if (pressure) 4 else 0)
        val target = tileCapacity(state, limit, demand, event.code, flags)
        check(target in 0..minOf(limit, demand))
        return target
    }
}

internal expect fun tileCapacity(state: IntArray, limit: Int, demand: Int, event: Int, flags: Int): Int

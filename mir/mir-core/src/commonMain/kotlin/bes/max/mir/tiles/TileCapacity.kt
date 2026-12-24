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
        check(bes.max.mir.mirNativeAvailable()) { "Native Mir capacity planner unavailable" }
        val target = tileCapacity(state, limit, demand, event.code, flags)
        check(target in 0..minOf(limit, demand))
        return target
    }
}

internal expect fun tileCapacity(state: IntArray, limit: Int, demand: Int, event: Int, flags: Int): Int

/**
 * Experimental startup policy for one serialized preparation pool.
 * The caller owns resource checks, actual scheduling and cancellation.
 * Use one instance per load episode or report zero demand between episodes.
 *
 * @param maximum Positive host ceiling for simultaneous preparations.
 */
class TilePreparationRamp(private val maximum: Int) {
    private val policy = TileCapacity(0)
    private var covered = false
    private var lastDemand = -1
    private var target = 0

    init { require(maximum > 0) }

    /**
     * Return a target for new grants, or zero to stop dispatch while idle.
     * Decreases never imply cancellation. Requires the native Mir runtime.
     *
     * @param demand Nonnegative number of active and runnable preparations.
     * @param useful Whether this event delivered a useful result for current demand.
     */
    fun update(demand: Int, useful: Boolean = false): Int {
        require(demand >= 0)
        val first = useful && !covered && demand > 0
        val bounded = minOf(maximum, demand)
        if (first || bounded != lastDemand) {
            val event = if (first) CapacityEvent.FirstUseful else CapacityEvent.Demand
            target = checkNotNull(policy.update(0, maximum, bounded, event))
            lastDemand = bounded
            covered = demand > 0 && (covered || first)
        }
        return target
    }

    /**
     * Report resource changes or a completed active interval on the same serialized owner.
     * [limit] is a hard ceiling in 0..maximum. [demand] counts active and runnable work.
     * Set [window] only once per interval. [saturated] means work waited throughout it.
     * Set [benefit] only for measured improvement with healthy pacing. [pressure] preempts growth.
     * Zero pauses dispatch. Apply nonzero limits before granting more work.
     */
    fun feedback(demand: Int, limit: Int, window: Boolean = false, saturated: Boolean = false,
                 benefit: Boolean = false, pressure: Boolean = false): Int {
        require(limit in 0..maximum && demand >= 0)
        val event = if (window) CapacityEvent.Window else CapacityEvent.Demand
        target = checkNotNull(policy.update(0, limit, demand, event, saturated, benefit, pressure))
        if (target == 0) covered = false
        lastDemand = -1
        return target
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * Displayed pose of a member or group during a transition.
 * @property point Center in absolute screen pixels.
 * @property scale Nonnegative size multiplier. Zero collapses the target.
 * @property opacity Fractional opacity from zero (invisible) to one.
 */
data class ClusterPose(val point: ClusterPoint, val scale: Double = 1.0, val opacity: Double = 1.0) {
    init {
        require(scale.isFinite() && scale >= 0.0)
        require(opacity in 0.0..1.0)
    }
}

/**
 * Single-owner, caller-clocked animation for the displayed subset of a catalog.
 * Use stable keys for objects and groups, or (object, detail) pairs for artwork changes.
 * Keep real coordinates and callbacks in the caller’s model. Departing keys are visual only.
 * @param K Stable identity reused between target frames.
 * @param durationMillis Nonnegative transition length in milliseconds. Zero applies destinations immediately.
 */
class ClusterTransition<K : Any>(private val durationMillis: Long = 240L) {
    init { require(durationMillis >= 0) }

    private var time = Long.MIN_VALUE
    private var frame = emptyMap<K, ClusterPose>()
    private var motions = mutableMapOf<K, Motion>()

    /** Request another tick only while this is true. */
    val isRunning: Boolean get() = motions.isNotEmpty()

    /**
     * Sets the displayed destinations in [targets] at [nowMillis] on the caller’s clock. New keys
     * appear immediately unless [origins] supplies their collapsed parent centers. Removed keys
     * shrink into [exits] or fade in place. Set [animateExits] to false to drop them immediately.
     * Reappearing keys reverse from their sampled poses. Unchanged destinations retain their deadlines.
     * [reducedMotion] applies all targets immediately and drops departing keys.
     */
    fun retarget(
        targets: Map<K, ClusterPose>,
        nowMillis: Long,
        origins: Map<K, ClusterPoint> = emptyMap(),
        exits: Map<K, ClusterPoint> = emptyMap(),
        reducedMotion: Boolean = false,
        animateExits: Boolean = true,
    ) {
        if (reducedMotion || durationMillis == 0L || nowMillis == Long.MAX_VALUE || time == Long.MAX_VALUE) {
            time = maxOf(time, nowMillis)
            motions.clear()
            frame = buildMap(targets.size) { putAll(targets) }
            return
        }

        val displayed = sample(nowMillis)
        val deadline = if (time > Long.MAX_VALUE - durationMillis) Long.MAX_VALUE else time + durationMillis
        val next = mutableMapOf<K, Motion>()
        frame = buildMap(targets.size) {
            for ((key, target) in targets) {
                val start = displayed[key] ?: origins[key]?.let { ClusterPose(it, 0.0, 0.0) } ?: target
                put(key, start)
                if (start != target) {
                    val active = motions[key]
                    next[key] = if (active != null && !active.departing && active.end == target) active
                    else Motion(start, target, time, deadline, departing = false)
                }
            }
            if (!animateExits) return@buildMap
            for ((key, start) in displayed) {
                if (key in targets || start.opacity == 0.0 || start.scale == 0.0) continue
                val active = motions[key]?.takeIf { it.departing }
                val end = ClusterPose(exits[key] ?: active?.end?.point ?: start.point, 0.0, 0.0)
                next[key] = if (active != null && active.end == end) active
                else Motion(start, end, time, active?.deadline ?: deadline, departing = true)
                put(key, start)
            }
        }
        motions = next
    }

    /**
     * Returns displayed poses at [nowMillis], including departing keys until their animation ends.
     * An earlier timestamp returns the last displayed frame without rewinding the clock.
     */
    fun sample(nowMillis: Long): Map<K, ClusterPose> {
        if (nowMillis <= time) return frame
        time = nowMillis
        if (!isRunning) return frame
        val previous = frame
        frame = buildMap(previous.size) {
            for ((key, pose) in previous) {
                val motion = motions[key]
                when {
                    motion == null -> put(key, pose)
                    time < motion.deadline -> put(key, motion.at(time))
                    else -> {
                        motions.remove(key)
                        if (!motion.departing) put(key, motion.end)
                    }
                }
            }
        }
        return frame
    }

    private class Motion(
        val start: ClusterPose,
        val end: ClusterPose,
        val since: Long,
        val deadline: Long,
        val departing: Boolean,
    ) {
        fun at(now: Long): ClusterPose {
            // Both differences are bounded by the duration, even for a signed clock origin.
            val t = (now - since).toDouble() / (deadline - since)
            val fraction = t * t * (3.0 - 2.0 * t)
            fun mix(a: Double, b: Double): Double = when {
                a == b -> a
                (a < 0.0) != (b < 0.0) -> a * (1.0 - fraction) + b * fraction
                else -> a + (b - a) * fraction
            }
            return ClusterPose(
                ClusterPoint(mix(start.point.x, end.point.x), mix(start.point.y, end.point.y)),
                mix(start.scale, end.scale),
                mix(start.opacity, end.opacity),
            )
        }
    }
}

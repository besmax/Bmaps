/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * Experimental one-dimensional release motion in density-independent screen units.
 * Sample from the same time origin on each frame and apply differences along the
 * release direction. The host owns velocity tracking, interruption and bounds.
 *
 * @param speedDpPerSecond Finite nonnegative magnitude of the release velocity in dp/s.
 */
class FlingTrajectory(speedDpPerSecond: Double) {
    init {
        require(speedDpPerSecond.isFinite() && speedDpPerSecond >= 0.0)
    }

    /** Seconds from release to rest, bounded to two seconds for fast throws. */
    val durationSeconds: Double = (speedDpPerSecond * 0.0009375).coerceAtMost(2.0)

    // Integrating v(t) = v0 * (1 - t/T)^4 gives a total displacement of v0 * T / 5.
    private val distanceDp = speedDpPerSecond * (durationSeconds / 5.0)

    /** Cumulative travel in dp at finite, nonnegative [elapsedSeconds], constant after rest. */
    fun distanceAt(elapsedSeconds: Double): Double {
        require(elapsedSeconds.isFinite() && elapsedSeconds >= 0.0)
        if (elapsedSeconds >= durationSeconds) return distanceDp
        val remaining = 1.0 - elapsedSeconds / durationSeconds
        val square = remaining * remaining
        return distanceDp * (1.0 - square * square * remaining)
    }
}

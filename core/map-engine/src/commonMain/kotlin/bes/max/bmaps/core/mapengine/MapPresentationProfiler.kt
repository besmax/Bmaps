/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.time.TimeSource

enum class MapPresentationSource {
    AndroidSurfaceFlinger,
    MetalDrawable,
    MirSubmission,
    ComposeDrawEstimate,
}

/** Duration statistics over the retained samples, with nearest-rank percentiles. */
data class MapPresentationTiming(
    val source: MapPresentationSource,
    val sampleCount: Int,
    val p95Millis: Double,
    val p99Millis: Double,
    val maxMillis: Double,
    val missedDeadlinePercent: Double?,
)

data class MapPresentationProfile(
    val refreshRateHz: Double?,
    val actualPresentation: MapPresentationTiming?,
    val submission: MapPresentationTiming?,
    val composeEstimate: MapPresentationTiming?,
    val inputToPresentation: MapPresentationTiming?,
)

private const val PROFILE_WINDOW_SIZE = 16_384
private const val PROFILE_NANOS_PER_SECOND = 1_000_000_000.0
private const val PROFILE_NANOS_PER_MILLI = 1_000_000.0
private val SURFACE_FLINGER_COLUMNS = Regex("\\s+")

/** One pane's capture. Use the renderer and capture methods on the UI thread. */
class MapPresentationCapture internal constructor(
    private val refreshRateHz: Double?,
    capacity: Int = PROFILE_WINDOW_SIZE,
) {
    init {
        require(refreshRateHz == null || refreshRateHz.isFinite() && refreshRateHz > 0.0)
    }

    private val epoch = TimeSource.Monotonic.markNow()
    private val presented = Intervals(capacity)
    private val submissions = Intervals(capacity)
    private val draws = Intervals(capacity)
    private val latency = Samples(capacity)
    private var actualSource: MapPresentationSource? = null
    private var lastCorrelatedInput = 0L
    private var lastDumpedPresentation = 0L
    private var lastDumpRefreshPeriod: Long? = null
    private var dumpCadenceChanged = false
    private var dumpCoverageIncomplete = false
    private var active = true

    /**
     * Adds verified display evidence for this pane. Pass [inputNanos] only when the trace
     * correlates that input with its first shown frame and both timestamps share a clock.
     */
    fun recordAndroidSurfaceFlingerPresentation(presentedNanos: Long, inputNanos: Long? = null): Boolean =
        recordActual(MapPresentationSource.AndroidSurfaceFlinger, presentedNanos, inputNanos)

    /**
     * Imports one layer's SurfaceFlinger latency dump and returns the number of new actual
     * timestamps. Supply evidence for this pane and capture period. Consecutive dumps need
     * overlap for complete deadline statistics.
     */
    fun recordAndroidSurfaceFlingerLatency(dump: String): Int {
        if (!active || (actualSource != null && actualSource != MapPresentationSource.AndroidSurfaceFlinger)) return 0
        val lines = dump.lineSequence().map(String::trim).filter(String::isNotEmpty).iterator()
        if (!lines.hasNext()) return 0
        val period = lines.next().toLongOrNull()?.takeIf { it > 0L } ?: return 0
        val previousDumpEnd = lastDumpedPresentation
        var overlaps = previousDumpEnd == 0L
        var count = 0
        for (line in lines) {
            val columns = line.split(SURFACE_FLINGER_COLUMNS, limit = 4)
            if (columns.size != 3 || columns[0].toLongOrNull() == null || columns[2].toLongOrNull() == null) continue
            val actual = columns[1].toLongOrNull() ?: continue
            if (actual == previousDumpEnd) overlaps = true
            if (actual <= presented.latest || actual == Long.MAX_VALUE) continue
            if (count == 0) {
                val changed = lastDumpRefreshPeriod?.let { it != period } == true
                if (!overlaps || changed) breakActualSeries()
                dumpCoverageIncomplete = dumpCoverageIncomplete || !overlaps
                dumpCadenceChanged = dumpCadenceChanged || changed
                lastDumpRefreshPeriod = period
            }
            if (recordAndroidSurfaceFlingerPresentation(actual)) {
                count++
                lastDumpedPresentation = actual
            }
        }
        return count
    }

    internal fun recordActual(source: MapPresentationSource, presentedNanos: Long, inputNanos: Long? = null): Boolean {
        if (!active || (source != MapPresentationSource.AndroidSurfaceFlinger &&
                source != MapPresentationSource.MetalDrawable) ||
            (actualSource != null && actualSource != source) || !presented.record(presentedNanos)
        ) return false
        actualSource = source
        if (inputNanos != null && inputNanos > lastCorrelatedInput && inputNanos <= presentedNanos) {
            latency.add(presentedNanos - inputNanos)
            lastCorrelatedInput = inputNanos
        }
        return true
    }

    internal fun recordSubmission(nanos: Long = epoch.elapsedNow().inWholeNanoseconds) {
        if (active) submissions.record(nanos)
    }

    internal fun recordComposeDraw(nanos: Long = epoch.elapsedNow().inWholeNanoseconds) {
        if (active) draws.record(nanos)
    }

    internal fun breakSubmissionSeries() { submissions.breakSeries() }
    internal fun breakComposeSeries() { draws.breakSeries() }
    internal fun breakActualSeries() { presented.breakSeries() }
    internal fun stop() { active = false }

    internal fun snapshot(): MapPresentationProfile {
        val source = actualSource
        val refreshPeriod = lastDumpRefreshPeriod?.toDouble()
            ?: refreshRateHz?.let { (PROFILE_NANOS_PER_SECOND / it).takeIf(Double::isFinite) }
        val deadlinePeriod = refreshPeriod.takeUnless { dumpCadenceChanged || dumpCoverageIncomplete }
        return MapPresentationProfile(
            refreshRateHz = if (dumpCadenceChanged) null else lastDumpRefreshPeriod?.let { PROFILE_NANOS_PER_SECOND / it }
                ?: refreshRateHz,
            actualPresentation = source?.let { presented.samples.timing(it, deadlinePeriod) },
            submission = submissions.samples.timing(MapPresentationSource.MirSubmission),
            composeEstimate = draws.samples.timing(MapPresentationSource.ComposeDrawEstimate),
            inputToPresentation = source?.let { latency.timing(it) },
        )
    }

    private class Intervals(capacity: Int) {
        val samples = Samples(capacity)
        var latest = 0L
            private set
        private var continuous = false

        fun record(nanos: Long): Boolean {
            if (nanos <= latest || nanos == Long.MAX_VALUE) return false
            if (continuous) samples.add(nanos - latest)
            latest = nanos
            continuous = true
            return true
        }

        fun breakSeries() { continuous = false }
    }

    private class Samples(private val capacity: Int) {
        private var data: LongArray? = null
        private var next = 0
        private var size = 0

        fun add(nanos: Long) {
            val buffer = data ?: LongArray(capacity).also { data = it }
            buffer[next] = nanos
            next = (next + 1) % capacity
            if (size < capacity) size++
        }

        fun timing(source: MapPresentationSource, refreshPeriod: Double? = null): MapPresentationTiming? {
            val sorted = data?.copyOf(size) ?: return null
            sorted.sort()
            val missedPercent = refreshPeriod?.let { period ->
                // Estimate elapsed display slots at the configured refresh rate. A half-period
                // tolerance keeps normal timestamp variation within the same refresh slot.
                val slots = sorted.sumOf { floor(it / period + 0.5).coerceAtLeast(1.0) }
                (slots - size) / slots * 100.0
            }
            return MapPresentationTiming(
                source = source,
                sampleCount = size,
                p95Millis = sorted[ceil(size * 0.95).toInt() - 1] / PROFILE_NANOS_PER_MILLI,
                p99Millis = sorted[ceil(size * 0.99).toInt() - 1] / PROFILE_NANOS_PER_MILLI,
                maxMillis = sorted.last() / PROFILE_NANOS_PER_MILLI,
                missedDeadlinePercent = missedPercent,
            )
        }
    }
}

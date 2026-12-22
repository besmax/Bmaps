/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.diagnostics

import bes.max.bmaps.core.mapengine.tiles.TileMetrics
import bes.max.bmaps.core.mapengine.tiles.TileProfile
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

data class MapUploadProfile(
    val count: Long = 0,
    val rgbaBytes: Long = 0,
    val cpuNanos: Long = 0,
    val submissions: Long = 0,
    val deferred: Long = 0,
)

internal inline fun MapPresentationCapture?.measureUpload(bytes: Int, upload: () -> Boolean): Boolean {
    if (this == null) return upload()
    val start = TimeSource.Monotonic.markNow()
    val ok = upload()
    if (ok) recordUpload(bytes, start.elapsedNow().inWholeNanoseconds)
    return ok
}

data class MapPresentationProfile(
    val refreshRateHz: Double?,
    val actualPresentation: MapPresentationTiming?,
    val submission: MapPresentationTiming?,
    val composeEstimate: MapPresentationTiming?,
    val inputToPresentation: MapPresentationTiming?,
    val tiles: TileProfile = TileProfile(),
    val uploads: MapUploadProfile = MapUploadProfile(),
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

    internal val tileMetrics = TileMetrics()
    private val epoch = TimeSource.Monotonic.markNow()
    private val presented = Intervals(capacity)
    private val submissions = Intervals(capacity)
    private var uploadCount = 0L
    private var uploadBytes = 0L
    private var uploadCpuNanos = 0L
    internal data class Pacing(val count: Int = 0, val slow: Int = 0, val pending: Boolean = false)
    @kotlin.concurrent.Volatile
    internal var pacing = Pacing()
        private set
    private var previousSubmission: Long? = null
    private var submitted = 0L
    private var deferred = 0L
    private val draws = Intervals(capacity)
    private val latency = Samples(capacity)
    private var actualSource: MapPresentationSource? = null
    private var lastCorrelatedInput = 0L
    private var androidActiveEndNanos = -1L
    private var lastDumpedPresentation = 0L
    private var lastDumpRefreshPeriod: Long? = null
    private var dumpCadenceChanged = false
    private var dumpCoverageIncomplete = false
    private var active = true

    /**
     * Adds verified display evidence inside the inclusive active interval. The interval, frame,
     * and optional matched input use the same monotonic clock. Use one interval per gesture run.
     */
    fun recordAndroidSurfaceFlingerPresentation(
        presentedNanos: Long,
        activeStartNanos: Long,
        activeEndNanos: Long,
        inputNanos: Long? = null,
    ): Boolean {
        val window = androidActiveWindow(activeStartNanos, activeEndNanos)
        if (!canRecordAndroid || presentedNanos !in window || presentedNanos <= presented.latest) return false
        extendAndroidActivity(window)
        val matchedInput = inputNanos?.takeIf { it in window }
        return recordActual(MapPresentationSource.AndroidSurfaceFlinger, presentedNanos, matchedInput)
    }

    /**
     * Imports new display timestamps from this pane's layer within the inclusive monotonic
     * bounds of one gesture run. Call separately for disjoint runs. Consecutive dumps within
     * the same run need overlapping timestamps for complete deadline statistics.
     */
    fun recordAndroidSurfaceFlingerLatency(dump: String, activeStartNanos: Long, activeEndNanos: Long): Int {
        val window = androidActiveWindow(activeStartNanos, activeEndNanos)
        if (!canRecordAndroid) return 0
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
            if (actual !in window || actual <= presented.latest) continue
            if (count == 0) {
                val newRun = extendAndroidActivity(window)
                val missingOverlap = !newRun && !overlaps
                val changed = lastDumpRefreshPeriod?.let { it != period } == true
                if (missingOverlap || changed) breakActualSeries()
                dumpCoverageIncomplete = dumpCoverageIncomplete || missingOverlap
                dumpCadenceChanged = dumpCadenceChanged || changed
                lastDumpRefreshPeriod = period
            }
            if (recordActual(MapPresentationSource.AndroidSurfaceFlinger, actual)) {
                count++
                lastDumpedPresentation = actual
            }
        }
        return count
    }

    private val canRecordAndroid: Boolean
        get() = active && (actualSource == null || actualSource == MapPresentationSource.AndroidSurfaceFlinger)

    private fun androidActiveWindow(start: Long, end: Long): LongRange {
        require(start >= 0L && start <= end && end < Long.MAX_VALUE)
        return start..end
    }

    private fun extendAndroidActivity(window: LongRange): Boolean {
        val newRun = window.first > androidActiveEndNanos
        if (newRun) {
            breakActualSeries()
            lastDumpedPresentation = 0L
        }
        androidActiveEndNanos = maxOf(androidActiveEndNanos, window.last)
        return newRun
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

    internal fun recordUpload(bytes: Int, nanos: Long) {
        if (!active) return
        uploadCount++
        uploadBytes += bytes
        uploadCpuNanos += nanos
    }

    internal fun recordSubmission(nanos: Long = epoch.elapsedNow().inWholeNanoseconds, more: Boolean = false) {
        if (!active || !submissions.record(nanos)) return
        val gap = previousSubmission?.let { nanos - it }
        val slow = gap != null && gap > 1_500_000_000.0 / (refreshRateHz ?: 60.0)
        pacing = Pacing(pacing.count + if (gap != null) 1 else 0, pacing.slow + if (slow) 1 else 0, more)
        previousSubmission = nanos
        submitted++
        if (more) deferred++
    }

    internal fun recordComposeDraw(nanos: Long = epoch.elapsedNow().inWholeNanoseconds) {
        if (active) draws.record(nanos)
    }

    internal fun breakSubmissionSeries() { pacing = pacing.copy(pending = false); previousSubmission = null; submissions.breakSeries() }
    internal fun breakComposeSeries() { draws.breakSeries() }
    internal fun breakActualSeries() { presented.breakSeries() }
    internal fun stop() {
        active = false
        tileMetrics.stop()
    }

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
            tiles = tileMetrics.snapshot(),
            uploads = MapUploadProfile(uploadCount, uploadBytes, uploadCpuNanos, submitted, deferred),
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

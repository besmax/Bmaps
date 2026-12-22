/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.integration.MapRenderer

import bes.max.bmaps.core.mapengine.diagnostics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.diagnostics.MapPresentationSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MapPresentationProfilerTest {
    @Test fun activeStallsCountEvenAfterBufferWrapAndIdleBreaksTheSeries() {
        val capture = MapPresentationCapture(60.0, capacity = 2)
        repeat(5) { capture.recordSubmission(1L + it * 16_000_000L) }
        capture.recordSubmission(400_000_000L, more = true)
        assertEquals(5, capture.pacing.count)
        assertEquals(1, capture.pacing.slow)
        capture.breakSubmissionSeries()
        capture.recordSubmission(1_000_000_000L)
        assertEquals(5, capture.pacing.count)
        assertEquals(false, capture.pacing.pending)
    }

    @Test
    fun successfulUploadsAndDeferredRefinementAreNotDisplayEvidence() {
        val capture = MapPresentationCapture(null)
        capture.recordUpload(1024, 17)
        capture.recordUpload(512, 3)
        capture.recordSubmission(10_000_000, more = true)
        capture.breakSubmissionSeries()
        capture.recordSubmission(90_000_000, more = false)
        capture.stop()
        capture.recordUpload(256, 1)
        capture.recordSubmission(100_000_000, more = true)
        val profile = capture.snapshot()
        assertEquals(2L, profile.uploads.count)
        assertEquals(1536L, profile.uploads.rgbaBytes)
        assertEquals(20L, profile.uploads.cpuNanos)
        assertEquals(2L, profile.uploads.submissions)
        assertEquals(1L, profile.uploads.deferred)
        assertNull(profile.actualPresentation)
        assertNull(profile.inputToPresentation)
        assertNull(profile.submission)
    }

    @Test
    fun paneAndCaptureLifetimesKeepMeasurementsIndependent() {
        val left = MapRenderer()
        val right = MapRenderer()
        assertNull(left.presentationProfile())
        val leftCapture = left.startPresentationProfiling(60.0)
        val rightCapture = right.startPresentationProfiling(120.0)
        assertNull(left.presentationProfile()?.actualPresentation)
        leftCapture.recordSubmission(10_000_000)
        leftCapture.recordSubmission(20_000_000)
        rightCapture.recordComposeDraw(12_000_000)
        rightCapture.recordComposeDraw(24_000_000)

        assertEquals(10.0, left.stopPresentationProfiling()?.submission?.p95Millis)
        assertEquals(12.0, right.presentationProfile()?.composeEstimate?.p95Millis)
        assertNull(left.presentationProfile()?.composeEstimate)
        assertNull(right.presentationProfile()?.submission)
        leftCapture.recordSubmission(80_000_000)
        assertEquals(1, left.presentationProfile()?.submission?.sampleCount)
        left.startPresentationProfiling(null)
        leftCapture.recordSubmission(90_000_000)
        assertNull(left.presentationProfile()?.submission)
    }

    @Test
    fun nearestRankAndMissedRefreshSlotsUseOnlyActualTimings() {
        val capture = MapRenderer().startPresentationProfiling(100.0)
        var timestamp = 1_000_000_000L
        capture.recordActual(MapPresentationSource.AndroidSurfaceFlinger, timestamp)
        repeat(95) {
            timestamp += 10_000_000
            capture.recordActual(MapPresentationSource.AndroidSurfaceFlinger, timestamp)
        }
        repeat(4) {
            timestamp += 20_000_000
            capture.recordActual(MapPresentationSource.AndroidSurfaceFlinger, timestamp)
        }
        capture.recordActual(MapPresentationSource.AndroidSurfaceFlinger, timestamp + 40_000_000)
        capture.recordSubmission(1_000_000_000)
        capture.recordSubmission(1_040_000_000)

        val snapshot = capture.snapshot()
        val actual = assertNotNull(snapshot.actualPresentation)
        assertEquals(MapPresentationSource.AndroidSurfaceFlinger, actual.source)
        assertEquals(100, actual.sampleCount)
        assertEquals(10.0, actual.p95Millis)
        assertEquals(20.0, actual.p99Millis)
        assertEquals(40.0, actual.maxMillis)
        assertEquals(100.0 * 7 / 107, assertNotNull(actual.missedDeadlinePercent), 0.00001)
        assertNull(snapshot.submission?.missedDeadlinePercent)
        assertNull(snapshot.composeEstimate)
        assertNull(snapshot.inputToPresentation)
    }

    @Test
    fun startingAtTheNewRefreshRateDoesNotBridgeTheOldDisplayMode() {
        val renderer = MapRenderer()
        val slow = renderer.startPresentationProfiling(50.0)
        slow.recordActual(MapPresentationSource.MetalDrawable, 1_000_000_000)
        slow.recordActual(MapPresentationSource.MetalDrawable, 1_020_000_000)
        assertEquals(0.0, renderer.presentationProfile()?.actualPresentation?.missedDeadlinePercent)

        val fast = renderer.startPresentationProfiling(100.0)
        slow.recordActual(MapPresentationSource.MetalDrawable, 1_060_000_000)
        fast.recordActual(MapPresentationSource.MetalDrawable, 1_060_000_000)
        assertNull(renderer.presentationProfile()?.actualPresentation)
        fast.recordActual(MapPresentationSource.MetalDrawable, 1_080_000_000)
        val profile = assertNotNull(renderer.stopPresentationProfiling())
        assertEquals(100.0, profile.refreshRateHz)
        assertEquals(1, profile.actualPresentation?.sampleCount)
        assertEquals(50.0, profile.actualPresentation?.missedDeadlinePercent)
    }

    @Test
    fun invalidDuplicateAndDifferentClockSamplesDoNotCreateIntervals() {
        val capture = MapRenderer().startPresentationProfiling(null)
        capture.recordActual(MapPresentationSource.MetalDrawable, 0)
        capture.recordActual(MapPresentationSource.AndroidSurfaceFlinger, 100_000_000, 120_000_000)
        capture.recordActual(MapPresentationSource.AndroidSurfaceFlinger, 100_000_000, 90_000_000)
        capture.recordActual(MapPresentationSource.AndroidSurfaceFlinger, 99_000_000, 90_000_000)
        capture.recordActual(MapPresentationSource.AndroidSurfaceFlinger, Long.MAX_VALUE, 90_000_000)
        capture.recordActual(MapPresentationSource.MetalDrawable, 120_000_000, 90_000_000)
        assertNull(capture.snapshot().actualPresentation)
        assertNull(capture.snapshot().inputToPresentation)

        capture.recordActual(MapPresentationSource.AndroidSurfaceFlinger, 125_000_000, 100_000_000)
        val actual = assertNotNull(capture.snapshot().actualPresentation)
        assertEquals(25.0, actual.p95Millis)
        assertNull(actual.missedDeadlinePercent)
        val latency = assertNotNull(capture.snapshot().inputToPresentation)
        assertEquals(25.0, latency.p99Millis)
        assertEquals(1, latency.sampleCount)
        assertNull(latency.missedDeadlinePercent)
    }

    @Test
    fun renderGapsDoNotBridgeSurfaceLifetimesAndHistoryIsBounded() {
        val capture = MapPresentationCapture(100.0, capacity = 3)
        capture.recordSubmission(10_000_000)
        capture.recordSubmission(90_000_000)
        capture.breakSubmissionSeries()
        capture.recordSubmission(1_000_000_000)
        capture.recordSubmission(1_010_000_000)
        capture.recordSubmission(1_020_000_000)
        capture.recordSubmission(1_030_000_000)
        val submission = assertNotNull(capture.snapshot().submission)
        assertEquals(3, submission.sampleCount)
        assertEquals(10.0, submission.maxMillis)
    }
}

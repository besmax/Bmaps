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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class AndroidPresentationProfileTest {
    @Test
    fun anOlderConsumerCannotStopThePaneCaptureReceivingEvidence() {
        val renderer = MapRenderer()
        val old = renderer.startPresentationProfiling()
        val current = renderer.startPresentationProfiling()
        assertNull(renderer.stopPresentationProfiling(old))
        assertSame(current, renderer.presentationCapture.value)
        current.recordAndroidSurfaceFlingerLatency("10000000\n1 100000000 2\n3 110000000 4", 100_000_000, 110_000_000)
        assertEquals(10.0, renderer.stopPresentationProfiling(current)?.actualPresentation?.p95Millis)
    }

    @Test
    fun latencyDumpUsesSecondColumnAndSkipsPendingMalformedAndOverlappingRows() {
        val capture = MapPresentationCapture(null)
        val firstDump = """
            10000000
            0 0 0
            90000000 100000000 99000000
            100000000 9223372036854775807 109000000
            malformed 115000000 119000000
            110000000 120000000 119000000
        """.trimIndent()
        assertEquals(2, capture.recordAndroidSurfaceFlingerLatency(firstDump, 90_000_000, 140_000_000))
        assertEquals(0, capture.recordAndroidSurfaceFlingerLatency(firstDump, 90_000_000, 140_000_000))
        assertEquals(1, capture.recordAndroidSurfaceFlingerLatency(
            "10000000\n110000000\t120000000\t119000000\n120000000\t130000000\t129000000",
            90_000_000, 140_000_000,
        ))

        val snapshot = capture.snapshot()
        assertEquals(MapPresentationSource.AndroidSurfaceFlinger, snapshot.actualPresentation?.source)
        assertEquals(2, snapshot.actualPresentation?.sampleCount)
        assertEquals(20.0, snapshot.actualPresentation?.p99Millis)
        assertEquals(100.0, snapshot.refreshRateHz)
        assertEquals(100.0 / 3, assertNotNull(snapshot.actualPresentation?.missedDeadlinePercent), 0.00001)
        assertNull(snapshot.inputToPresentation)
    }

    @Test
    fun missingPollOverlapDoesNotTurnLostEvidenceIntoAStall() {
        val capture = MapPresentationCapture(100.0)
        capture.recordAndroidSurfaceFlingerLatency("10000000\n1 100000000 2\n3 110000000 4", 100_000_000, 510_000_000)
        capture.recordAndroidSurfaceFlingerLatency("10000000\n5 500000000 6\n7 510000000 8", 100_000_000, 510_000_000)

        assertEquals(2, capture.snapshot().actualPresentation?.sampleCount)
        assertEquals(10.0, capture.snapshot().actualPresentation?.maxMillis)
        assertNull(capture.snapshot().actualPresentation?.missedDeadlinePercent)
    }

    @Test
    fun aChangedDumpRefreshPeriodLeavesMissedDeadlinePercentageUnavailable() {
        val capture = MapPresentationCapture(100.0)
        capture.recordAndroidSurfaceFlingerLatency("10000000\n1 100000000 2\n3 110000000 4", 100_000_000, 150_000_000)
        capture.recordAndroidSurfaceFlingerLatency(
            "20000000\n3 110000000 4\n5 130000000 6\n7 150000000 8", 100_000_000, 150_000_000,
        )

        assertEquals(2, capture.snapshot().actualPresentation?.sampleCount)
        assertEquals(20.0, capture.snapshot().actualPresentation?.maxMillis)
        assertNull(capture.snapshot().actualPresentation?.missedDeadlinePercent)
        assertNull(capture.snapshot().refreshRateHz)
    }

    @Test
    fun androidLatencyRequiresAnExplicitSameClockInputMatch() {
        val capture = MapPresentationCapture(null)
        assertEquals(0, capture.recordAndroidSurfaceFlingerLatency("Permission denied\n1 100000000 2", 90_000_000, 140_000_000))
        capture.recordAndroidSurfaceFlingerPresentation(120_000_000, 90_000_000, 140_000_000, inputNanos = 95_000_000)
        capture.recordAndroidSurfaceFlingerPresentation(130_000_000, 90_000_000, 140_000_000, inputNanos = 95_000_000)
        capture.recordAndroidSurfaceFlingerPresentation(140_000_000, 90_000_000, 140_000_000)

        val snapshot = capture.snapshot()
        assertEquals(1, snapshot.inputToPresentation?.sampleCount)
        assertEquals(25.0, snapshot.inputToPresentation?.p95Millis)
        assertEquals(2, snapshot.actualPresentation?.sampleCount)
    }

    @Test
    fun firstDumpExcludesBothSidesOfTheActiveInterval() {
        val capture = MapPresentationCapture(null)
        val dump = "10000000\n1 10000000 2\n3 100000000 4\n5 110000000 6\n7 900000000 8"

        assertEquals(2, capture.recordAndroidSurfaceFlingerLatency(dump, 100_000_000, 110_000_000))

        val timing = assertNotNull(capture.snapshot().actualPresentation)
        assertEquals(1, timing.sampleCount)
        assertEquals(10.0, timing.maxMillis)
        assertEquals(0.0, timing.missedDeadlinePercent)
    }

    @Test
    fun disjointGestureRunsExcludeIdleEvenWhenDumpsOverlap() {
        val capture = MapPresentationCapture(null)
        val first = "10000000\n1 100000000 2\n3 110000000 4"
        val second = "$first\n5 1000000000 6\n7 2100000000 8\n9 2110000000 10"

        assertEquals(2, capture.recordAndroidSurfaceFlingerLatency(first, 100_000_000, 110_000_000))
        assertEquals(2, capture.recordAndroidSurfaceFlingerLatency(second, 2_100_000_000, 2_110_000_000))
        assertEquals(0, capture.recordAndroidSurfaceFlingerLatency(first, 100_000_000, 110_000_000))

        val timing = assertNotNull(capture.snapshot().actualPresentation)
        assertEquals(2, timing.sampleCount)
        assertEquals(10.0, timing.p95Millis)
        assertEquals(10.0, timing.p99Millis)
        assertEquals(10.0, timing.maxMillis)
        assertEquals(0.0, timing.missedDeadlinePercent)
    }

    @Test
    fun individuallyCorrelatedFramesAlsoRespectTheActiveInterval() {
        val capture = MapPresentationCapture(100.0)
        capture.recordAndroidSurfaceFlingerPresentation(100_000_000, 90_000_000, 120_000_000)
        capture.recordAndroidSurfaceFlingerPresentation(110_000_000, 90_000_000, 120_000_000)
        assertFalse(capture.recordAndroidSurfaceFlingerPresentation(500_000_000, 90_000_000, 120_000_000))
        capture.recordAndroidSurfaceFlingerPresentation(600_000_000, 595_000_000, 620_000_000, inputNanos = 500_000_000)
        capture.recordAndroidSurfaceFlingerPresentation(610_000_000, 595_000_000, 620_000_000)

        val snapshot = capture.snapshot()
        assertNull(snapshot.inputToPresentation)
        assertEquals(2, snapshot.actualPresentation?.sampleCount)
        assertEquals(10.0, snapshot.actualPresentation?.p99Millis)
    }
}

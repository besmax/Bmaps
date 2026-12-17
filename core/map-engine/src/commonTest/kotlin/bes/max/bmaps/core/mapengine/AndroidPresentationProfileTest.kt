/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class AndroidPresentationProfileTest {
    @Test
    fun anOlderConsumerCannotStopThePaneCaptureReceivingEvidence() {
        val renderer = RasterMapRenderer()
        val old = renderer.startPresentationProfiling()
        val current = renderer.startPresentationProfiling()
        assertNull(renderer.stopPresentationProfiling(old))
        assertSame(current, renderer.presentationCapture.value)
        current.recordAndroidSurfaceFlingerLatency("10000000\n1 100000000 2\n3 110000000 4")
        assertEquals(10.0, renderer.stopPresentationProfiling(current)?.actualPresentation?.p95Millis)
    }

    @Test
    fun latencyDumpUsesSecondColumnAndSkipsPendingMalformedAndOverlappingRows() {
        val capture = MapPresentationCapture(100.0)
        val firstDump = """
            10000000
            0 0 0
            90000000 100000000 99000000
            100000000 9223372036854775807 109000000
            malformed 115000000 119000000
            110000000 120000000 119000000
        """.trimIndent()
        assertEquals(2, capture.recordAndroidSurfaceFlingerLatency(firstDump))
        assertEquals(0, capture.recordAndroidSurfaceFlingerLatency(firstDump))
        assertEquals(1, capture.recordAndroidSurfaceFlingerLatency("10000000\n120000000\t130000000\t129000000"))

        val snapshot = capture.snapshot()
        assertEquals(MapPresentationSource.AndroidSurfaceFlinger, snapshot.actualPresentation?.source)
        assertEquals(2, snapshot.actualPresentation?.sampleCount)
        assertEquals(20.0, snapshot.actualPresentation?.p99Millis)
        assertNull(snapshot.inputToPresentation)
    }

    @Test
    fun androidLatencyRequiresAnExplicitSameClockInputMatch() {
        val capture = MapPresentationCapture(null)
        assertEquals(0, capture.recordAndroidSurfaceFlingerLatency("Permission denied\n1 100000000 2"))
        capture.recordAndroidSurfaceFlingerPresentation(120_000_000, inputNanos = 95_000_000)
        capture.recordAndroidSurfaceFlingerPresentation(130_000_000, inputNanos = 95_000_000)
        capture.recordAndroidSurfaceFlingerPresentation(140_000_000)

        val snapshot = capture.snapshot()
        assertEquals(1, snapshot.inputToPresentation?.sampleCount)
        assertEquals(25.0, snapshot.inputToPresentation?.p95Millis)
        assertEquals(2, snapshot.actualPresentation?.sampleCount)
    }
}

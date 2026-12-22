/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.diagnostics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.diagnostics.MapPresentationSource
import bes.max.bmaps.core.mapengine.diagnostics.MetalPresentationObservation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MetalPresentationObservationTest {
    @Test
    fun droppedAndStaleDrawablesNeverReportPresentation() {
        val observation = MetalPresentationObservation()
        val capture = MapPresentationCapture(null)
        observation.bind(capture)
        val firstSurface = assertNotNull(observation.binding)
        observation.record(firstSurface, 2.0)
        observation.record(firstSurface, 0.0)
        observation.record(firstSurface, Double.NaN)
        observation.record(firstSurface, Double.POSITIVE_INFINITY)
        assertNull(capture.snapshot().actualPresentation)

        observation.bind(null)
        observation.bind(capture)
        val newSurface = assertNotNull(observation.binding)
        observation.record(firstSurface, 9.0)
        observation.record(newSurface, 10.0)
        observation.record(newSurface, 10.016)
        val actual = assertNotNull(capture.snapshot().actualPresentation)
        assertEquals(MapPresentationSource.MetalDrawable, actual.source)
        assertEquals(1, actual.sampleCount)
        assertEquals(16.0, actual.p95Millis, 0.00001)
        assertNull(capture.snapshot().inputToPresentation)
    }

    @Test
    fun aNewCaptureOnlyReceivesItsOwnDrawableCallbacks() {
        val observation = MetalPresentationObservation()
        val first = MapPresentationCapture(60.0)
        observation.bind(first)
        val previous = assertNotNull(observation.binding)
        val next = MapPresentationCapture(60.0)
        observation.bind(next)
        val current = assertNotNull(observation.binding)
        observation.record(previous, 3.0)
        observation.record(previous, 3.016)
        observation.record(current, 4.0)
        observation.bind(next)
        observation.record(current, 4.016)
        assertNull(first.snapshot().actualPresentation)
        assertEquals(1, next.snapshot().actualPresentation?.sampleCount)
    }
}

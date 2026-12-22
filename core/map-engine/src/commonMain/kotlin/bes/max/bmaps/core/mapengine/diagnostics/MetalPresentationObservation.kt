/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.diagnostics

import bes.max.bmaps.core.mapengine.metrics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.metrics.MapPresentationSource

import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.roundToLong

internal class MetalPresentationObservation {
    class Binding(val capture: MapPresentationCapture)

    private val current = MutableStateFlow<Binding?>(null)

    // bgfx can acquire a drawable on its render thread.
    val binding: Binding? get() = current.value

    fun bind(capture: MapPresentationCapture?) {
        val previous = binding
        if (previous?.capture === capture) return
        previous?.capture?.breakActualSeries()
        current.value = capture?.let(::Binding)
    }

    fun record(binding: Binding, presentedSeconds: Double) {
        if (this.binding !== binding || !presentedSeconds.isFinite() || presentedSeconds <= 0.0) return
        val nanos = (presentedSeconds * 1_000_000_000.0).roundToLong()
        binding.capture.recordActual(MapPresentationSource.MetalDrawable, nanos)
    }
}

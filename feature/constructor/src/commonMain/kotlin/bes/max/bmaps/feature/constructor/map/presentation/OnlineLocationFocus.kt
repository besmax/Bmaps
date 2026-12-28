/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.map.presentation

import bes.max.bmaps.core.mapengine.GeographicCoordinate

internal class OnlineLocationFocus(
    private val move: (GeographicCoordinate, Int?) -> Boolean,
) {
    private var focus: Focus = Focus.Initial

    fun request(coordinate: GeographicCoordinate) {
        val zoom = when (val current = focus) {
            Focus.Initial -> 13
            Focus.Idle -> null
            is Focus.Requested -> current.zoom
        }
        focus = Focus.Requested(coordinate, zoom)
        cameraReady()
    }

    fun cameraReady() {
        val pending = focus as? Focus.Requested ?: return
        if (move(pending.coordinate, pending.zoom) && focus === pending) focus = Focus.Idle
    }

    fun cancelRequest() {
        if (focus is Focus.Requested) focus = Focus.Idle
    }

    fun interacted() {
        focus = Focus.Idle
    }

    fun initial(coordinate: GeographicCoordinate, accuracyMeters: Double) {
        if (focus != Focus.Initial || !accuracyMeters.isFinite() || accuracyMeters < 0) return
        if (move(coordinate, 13)) focus = Focus.Idle
    }

    private sealed interface Focus {
        data object Initial : Focus
        data object Idle : Focus
        class Requested(val coordinate: GeographicCoordinate, val zoom: Int?) : Focus
    }
}

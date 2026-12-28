/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.camera.CameraMoveOutcome
import bes.max.bmaps.core.mapengine.camera.CameraMoveResult

internal class ViewerCameraRequests {
    private var sequence = Long.MIN_VALUE
    private var centerSession: Long? = null

    fun next(): Long {
        cancelCenter()
        return ++sequence
    }

    fun center(session: Long): Long {
        centerSession = session
        return ++sequence
    }

    fun cancelCenter() {
        centerSession = null
    }

    fun rejectedCenter(result: CameraMoveResult): Boolean {
        if (result.requestId != sequence || result.session != centerSession) return false
        cancelCenter()
        return result.outcome == CameraMoveOutcome.REJECTED
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.CameraCommand
import bes.max.bmaps.core.mapengine.camera.CameraMoveOutcome
import bes.max.bmaps.core.mapengine.camera.MapController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class CameraMoveOwnershipTest {
    @Test
    fun onlyMatchingSessionAndRequestCanCancelCurrentMove() = runTest {
        val controller = MapController()
        controller.moveTo(7, 1, MapViewport())
        controller.moveTo(7, 2, MapViewport())
        assertEquals(1L, controller.results.first().requestId)
        controller.cancelMoveIfCurrent(7, 1)
        controller.cancelMoveIfCurrent(8, 2)
        assertEquals(2L, assertIs<CameraCommand.Move>(controller.commands.first()).requestId)
        controller.cancelMoveIfCurrent(7, 2)
        val result = controller.results.first()
        assertEquals(2L, result.requestId)
        assertEquals(CameraMoveOutcome.CANCELLED, result.outcome)
    }
}

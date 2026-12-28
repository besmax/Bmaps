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
import kotlin.test.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.jetbrains.compose.resources.StringResource

class ViewerCameraResultTest {
    @Test
    fun unrelatedRejectedMotionDoesNotReportLocationFailure() = runTest {
        val state = MutableStateFlow(ViewerState())
        val messages = Channel<StringResource>(Channel.UNLIMITED)
        val motion = ViewerCameraMotion(this, ViewerScene(state), state, messages) {}
        motion.locationCameraResult(CameraMoveResult(-12, 1, CameraMoveOutcome.REJECTED, null))
        assertTrue(messages.tryReceive().isFailure)
    }

    @Test
    fun onlyTheCurrentSessionCanReportCenterFailureOnce() {
        val requests = ViewerCameraRequests()
        val rejected = CameraMoveResult(requests.center(7), 7, CameraMoveOutcome.REJECTED, null)
        assertFalse(requests.rejectedCenter(rejected.copy(session = 8)))
        assertTrue(requests.rejectedCenter(rejected))
        assertFalse(requests.rejectedCenter(rejected))
        val cancelled = rejected.copy(requestId = requests.center(7))
        requests.cancelCenter()
        assertFalse(requests.rejectedCenter(cancelled))
        val replaced = rejected.copy(requestId = requests.center(7))
        requests.next()
        assertFalse(requests.rejectedCenter(replaced))
        val completed = rejected.copy(requestId = requests.center(7))
        assertFalse(requests.rejectedCenter(completed.copy(outcome = CameraMoveOutcome.COMPLETED)))
        assertFalse(requests.rejectedCenter(completed))
    }
}

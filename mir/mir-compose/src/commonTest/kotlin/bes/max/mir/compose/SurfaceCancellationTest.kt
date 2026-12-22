/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.runtime.Composable
import bes.max.mir.MirError
import bes.max.mir.graphics.*
import bes.max.mir.tiles.*
import kotlinx.coroutines.CancellationException
import kotlin.test.*

class SurfaceCancellationTest {
    @Test fun failedStopSurvivesCancellation() {
        val window = SurfaceTarget(32, 32, object : SurfaceDevice {
            override fun start(): MirError? = null
            override fun stop() = false
            override fun upload(slot: Int, image: TextureImage) = true
            override fun submit(frame: GraphicsFrame, slots: IntArray, atlas: Long) = true
        })
        val lease = SurfaceLease()
        val errors = mutableListOf<MirError>()
        assertNull(lease.acquire(window))
        assertFailsWith<CancellationException> {
            lease.present(window, { errors.add(it) }) { throw CancellationException() }
        }
        assertEquals(listOf(MirError.DriverFailure), errors)
    }
}

@Composable
private fun geographicClient(renderer: MirRenderer, failed: (MirError) -> Unit) {
    MirMap(renderer, 0.0, 0.0, 1.0, 256, 256, 1, { TileSubmission.Submitted }, onFailure = failed) {}
}

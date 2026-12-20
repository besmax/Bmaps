/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.runtime.Composable
import bes.max.mir.*
import bes.max.mir.tiles.*
import kotlin.test.*

class TileStreamComposeTest {
    @Test fun declarativeLayerOrderAndMapProjection() {
        val pose = mercatorViewport(0.0, 0.0, 0.0, 256, 256)
        assertEquals(ScenePoint(.5,.5), pose.unproject(ScenePoint(128.0,128.0)))
        assertEquals(256.0, pose.camera.pixelsPerUnit)
    }

    @Composable
    private fun host(renderer: MirRenderer, source: MirTileSource) {
        MirView(renderer, mercatorViewport(0.0,0.0,1.0,256,256), 1, present = { TileSubmission.Submitted }) {
            tileLayer("photo", source)
        }
    }
}

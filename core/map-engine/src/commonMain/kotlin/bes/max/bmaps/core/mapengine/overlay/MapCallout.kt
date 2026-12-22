/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.overlay

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapRenderer
import bes.max.bmaps.core.mapengine.render.mirScreenPosition
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.round
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun MapCallout(
    renderer: MapRenderer,
    id: String,
    position: MapPoint,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val state by renderer.state.collectAsStateWithLifecycle()
    val camera = state.mir?.camera ?: return
    val point = mirScreenPosition(camera, position)
    if (point.x.isFinite() && point.y.isFinite()) {
        Box(Modifier.offset { point.round() }.then(modifier).pointerInput(id) {
            detectTapGestures(onTap = {})
        }) { content() }
    }
}

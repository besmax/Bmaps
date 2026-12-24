/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package preview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import bes.max.mir.*
import bes.max.mir.compose.*
import bes.max.mir.tiles.*
import kotlin.math.*

private fun graticule(alternate: Boolean): MirTileSource {
    val grid = TileGrid("graticule", 1, listOf(TileLevel(0, 256, 256, 256, 256, 1.0 / 256)),
        listOf(SceneBounds(0.0, 0.0, 1.0, 1.0)))
    val parallels = (-60..60 step 30).map { latitude ->
        (mercatorViewport(0.0, latitude.toDouble(), 0.0, 256, 256).camera.centerY * 256).roundToInt()
    }
    val image = raster { x, y ->
        when {
            abs(y - 128) < 2 -> 0xffb042
            x % 32 == 0 || y in parallels -> 0xffffff
            alternate && x > 128 -> 0xb82266
            else -> 0x186c86
        }
    }
    return MirTileSource.raster(grid, TileReader { _, _ -> MirResult.Ok(image.copyOf()) })
}

@Composable
internal fun Preview(alternateGrid: Boolean = false, onFrame: () -> Unit = {}) {
    var selected by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<MirError?>(null) }
    val source = remember(alternateGrid) { graticule(alternateGrid) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        BasicText(if (selected) "Gate selected" else "Tap the orange gate", Modifier.padding(12.dp))
        MirSceneCanvas(remember(selected) { floorPlan(selected) }, Modifier.fillMaxWidth().weight(1f),
            onPick = { selected = it == "gate" })
        BasicText(error?.let { "$it · Tap to retry" } ?: "Mercator · Tap to restart",
            Modifier.fillMaxWidth().clickable { error = null; attempt++ }.padding(12.dp))
        val generation = attempt
        key(generation) {
            MirTileSurface(mercatorViewport(0.0, 0.0, 2.0, 256, 256).camera,
                Modifier.fillMaxWidth().weight(1f), onFailure = { error = it },
                onSubmitted = {
                    println("Mir submitted ${it.width} x ${it.height} attempt=$generation")
                    onFrame()
                }) {
                tileLayer("grid", source)
            }
        }
    }
}

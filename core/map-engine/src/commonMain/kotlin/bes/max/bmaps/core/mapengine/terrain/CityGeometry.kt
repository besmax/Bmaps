/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.terrain

import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.vector.MirPresentation
import bes.max.bmaps.core.mapengine.camera.coverageWindow
import androidx.compose.runtime.*
import kotlin.math.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal inline fun <T, P> List<T>.visibleParents(opacity: (T) -> Float, parent: (T) -> P): List<P> =
    buildSet { for (tile in this@visibleParents) if (opacity(tile) > 0f && opacity(tile) <= 1f) add(parent(tile)) }.toList()

@Composable
internal fun cityGeometry(field: FieldTerrain, scene: MirPresentation): List<TerrainFace> {
    val camera = scene.camera
    val sources = remember(scene.inspected) {
        scene.inspected.visibleParents({ it.opacity }, { it.buildingSource() })
            .distinctBy { BuildingParent(it.layer, it.window) }.sortedWith(
            compareBy<BuildingSource> { it.window.top }.thenBy { it.window.left })
    }
    var geometry by remember(camera.generation, camera.session, field) { mutableStateOf(emptyList<TerrainFace>()) }
    val focus = camera.coverageWindow.snapped()
    LaunchedEffect(camera.generation, camera.session, field, sources, focus) {
        geometry = withContext(Dispatchers.Default) { buildingFaces(sources,field,focus) }
    }
    return geometry
}

private fun MapWindow.snapped(): MapWindow {
    fun step(width: Double) = 2.0.pow(ceil(log2(width)))/4
    val x = step(right-left)
    val y = step(bottom-top)
    val cx = round((left+right)*.5/x)*x
    val cy = round((top+bottom)*.5/y)*y
    return MapWindow(cx-2*x,cy-2*y,cx+2*x,cy+2*y)
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.integration.MapRenderer

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.coverageWindow
import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.bmaps.core.mapengine.*
import kotlin.math.*

internal fun MapCameraSnapshot.cityWindow(): MapWindow? {
    if (viewport.rotation != 0.0 || layout.width <= 0 || layout.height <= 0) return null
    val clip = pyramid.contentBounds ?: MapWindow(0.0,0.0,1.0,1.0)
    val cover = coverageWindow
    fun axis(start: Double, end: Double, low: Double, high: Double): Pair<Double,Double> {
        val step = 2.0.pow(ceil(log2(end-start)))
        val center = round((end+start)*.5/step)*step
        return max(low,center-2*step) to min(high,center+2*step)
    }
    val (left,right) = axis(cover.left,cover.right,clip.left,clip.right)
    val (top,bottom) = axis(cover.top,cover.bottom,clip.top,clip.bottom)
    if (!(left < right && top < bottom)) return null
    return MapWindow(left,top,right,bottom)
}

@Composable
internal fun VectorCityPreview(renderer: MapRenderer, pitch: Int) {
    val camera by renderer.camera.collectAsStateWithLifecycle()
    val paired by renderer.comparingMaps.collectAsStateWithLifecycle()
    val snapshot = camera ?: return
    val window = snapshot.cityWindow() ?: return
    if (paired) return
    val plane = remember(snapshot.pyramid,window) {
        val area = SurfaceExtent(snapshot.pyramid,window)
        FieldTerrain(area.width,FloatArray(4), emptyList(),emptyList(),2,2,area.height,window,hasElevation = false)
    }
    DisposableEffect(renderer,plane,pitch) {
        renderer.setGraphicsPreview(MapGraphicsMode.City,.5f,.5f,pitch,window,plane)
        onDispose { renderer.setGraphicsPreview(MapGraphicsMode.Off,.5f,.5f) }
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.diagnostics

import bes.max.bmaps.core.mapengine.overlay.MapMarkerImage
import bes.max.bmaps.core.mapengine.overlay.toMarkerBitmap
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*

/** A second diagnostic view of Mir's submitted quads without claiming another native surface. */
@Composable
internal fun MirCanvasPreview(frame: MirGraphicsFrame?) {
    val textures = remember { mutableMapOf<MirPixels, Shader>() }
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val draws = frame?.canvasDraws().orEmpty()
        textures.keys.retainAll(draws.mapTo(mutableSetOf()) { it.image })
        val paint = Paint()
        for (quad in draws) {
            val image = quad.image
            paint.shader = textures.getOrPut(image) { ImageShader(MapMarkerImage(image).toMarkerBitmap()) }
            paint.alpha = quad.opacity
            val mesh = Vertices(
                VertexMode.Triangles,
                List(4) { Offset(quad.xy[it * 2], quad.xy[it * 2 + 1]) },
                quad.previewCoordinates(),
                List(4) { Color.White }, listOf(0, 1, 2, 0, 2, 3),
            )
            drawContext.canvas.drawVertices(mesh, BlendMode.Modulate, paint)
        }
    }
}

internal fun MirGraphicsQuad.previewCoordinates(): List<Offset> {
    val w = image.width.toFloat()
    val h = image.height.toFloat()
    val region = uv ?: return listOf(Offset.Zero, Offset(w, 0f), Offset(w, h), Offset(0f, h))
    return List(4) { i -> Offset(region[i*2] * w, region[i*2+1] * h) }
}

internal fun MirGraphicsFrame.canvasDraws(): List<MirGraphicsQuad> {
    if (backdrop.isEmpty() && outgoing.isEmpty()) return draws
    return buildList(draws.size + backdrop.size + outgoing.size) {
        addAll(draws.subList(0, rasterStart))
        addAll(backdrop)
        addAll(draws.subList(rasterStart, rasterEnd))
        addAll(outgoing)
        addAll(draws.subList(rasterEnd, draws.size))
    }
}

internal fun canvasReference(frame: MirGraphicsFrame, preview: LabGraphicsPreview?): MirGraphicsFrame =
    preview?.reference(frame) ?: frame

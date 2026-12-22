/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapPath
import bes.max.bmaps.core.mapengine.render.MirDrawnPath
import bes.max.bmaps.core.mapengine.render.MirGeometryCache
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.render.MirOverlayFrame
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.render.insertVectors
import bes.max.bmaps.core.mapengine.render.mirHitPath
import bes.max.bmaps.core.mapengine.vector.VectorInspectionState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.*

class StrokeSubmissionTest {
    private val pixels = MirPixels(1,1,byteArrayOf(-1,-1,-1,-1))
    private fun quad(x: Float) = MirGraphicsQuad(pixels,
        floatArrayOf(x,46f, x+20,46f, x+20,54f, x,54f),1f)
    private val frame = MirGraphicsFrame(100,100,listOf(quad(10f),quad(60f)))
    private val path = MapPath("segment",listOf(MapPoint(.1,.5),MapPoint(.8,.5)),Color.Red)
    private val overlays = MirOverlayFrame(frame, emptyList(), listOf(MirDrawnPath(path,0,0,2,3f)))

    @Test fun roundedCapsAndGapsFollowPaintedPieces() {
        assertSame(path, mirHitPath(overlays, Offset(32.9f,50f),0f))
        assertNull(mirHitPath(overlays, Offset(32.9f,52.9f),0f))
        assertNull(mirHitPath(overlays, Offset(45f,50f),0f))
        assertSame(path, mirHitPath(overlays.insertVectors(0, listOf(quad(40f))), Offset(62f,50f),0f))
    }

    @Test fun submissionsAreScopedBySourceIdentityAndSurfaceLifetime() {
        val lab = VectorInspectionState()
        assertFalse(lab.wasSubmitted(frame))
        lab.confirm(frame,frame.copy())
        assertTrue(lab.wasSubmitted(frame))
        val next = frame.copy()
        assertFalse(lab.wasSubmitted(next))
        lab.confirm(next,next)
        lab.detach(frame)
        assertTrue(lab.wasSubmitted(next))
        lab.detach(next)
        assertFalse(lab.wasSubmitted(next))
    }

    @Test fun inspectionDoesNotInvalidateAnExistingSubmission() {
        val lab = VectorInspectionState()
        lab.inspection(true)
        lab.confirm(frame, frame)
        lab.inspection(false)
        assertTrue(lab.wasSubmitted(frame))
    }

    @Test fun emptyOverlayDropsCachedGeometry() {
        val camera = MapCameraSnapshot(1, TilePyramid(ZoomRange(0,0)), MapViewport(scale = 2.0),
            MapWindow(.25,.25,.75,.75), IntSize(100,100), fitScale = 1.0, maxScale = 16.0)
        val cache = MirGeometryCache()
        val pin = MapMarker("pin",MapPoint(.5,.5),"pin",Color.Red,"",gpu = true)
        cache.render(frame, camera, emptyList(), listOf(pin))
        cache.render(frame, camera, emptyList(), emptyList())
        assertEquals(0,cache.retainedPinCount)
    }
}

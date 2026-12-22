/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.graphics.FrameSubmission
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import kotlin.test.*

class FrameSubmissionTest {
    @Test fun oldSurfaceCannotDetachAReplacementShowingTheSameFrame() {
        val frames = FrameSubmission()
        val frame = MirGraphicsFrame(32, 32, emptyList())
        val old = frames.confirm(frame, frame, null, false)
        val current = frames.confirm(frame, frame, null, true)
        assertFalse(frames.detach(old))
        assertTrue(frames.wasSubmitted(frame))
        assertSame(frame, frames.accepted(frame)?.staged)
        assertNull(frames.accepted(frame.copy()))
        assertTrue(frames.detach(current))
        assertFalse(frames.wasSubmitted(frame))
    }

    @Test fun ordinaryFrameRetainsNoInspectionPixels() {
        val frames = FrameSubmission()
        val frame = MirGraphicsFrame(32, 32, emptyList())
        frames.confirm(frame, frame, null, false)
        assertTrue(frames.wasSubmitted(frame))
        assertNull(frames.accepted(frame)?.staged)
    }
}

class SubmissionLifetimeTest {
    @Test fun disablingInspectionPreservesTheCurrentSurfaceToken() {
        val frames = FrameSubmission()
        val frame = MirGraphicsFrame(32, 32, emptyList())
        val token = frames.confirm(frame, frame, null, true)
        frames.stopInspection()
        assertNull(frames.accepted(frame)?.staged)
        assertTrue(frames.detach(token))
        assertFalse(frames.wasSubmitted(frame))
    }
}

class ProjectionLifetimeTest {
    @Test fun inspectionEndsWithoutChangingThePresentedProjection() {
        val frames = FrameSubmission()
        val frame = MirGraphicsFrame(32, 32, emptyList())
        val projection = bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsHandle(
            bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsMode.Perspective, .5f, .5f, 32, 32)
        val token = frames.confirm(frame, frame, projection, true)
        frames.stopInspection()
        assertSame(projection, frames.accepted(frame)?.projection)
        assertSame(projection, frames.projection.value)
        assertTrue(frames.detach(token))
        assertNull(frames.projection.value)
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/


package bes.max.mir.sample

import androidx.compose.ui.geometry.Offset
import bes.max.mir.Camera
import bes.max.mir.CameraCommand
import bes.max.mir.CameraSnapshot
import bes.max.mir.MirError
import bes.max.mir.MirResult
import bes.max.mir.SurfaceToken
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InteractiveSessionTest {
    @Test
    fun invalidComponentsDoNotDiscardIndependentGestures() {
        val rig = Rig()
        rig.session.available(rig.first, 400, 300)
        rig.session.transform(Offset(200f, 150f), Offset(5f, 0f), 0f, 20f, 1)
        rig.session.transform(Offset.Unspecified, Offset(0f, 4f), 2f, 10f, 2)
        rig.session.transform(Offset(200f, 150f), Offset.Unspecified, 2f, Float.NaN, 3)
        rig.session.transform(Offset.Zero, Offset(Float.POSITIVE_INFINITY, 0f), Float.NaN, Float.NaN, 4)
        assertEquals(
            listOf(
                listOf(CameraCommand.Rotate(0.0, 0.0, 20.0), CameraCommand.Pan(5.0, 0.0)) to 1L,
                listOf(CameraCommand.Pan(0.0, 4.0)) to 2L,
                listOf(CameraCommand.Pinch(0.0, 0.0, 2.0)) to 3L,
            ),
            rig.commands,
        )
    }

    @Test
    fun metalLayoutPublishesAndWithdrawsTheInteractiveAttachment() {
        val rig = Rig()
        val drawn = mutableListOf<ProbeFrame>()
        val probe = MetalProbe(
            onDrawableSizeChanged = { width, height ->
                if (width == 0) rig.session.unavailable(rig.first)
                else rig.session.available(rig.first, width, height)
            },
            currentFrame = { rig.session.currentFrame(rig.first) },
            draw = { drawn.add(it.marker) },
        )
        probe.layout(200.0, 150.0, 2.0, true)
        probe.update(false, rig.session.frame)
        probe.layout(100.0, 250.0, 2.0, true)
        probe.layout(100.0, 250.0, 2.0, false)
        assertNull(rig.session.frame)
        probe.layout(200.0, 150.0, 2.0, true)
        probe.dispose()
        assertNull(rig.session.frame)
        val start = ProbeFrame(0, 248f, 150f)
        assertEquals(listOf(start, ProbeFrame(0, 148f, 250f), start), drawn)
    }

    @Test
    fun producersUseTheCurrentAttachmentBeforeComposeUpdates() {
        val rig = Rig()
        val session = rig.session
        val token = rig.first
        val old = ProbeFrame(0, 248f, 150f)
        val resized = ProbeFrame(0, 148f, 250f)
        val android = mutableListOf<ProbeFrame>()
        val metal = mutableListOf<ProbeFrame>()
        val current = { session.currentFrame(token) }
        val producer = ProbeProducer(currentFrame = current) { frame, _, _, _ -> android.add(frame) }
        val probe = MetalProbe(currentFrame = current) { metal.add(it.marker) }
        producer.setVisible(true)
        session.available(token, 400, 300)
        producer.surfaceAvailable(400, 300)
        producer.submit(old)
        probe.update(false, old)
        probe.layout(400.0, 300.0, 1.0, true)
        session.available(token, 200, 500)
        producer.surfaceAvailable(200, 500)
        probe.layout(200.0, 500.0, 1.0, true)
        session.unavailable(token)
        producer.surfaceDestroyed()
        probe.layout(0.0, 0.0, 1.0, false)
        producer.surfaceAvailable(400, 300)
        probe.layout(400.0, 300.0, 1.0, true)
        assertEquals(listOf(old, resized), android)
        assertEquals(listOf(old, resized), metal)
    }

    @Test
    fun forwardsOneAnchoredBatchAndProjectsTheReturnedSnapshot() {
        val rig = Rig()
        rig.session.available(rig.first, 401, 301)
        assertEquals(ProbeFrame(0, 248.5f, 150.5f), rig.session.frame)

        rig.next = CameraSnapshot(1, 1, Camera(38.0, -5.0, 2.0, 90.0), 71)
        rig.session.transform(Offset(220.5f, 120.5f), Offset(5f, -9f), 1.5f, 27f, 71)

        assertEquals(
            listOf(
                CameraCommand.Pinch(20.0, -30.0, 1.5),
                CameraCommand.Rotate(20.0, -30.0, 27.0),
                CameraCommand.Pan(5.0, -9.0),
            ),
            rig.commands.single().first,
        )
        assertEquals(71L, rig.commands.single().second)
        assertEquals(ProbeFrame(71, 190.5f, 170.5f), rig.session.frame)
    }

    @Test
    fun resizeReattachesAndReprojectsTheSameCamera() {
        val rig = Rig()
        rig.session.available(rig.first, 400, 300)
        rig.session.available(rig.first, 400, 300)
        rig.session.available(rig.first, 200, 500)
        rig.session.available(rig.first, 0, 500)
        assertNull(rig.session.frame)
        rig.session.transform(Offset.Zero, Offset(1f, 2f), 1f, 0f, 7)
        rig.session.available(rig.first, 200, 500)

        assertEquals(
            listOf("attach:first:400:300", "snapshot", "detach", "attach:first:200:500",
                "snapshot", "detach", "attach:first:200:500", "snapshot"),
            rig.calls,
        )
        assertEquals(emptyList(), rig.commands)
        assertEquals(ProbeFrame(0, 148f, 250f), rig.session.frame)
    }

    @Test
    fun ignoresStaleDestructionAndStopsAcceptingInputAfterDetach() {
        val rig = Rig()
        rig.session.available(rig.first, 0, 300)
        rig.session.transform(Offset.Zero, Offset(5f, -9f), 1f, 0f, 1)
        rig.session.available(rig.first, 400, 300)
        rig.session.available(rig.second, 400, 300)
        rig.session.unavailable(rig.first)
        rig.session.transform(Offset.Zero, Offset(5f, -9f), 1f, 0f, 2)
        rig.session.unavailable(rig.second)
        rig.session.transform(Offset.Zero, Offset(5f, -9f), 1f, 0f, 3)

        assertEquals(
            listOf("attach:first:400:300", "snapshot", "detach", "attach:second:400:300", "snapshot", "detach"),
            rig.calls,
        )
        assertEquals(listOf(CameraCommand.Pan(5.0, -9.0)) to 2L, rig.commands.single())
        assertNull(rig.session.frame)
    }

    @Test
    fun failedAttachAndSubmitDoNotPublishFrames() {
        val rig = Rig()
        rig.canAttach = false
        rig.session.available(rig.first, 400, 300)
        assertNull(rig.session.frame)
        rig.session.transform(Offset.Zero, Offset(5f, -9f), 1f, 0f, 1)
        assertEquals(emptyList(), rig.commands)

        rig.canAttach = true
        rig.session.available(rig.first, 400, 300)
        rig.canSubmit = false
        rig.session.transform(Offset.Zero, Offset(5f, -9f), 1f, 0f, 2)
        assertEquals(ProbeFrame(0, 248f, 150f), rig.session.frame)
    }

    @Test
    fun closeDetachesOnceAndRejectsLateCallbacksWhileANewSessionCanReopen() = runBlocking {
        val old = Rig()
        old.session.available(old.first, 400, 300)
        old.session.close()
        old.session.close()
        old.session.unavailable(old.first)
        old.session.available(old.second, 500, 300)
        old.session.transform(Offset.Zero, Offset(5f, -9f), 1f, 0f, 2)
        assertEquals(listOf("attach:first:400:300", "snapshot", "detach", "close"), old.calls)
        assertNull(old.session.frame)
        assertEquals(emptyList(), old.commands)

        val reopened = Rig()
        reopened.session.available(reopened.first, 500, 300)
        assertEquals(ProbeFrame(0, 298f, 150f), reopened.session.frame)
    }

    private class Rig {
        val first = namedToken("first")
        val second = namedToken("second")
        val calls = mutableListOf<String>()
        val commands = mutableListOf<Pair<List<CameraCommand>, Long>>()
        var next = CameraSnapshot(1, 0, Camera(0.0, 0.0, 1.0, 0.0), 0)
        var canAttach = true
        var canSubmit = true
        val session = InteractiveSession(
            attach = { token, width, height ->
                calls += "attach:$token:$width:$height"
                if (canAttach) MirResult.Ok(Unit) else MirResult.Err(MirError.DriverFailure)
            },
            detach = {
                calls += "detach"
                MirResult.Ok(Unit)
            },
            snapshot = {
                calls += "snapshot"
                MirResult.Ok(next)
            },
            submit = { batch, timestamp ->
                commands += batch to timestamp
                if (canSubmit) MirResult.Ok(next) else MirResult.Err(MirError.InvalidArgument)
            },
            close = {
                calls += "close"
                MirResult.Ok(Unit)
            },
        )

        private fun namedToken(name: String) = object : SurfaceToken {
            override fun toString() = name
        }
    }
}

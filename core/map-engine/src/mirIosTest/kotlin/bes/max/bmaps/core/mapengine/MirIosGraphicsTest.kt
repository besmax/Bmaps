/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.render.MirIosGraphicsHost
import bes.max.bmaps.core.mapengine.render.MirIosRecovery
import bes.max.bmaps.core.mapengine.render.MirSurfaceStart
import bes.max.bmaps.core.mapengine.graphics.decodeMirPixels
import bes.max.bmaps.core.mapengine.render.mirCamera
import bes.max.bmaps.core.mapengine.tiles.MirTileFrames
import bes.max.bmaps.core.mapengine.tiles.TileSession
import bes.max.bmaps.core.mapengine.tiles.TileTrialControls
import bes.max.bmaps.core.mapengine.tiles.activeTileProcessors
import bes.max.bmaps.core.mapengine.tiles.trialCeiling
import androidx.compose.ui.unit.IntSize
import bes.max.mir.MirIosBgfxRaster
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.bytestring.ByteString
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.impl.use
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fwrite

class MirIosGraphicsTest {
    @Test
    fun overlappingMetalViewsWaitForTheOwningRasterToStop() = runTest {
        withRecoveryDirectory { directory ->
            val starts = mutableListOf<String>()
            val host = MirIosGraphicsHost<String>(MirIosRecovery(directory), { view, _, _, _, _ ->
                starts += view
                MirIosBgfxRaster.Start.Started
            }, { true })
            assertEquals(MirSurfaceStart.Started(Unit), host.start("viewer", 10, 10))
            val busy = assertIs<MirSurfaceStart.Busy>(host.start("review", 10, 10))
            assertTrue(busy.waitForOwner)
            host.availability.retry(this, busy) {
                assertEquals(MirSurfaceStart.Started(Unit), host.start("review", 10, 10))
            }
            assertTrue(host.stop("review", false))
            testScheduler.advanceUntilIdle()
            assertEquals(listOf("viewer"), starts)
            assertTrue(host.stop("viewer", false))
            testScheduler.runCurrent()
            assertEquals(listOf("viewer", "review"), starts)
            assertTrue(host.stop("review", false))
        }
    }

    @Test
    fun nativeBusyRetriesWithoutAnOwnerNotificationOrRecoveryFailure() = runTest {
        withRecoveryDirectory { directory ->
            var result = MirIosBgfxRaster.Start.Busy
            val host = MirIosGraphicsHost<String>(MirIosRecovery(directory), { _, _, _, _, _ -> result }, { true })
            val busy = assertIs<MirSurfaceStart.Busy>(host.start("review", 10, 10))
            assertEquals(false, busy.waitForOwner)
            result = MirIosBgfxRaster.Start.Started
            var acquired = false
            host.availability.retry(this, busy) {
                acquired = host.start("review", 10, 10) == MirSurfaceStart.Started(Unit)
            }
            testScheduler.advanceUntilIdle()
            assertTrue(acquired)
            assertTrue(host.stop("review", false))
        }
    }

    @Test
    fun settledZoomReusesCapacityOnlyWithinTheSameGeneration() = runTest {
        val pyramid = TilePyramid(ZoomRange(2, 3), columns = 4, rows = 4, tileSize = 32)
        val config = MapConfig(pyramid)
        val pixels = ByteString(image(32, 32, ByteArray(4096) { -1 }, EncodedImageFormat.PNG))
        val ceiling = trialCeiling(activeTileProcessors())
        for (generation in listOf(1, 2)) {
            val controls = TileTrialControls()
            val first = CompletableDeferred<Int>()
            val zoom = CompletableDeferred<Int>()
            val layers = listOf(TileLayer("base", TileSourceFactory {
                object : TileSource {
                    override suspend fun read(key: TileKey): TileReadResult {
                        val sample = if (key.level == 2) first else zoom
                        sample.complete(controls.painters.value)
                        return TileReadResult.Available(pixels, RasterTileFormat.PNG)
                    }
                    override suspend fun close() = Unit
                }
            }))
            val session = TileSession.open(pyramid, layers, {})
            val layout = IntSize(128, 128)
            val cameras = MutableStateFlow(mirCamera(1, 1, config, layout, MapViewport()))
            val ready = CompletableDeferred<Unit>()
            val loader = launch {
                MirTileFrames(session, layers, ::decodeMirPixels, trials = controls).load(cameras).collect {
                    if (!it.pending) ready.complete(Unit)
                }
            }
            try {
                ready.await()
                assertEquals(minOf(2, ceiling), first.await())
                cameras.value = mirCamera(1, generation, config, layout, MapViewport(scale = 2.0))
                assertEquals(if (generation == 1) ceiling else minOf(2, ceiling), zoom.await())
            } finally {
                loader.cancel()
                loader.join()
                session.close()
            }
        }
    }

    @Test
    fun adaptiveStartupPreservesJpegAndPngLayerPixelsAndOrder() = runTest {
        val pyramid = TilePyramid(ZoomRange(1, 1), columns = 2, rows = 2, tileSize = 32)
        val camera = mirCamera(1, 1, MapConfig(pyramid), IntSize(64, 64), MapViewport())
        fun layer(format: RasterTileFormat, encoded: EncodedImageFormat, rgba: ByteArray, opacity: Float): TileLayer {
            val payload = ByteString(image(32, 32, ByteArray(32 * 32 * 4) { rgba[it % 4] }, encoded))
            return TileLayer(format.name, TileSourceFactory {
                object : TileSource {
                    override suspend fun read(key: TileKey) = TileReadResult.Available(payload, format)
                    override suspend fun close() = Unit
                }
            }, opacity)
        }
        val layers = listOf(
            layer(RasterTileFormat.JPEG, EncodedImageFormat.JPEG, byteArrayOf(-1, 0, 0, -1), 1f),
            layer(RasterTileFormat.PNG, EncodedImageFormat.PNG, byteArrayOf(0, 0, -1, -128), .55f),
        )
        suspend fun render(controls: TileTrialControls?): List<MirGraphicsQuad> {
            val session = TileSession.open(pyramid, layers, {})
            try {
                val frames = MirTileFrames(session, layers, ::decodeMirPixels, trials = controls)
                return frames.load(flowOf(camera)).first { !it.pending }.frame.draws
            } finally {
                session.close()
            }
        }
        val baseline = render(null)
        val adaptive = render(TileTrialControls())
        assertEquals(8, baseline.size)
        assertEquals(baseline.size, adaptive.size)
        baseline.zip(adaptive).forEach { (expected, actual) ->
            assertEquals(expected.opacity, actual.opacity)
            assertContentEquals(expected.xy, actual.xy)
            assertContentEquals(expected.image.rgba, actual.image.rgba)
        }
    }

    @Test
    fun pngDecodesToTopDownPremultipliedRgba() {
        val straightRgba = byteArrayOf(255.toByte(), 0, 0, 128.toByte(), 0, 0, 255.toByte(), 255.toByte())
        val pixels = assertNotNull(decodeMirPixels(image(1, 2, straightRgba, EncodedImageFormat.PNG)))
        assertEquals(1, pixels.width)
        assertEquals(2, pixels.height)
        assertContentEquals(byteArrayOf(128.toByte(), 0, 0, 128.toByte(), 0, 0, -1, -1), pixels.rgba)
    }

    @Test
    fun jpegDecodesAsOpaqueRgbaAndMalformedBytesFail() {
        val red = byteArrayOf(-1, 0, 0, -1)
        val bytes = image(8, 8, ByteArray(8 * 8 * 4) { red[it % 4] }, EncodedImageFormat.JPEG)
        val pixels = assertNotNull(decodeMirPixels(bytes))
        assertEquals(8, pixels.width)
        assertEquals(8, pixels.height)
        assertEquals(8 * 8 * 4, pixels.rgba.size)
        assertTrue(pixels.rgba[0].toUByte().toInt() >= 240)
        assertTrue(pixels.rgba[1].toUByte().toInt() <= 15)
        assertTrue(pixels.rgba[2].toUByte().toInt() <= 15)
        assertEquals(255, pixels.rgba[3].toUByte().toInt())
        assertNull(decodeMirPixels(byteArrayOf(-1, -40, -1)))
        assertNull(decodeMirPixels(byteArrayOf()))
    }

    @Test
    fun matchingFatalEvidenceLatchesSafeModeAcrossLaunches() = withRecoveryDirectory { directory ->
        val first = MirIosRecovery(directory)
        val token = assertNotNull(first.beginAttempt())
        writeFatal(first.fatalPath, token)

        assertNull(MirIosRecovery(directory).beginAttempt())
        assertNull(MirIosRecovery(directory, listOf("m26-reset")).beginAttempt())
    }

    @Test
    fun interruptedAndCleanAttemptsAllowRecreation() = withRecoveryDirectory { directory ->
        val first = MirIosRecovery(directory)
        assertNotNull(first.beginAttempt())
        assertNull(first.beginAttempt())
        writeFatal(first.fatalPath, "unrelated-token")

        val next = MirIosRecovery(directory)
        assertNotNull(next.beginAttempt())
        next.finishAttempt(failed = false)
        assertNotNull(next.beginAttempt())
        next.finishAttempt(failed = true)
        assertNull(next.beginAttempt())
        assertNotNull(MirIosRecovery(directory).beginAttempt())
    }

    @Test
    fun manualSafeModePersistsUntilExplicitReset() = withRecoveryDirectory { directory ->
        assertNull(MirIosRecovery(directory, listOf("m26-safe")).beginAttempt())
        assertNull(MirIosRecovery(directory).beginAttempt())
        assertNotNull(MirIosRecovery(directory, listOf("m26-reset")).beginAttempt())
    }

    private fun image(width: Int, height: Int, bytes: ByteArray, format: EncodedImageFormat): ByteArray =
        Image.makeRaster(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL), bytes, width * 4)
            .use { image -> assertNotNull(image.encodeToData(format)).use { it.bytes } }

    private fun withRecoveryDirectory(test: (String) -> Unit) {
        val directory = "${NSTemporaryDirectory().trimEnd('/')}/bmaps-mir-${NSUUID().UUIDString}"
        val files = NSFileManager.defaultManager
        assertTrue(files.createDirectoryAtPath(directory, true, null, null))
        try {
            test(directory)
        } finally {
            files.removeItemAtPath(directory, null)
        }
    }

    private fun writeFatal(path: String, token: String) {
        val file = assertNotNull(fopen(path, "wb"))
        val bytes = token.encodeToByteArray()
        try {
            assertEquals(bytes.size.toULong(), bytes.usePinned { fwrite(it.addressOf(0), 1uL, bytes.size.toULong(), file) })
        } finally {
            assertEquals(0, fclose(file))
        }
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.bmaps.core.mapengine

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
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

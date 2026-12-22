/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import android.content.Context
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import bes.max.mir.MirError
import bes.max.mir.graphics.*
import bes.max.mir.graphics.MirBgfxAndroidNative as Native
import java.io.File

@Composable
internal actual fun NativeTileWindow(modifier: Modifier, change: (SurfaceTarget?) -> Unit) {
    AndroidView(factory = { RasterWindow(it, change) }, modifier = modifier, onRelease = { it.release() })
}

private class RasterWindow(context: Context, private val change: (SurfaceTarget?) -> Unit) :
    SurfaceView(context), SurfaceHolder.Callback {

    init { holder.addCallback(this) }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (!holder.surface.isValid || width !in 1..65535 || height !in 1..65535) return change(null)
        val build = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val file = File(context.noBackupFilesDir, "mir-tile-$build-fatal")
        change(SurfaceTarget(width, height, AndroidTiles(holder.surface, width, height, file)))
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = change(null)

    fun release() {
        holder.removeCallback(this)
        change(null)
    }
}

private class AndroidTiles(
    val surface: Surface, val width: Int, val height: Int, val evidence: File,
) : SurfaceDevice {
    private val vertices = QuadVertexBuffer()
    private var owner = 0L

    override fun start(): MirError? {
        if (owner != 0L) return MirError.Busy
        if (!surface.isValid) return MirError.Detached
        val out = LongArray(1)
        val denied = File(evidence.path + "-vulkan")
        if (evidence.length() > 0) {
            val previous = runCatching { evidence.bufferedReader().use { it.readLine() } }.getOrNull()
            if (previous != "vulkan") return MirError.DriverFailure
            if (!denied.exists() && !evidence.renameTo(denied)) return MirError.DriverFailure
            if (evidence.exists() && !evidence.delete()) return MirError.DriverFailure
        }
        val backends = if (denied.exists()) listOf(2) else listOf(1, 2)
        for (backend in backends) {
            val token = if (backend == 1) "vulkan" else "gles"
            when (Native.start(surface, width, height, backend, evidence.absolutePath, token, out)) {
                0 -> { owner = out[0]; return null }
                2 -> return MirError.Busy
                6, 7, 8 -> continue
                else -> return MirError.DriverFailure
            }
        }
        return MirError.DriverFailure
    }

    override fun stop(): Boolean {
        if (owner == 0L) return true
        if (Native.stop(owner) != 0) return false
        owner = 0L
        return true
    }
    override fun upload(slot: Int, image: TextureImage) =
        owner != 0L && Native.upload(owner, slot, image.width, image.height, image.rgba) == 0
    override fun submit(frame: GraphicsFrame, slots: IntArray, atlas: Long) =
        owner != 0L && Native.frame(owner, width, height, slots, vertices.pack(frame), atlas) == 0
}

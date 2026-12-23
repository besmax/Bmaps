/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Build
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import bes.max.mir.MirError
import bes.max.mir.graphics.*
import bes.max.mir.graphics.MirBgfxAndroidNative as Native
import java.io.File

@Composable
internal actual fun NativeTileWindow(modifier: Modifier, change: (SurfaceTarget?) -> Unit) {
    if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
        AndroidView(factory = { Android29Window(it, change) }, modifier = modifier, onRelease = { it.release() })
    } else {
        AndroidView(factory = { RasterWindow(it, change) }, modifier = modifier, onRelease = { it.release() })
    }
}

private class RasterWindow(context: Context, private val change: (SurfaceTarget?) -> Unit) :
    SurfaceView(context), SurfaceHolder.Callback {

    private var visible = false
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    init { holder.addCallback(this) }

    // An invisible parent can retain the holder. A hidden host must relinquish the single renderer.
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (visible == isVisible) return
        visible = isVisible
        if (!visible) change(null)
        else if (surfaceWidth > 0) change(context.target(holder.surface, surfaceWidth, surfaceHeight))
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        surfaceWidth = width
        surfaceHeight = height
        if (visible) change(context.target(holder.surface, width, height))
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = clearSurface()

    fun release() {
        holder.removeCallback(this)
        clearSurface()
    }

    private fun clearSurface() {
        surfaceWidth = 0
        surfaceHeight = 0
        change(null)
    }
}

private fun Context.target(surface: Surface, width: Int, height: Int): SurfaceTarget? {
    if (!surface.isValid || width !in 1..65535 || height !in 1..65535) return null
    val build = packageManager.getPackageInfo(packageName, 0).lastUpdateTime
    val file = File(noBackupFilesDir, "mir-tile-$build-fatal")
    return SurfaceTarget(width, height, AndroidTiles(surface, width, height, file))
}

// Android 10 can black out adjacent Compose content when composing a separate SurfaceView layer.
private class Android29Window(context: Context, private val change: (SurfaceTarget?) -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private var texture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var visible = false

    init { surfaceTextureListener = this }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        detachSurface()
        this.texture = texture
        val window = Surface(texture)
        surface = window
        if (visible) change(context.target(window, width, height))
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        if (texture === this.texture && visible) {
            surface?.let { change(context.target(it, width, height)) }
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (visible == isVisible) return
        visible = isVisible
        val window = surface ?: return
        change(if (visible) context.target(window, width, height) else null)
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        if (texture === this.texture) detachSurface()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    fun release() {
        surfaceTextureListener = null
        detachSurface()
    }

    private fun detachSurface() {
        val window = surface ?: return
        surface = null
        texture = null
        try {
            change(null)
        } finally {
            window.release()
        }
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

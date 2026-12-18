/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

class DirectActivity : ComponentActivity() {
    private val clock by lazy { Choreographer.getInstance() }
    private val dual by lazy { intent.getBooleanExtra("dual", false) }
    private val raster by lazy { !dual && intent.getBooleanExtra("raster", false) }
    private val validate by lazy { intent.getBooleanExtra("validation", false) }
    private val first = Viewport("direct")
    private val second = Viewport("second")
    private var showSecond by mutableStateOf(true)
    private var stage = Stage.Initial
    private var originalHeight = 0
    private var lossGeneration = 0L

    private enum class Stage { Initial, Resize, Detach, Reattach, Recover, Done }

    private external fun startNative(surface: Surface, validate: Boolean, raster: Boolean): Long
    private external fun generationNative(): Long
    private external fun frameNative(handle: Long, generation: Long, inject: Boolean): Int
    private external fun stopNative(handle: Long)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            System.loadLibrary("mir_direct")
        } catch (_: UnsatisfiedLinkError) {
            Log.e("MirDirect", "Direct sample unavailable")
            finish()
            return
        }
        setContent {
            Column(Modifier.fillMaxSize()) {
                val pane = Modifier.fillMaxWidth().weight(1f)
                AndroidView(factory = { first.create(it) }, modifier = pane)
                if (dual) {
                    if (showSecond) AndroidView(factory = { second.create(it) }, modifier = pane)
                    else Spacer(pane)
                }
            }
        }
    }

    private fun advance() {
        when (stage) {
            Stage.Initial -> if (first.frames >= 20 && second.frames >= 20) {
                originalHeight = second.height
                stage = Stage.Resize
                second.holder?.setFixedSize(second.width, originalHeight * 3 / 4)
            }
            Stage.Resize -> if (second.height != originalHeight && second.frames >= 10) {
                Log.i("MirDirect", "resized=$originalHeight->${second.height}")
                stage = Stage.Detach
                showSecond = false
            }
            Stage.Detach -> if (second.handle == 0L) {
                Log.i("MirDirect", "detached peerFrames=${first.frames}")
                stage = Stage.Reattach
                showSecond = true
            }
            Stage.Reattach -> if (second.frames >= 20 && first.frames > 0) {
                lossGeneration = generationNative()
                Log.i("MirDirect", "reattached=${second.handle} injecting loss generation=$lossGeneration")
                stage = Stage.Recover
                first.inject = true
            }
            Stage.Recover -> if (first.generation > lossGeneration && second.generation == first.generation &&
                first.frames >= 120 && second.frames >= 120
            ) {
                stage = Stage.Done
                Log.i("MirDirect", "dual recovered generation=${first.generation} submitted=${first.frames},${second.frames}")
            }
            Stage.Done -> Unit
        }
    }

    private inner class Viewport(val name: String) : SurfaceHolder.Callback, Choreographer.FrameCallback {
        var handle = 0L
        var generation = 0L
        var frames = 0
        var holder: SurfaceHolder? = null
        var width = 0
        var height = 0
        var inject = false
        private var scheduled = 0L
        private var attempts = 0

        fun create(context: Context) = SurfaceView(context).apply {
            this.holder.addCallback(this@Viewport)
        }

        override fun surfaceCreated(holder: SurfaceHolder) = Unit

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            closeScene()
            if (width <= 0 || height <= 0) return
            val token = startNative(holder.surface, validate, raster)
            if (token <= 0L) {
                Log.e("MirDirect", "start failed result=$token view=$name")
                return
            }
            this.holder = holder
            this.width = width
            this.height = height
            handle = token
            attempts = 0
            Log.i(
                "MirDirect",
                "implementation=Direct backend=Vulkan validation=$validate size=${width}x$height " +
                    "view=$name token=$token raster=$raster",
            )
            schedule()
        }

        private fun schedule() {
            scheduled = generationNative()
            clock.postFrameCallback(this)
        }

        override fun doFrame(frameTimeNanos: Long) {
            if (handle == 0L) return
            if (++attempts > 600) {
                Log.e("MirDirect", "timeout view=$name stage=$stage")
                closeScene()
                return
            }
            val result = frameNative(handle, scheduled, inject)
            inject = false
            when (result) {
                0 -> {
                    if (generation != scheduled) {
                        generation = scheduled
                        frames = 0
                        Log.i("MirDirect", "view=$name generation=$generation")
                    }
                    frames++
                    if (dual) advance()
                }
                1, 2 -> Unit // VK_NOT_READY or VK_TIMEOUT
                else -> {
                    Log.e("MirDirect", "frame stopped result=$result view=$name")
                    closeScene()
                    return
                }
            }
            if (frames < 120 || (dual && stage != Stage.Done)) schedule()
            else {
                Log.i("MirDirect", "submitted=$frames view=$name")
                if (intent.getBooleanExtra("capture", false)) {
                    holder?.let { captureFrame(it.surface, width, height, handle) }
                }
            }
        }

        fun closeScene() {
            if (handle == 0L) return
            clock.removeFrameCallback(this)
            stopNative(handle)
            handle = 0L
            holder = null
            Log.i("MirDirect", "stopped frames=$frames view=$name")
            frames = 0
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            if (this.holder === holder) closeScene()
        }

        private fun captureFrame(surface: Surface, width: Int, height: Int, token: Long) {
            val capturedGeneration = generation
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(surface, bitmap, { result ->
                if (result == PixelCopy.SUCCESS && handle == token && capturedGeneration == generationNative()) {
                    Thread {
                        try {
                            val saved = cacheDir.resolve("$name.png").outputStream().use {
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                            }
                            Log.i("MirDirect", "capture=$saved")
                        } finally {
                            bitmap.recycle()
                        }
                    }.start()
                } else {
                    bitmap.recycle()
                    Log.e("MirDirect", "capture failed result=$result")
                }
            }, Handler(Looper.getMainLooper()))
        }
    }

    override fun onDestroy() {
        first.closeScene()
        second.closeScene()
        super.onDestroy()
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

class DirectActivity : ComponentActivity(), SurfaceHolder.Callback, Choreographer.FrameCallback {
    private var handle = 0L
    private var frames = 0
    private var capture: (() -> Unit)? = null
    private val clock by lazy { Choreographer.getInstance() }
    private external fun startNative(surface: Surface, validate: Boolean): Long
    private external fun frameNative(handle: Long): Int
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
            AndroidView(
                factory = { SurfaceView(it).apply { holder.addCallback(this@DirectActivity) } },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        closeScene()
        if (width <= 0 || height <= 0) return
        val validate = intent.getBooleanExtra("validation", false)
        val token = startNative(holder.surface, validate)
        if (token <= 0L) {
            Log.e("MirDirect", "start failed result=$token")
            return
        }
        handle = token
        frames = 0
        if (intent.getBooleanExtra("capture", false)) {
            capture = { captureFrame(holder.surface, width, height, token) }
        }
        Log.i("MirDirect", "implementation=Direct backend=Vulkan validation=$validate size=${width}x$height")
        clock.postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (handle == 0L) return
        when (val result = frameNative(handle)) {
            0 -> frames++
            2 -> Unit // VK_TIMEOUT
            else -> {
                Log.e("MirDirect", "frame stopped result=$result")
                closeScene()
                return
            }
        }
        if (frames < 120) clock.postFrameCallback(this)
        else {
            Log.i("MirDirect", "submitted=$frames")
            capture?.invoke()
            capture = null
        }
    }

    private fun captureFrame(surface: Surface, width: Int, height: Int, token: Long) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(surface, bitmap, { result ->
            if (result == PixelCopy.SUCCESS && handle == token) {
                Thread {
                    try {
                        val saved = cacheDir.resolve("direct.png").outputStream().use {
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

    private fun closeScene() {
        if (handle == 0L) return
        capture = null
        clock.removeFrameCallback(this)
        stopNative(handle)
        handle = 0L
        Log.i("MirDirect", "stopped frames=$frames")
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = closeScene()

    override fun onDestroy() {
        closeScene()
        super.onDestroy()
    }
}

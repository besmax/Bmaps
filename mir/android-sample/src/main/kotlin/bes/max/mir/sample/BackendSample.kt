/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.content.Context
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.viewinterop.AndroidView

internal object BackendNative {
    init { System.loadLibrary("mir") }

    external fun start(mode: Int, inject: Boolean, surface: Surface, width: Int, height: Int, owner: LongArray): String
    external fun resize(owner: Long, width: Int, height: Int): Int
    external fun frame(owner: Long): Int
    external fun stop(owner: Long): Int
}

@Composable
internal fun BackendSample(options: BackendOptions) {
    var diagnostic by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        BasicText(diagnostic, style = TextStyle(color = Color.White))
        AndroidView(
            factory = { context ->
                BackendView(context, options) {
                    diagnostic = it
                    Log.i("MirBackend", it)
                }
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
            onRelease = { it.dispose() },
            update = {},
        )
    }
}

private class BackendView(context: Context, options: BackendOptions, report: (String) -> Unit) :
    SurfaceView(context), SurfaceHolder.Callback, Runnable {

    private val controller = BackendSurfaceController<Surface>(
        start = { surface, width, height ->
            val owner = LongArray(1)
            report(BackendNative.start(options.mode, options.injectFailure, surface, width, height, owner))
            owner[0]
        },
        resize = BackendNative::resize,
        frame = BackendNative::frame,
        stop = { owner ->
            val code = BackendNative.stop(owner)
            if (code != 0) report("stop failed ($code)")
        },
        failure = { stage, code -> report("$stage failed ($code)") },
    )

    init { holder.addCallback(this) }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        removeCallbacks(this)
        controller.changed(holder.surface, width, height)
        postOnAnimation(this)
    }

    override fun run() {
        if (controller.draw()) postOnAnimation(this)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        removeCallbacks(this)
        controller.destroyed()
    }

    fun dispose() {
        holder.removeCallback(this)
        surfaceDestroyed(holder)
    }
}

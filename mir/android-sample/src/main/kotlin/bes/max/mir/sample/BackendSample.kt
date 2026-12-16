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

@Composable
internal fun BackendSample(host: AndroidRendererHost, options: BackendOptions, useSafeRenderer: () -> Unit) {
    var diagnostic by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        BasicText(diagnostic, style = TextStyle(color = Color.White))
        AndroidView(
            factory = { context ->
                BackendView(context, options, SurfaceDriver(host, useSafeRenderer) {
                    diagnostic = it
                    Log.i("MirBackend", it)
                })
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
            onRelease = { it.dispose() },
            update = {},
        )
    }
}

private class BackendView(context: Context, options: BackendOptions, driver: SurfaceDriver) :
    SurfaceView(context), SurfaceHolder.Callback, Runnable {

    private val controller = BackendSurfaceController<Surface>(
        start = { surface, width, height -> driver.start(surface, width, height, options) },
        resize = driver::resize,
        frame = driver::frame,
        stop = { owner ->
            val code = driver.stop(owner)
            if (code != 0) driver.failure("stop", code)
        },
        failure = driver::failure,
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

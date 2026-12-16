/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.os.Bundle
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

class ProbeActivity : ComponentActivity(), Choreographer.FrameCallback {
    private var probe: ClearProbeRun<Surface>? = null
    private val timeout = Runnable {
        Log.e(ProbeLog, "Timed out waiting for probe completion")
        closeProbe()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val action = clearProbeAction(savedInstanceState)
        if (action == null) {
            finish()
            return
        }
        Log.i(ProbeLog, "action=${action.extra} pid=${android.os.Process.myPid()}")
        val driver = AndroidProbeDriver(filesDir)
        driver.inspect()
        if (action == ClearProbeAction.INSPECT) {
            finish()
            return
        }

        probe = ClearProbeRun(action, driver)
        setContent { ProbeWindows(action.windowCount, ::callback) }
        window.decorView.postDelayed(timeout, 15_000)
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun callback(index: Int) = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) = Unit

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            if (holder.surface.isValid) {
                probe?.available(index, holder.surface, width, height)
            } else {
                closeProbe()
            }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) = closeProbe()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (probe?.tick() == true) {
            Choreographer.getInstance().postFrameCallback(this)
        } else {
            closeProbe()
        }
    }

    override fun onPause() {
        closeProbe()
        super.onPause()
    }

    private fun closeProbe() {
        val active = probe ?: return
        probe = null
        window.decorView.removeCallbacks(timeout)
        Choreographer.getInstance().removeFrameCallback(this)
        active.cancel()
        finish()
    }
}

@Composable
private fun ProbeWindows(count: Int, callback: (Int) -> SurfaceHolder.Callback) {
    Column(Modifier.fillMaxSize()) {
        repeat(count) { index ->
            ProbeWindow(Modifier.fillMaxWidth().weight(1f)) { callback(index) }
        }
    }
}

@Composable
private fun ProbeWindow(modifier: Modifier, callback: () -> SurfaceHolder.Callback) {
    AndroidView(
        modifier = modifier,
        factory = { context -> SurfaceView(context).apply { holder.addCallback(callback()) } },
    )
}

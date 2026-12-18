/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import bes.max.mir.recovery.RendererStop

class MainActivity : ComponentActivity() {
    private var safe by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val host = rendererHost ?: AndroidRendererHost.open(noBackupFilesDir) { fatal ->
            openAndroidRendererRecovery(applicationContext, fatal)
        }.also {
            rendererHost = it
            it.recovery?.crash?.let { crash -> Log.i("MirBackend", "restart $crash") }
        }
        retryRuntimeStop(host)
        val allowed = host.allowBgfx(intent.getStringExtra("m26"), freshLaunch(savedInstanceState))
        if (!allowed) safe = true
        if (safe) Log.i("MirBackend", "selected=Canvas manualSafe=${host.recovery?.manualSafe}")
        val action = if (allowed && host.canLaunchProbe) clearProbeAction(savedInstanceState) else null
        if (action != null) {
            startActivity(
                Intent().setClassName(this, "bes.max.mir.sample.ProbeActivity")
                    .putExtra("m19", action.extra),
            )
            finish()
            return
        }
        val lab = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
            intent.getStringExtra("path") == "lab"
        val probe = m27Launch(
            intent.getStringExtra("m27"),
            intent.getStringExtra("motion"),
            applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            intent.getStringExtra("path"),
        )
        val dual = dualRequested(intent.getStringExtra("m25"))
        val backend = BackendOptions.parse(
            intent.getStringExtra("m23"),
            applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            intent.getBooleanExtra("m23_fail_vulkan_init", false),
        )
        val startInProbe = intent.getBooleanExtra("probe", false)
        setContentView(ComposeView(this).apply {
            setContent {
                when {
                    safe -> SampleModes(false)
                    lab -> MarkerLab()
                    probe != null -> M27Sample(host, probe) { safe = true }
                    dual -> DualSample(host) { safe = true }
                    backend != null -> BackendSample(host, backend) { safe = true }
                    else -> SampleModes(startInProbe)
                }
            }
        })
    }

    override fun onRestart() {
        super.onRestart()
        rendererHost?.let(::retryRuntimeStop)
    }

    private fun retryRuntimeStop(host: AndroidRendererHost) {
        when (host.retryRuntimeStop()) {
            RendererStop.Exhausted, RendererStop.StorageFailure -> safe = true
            RendererStop.Busy -> Log.w("MirBackend", "Renderer teardown still pending")
            else -> Unit
        }
    }

    private companion object {
        var rendererHost: AndroidRendererHost? = null
    }
}

private fun ComponentActivity.freshLaunch(savedState: Bundle?) =
    savedState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0

internal fun ComponentActivity.clearProbeAction(savedState: Bundle?): ClearProbeAction? =
    ClearProbeAction.parse(
        extra = intent.getStringExtra("m19"),
        debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
        fresh = freshLaunch(savedState),
    )

@Composable
private fun SampleModes(startInProbe: Boolean) {
    var probe by rememberSaveable { mutableStateOf(startInProbe) }
    Column(Modifier.fillMaxSize().background(Color(0xff263949)).safeDrawingPadding()) {
        BasicText(
            text = stringResource(if (probe) R.string.interactive_sample else R.string.compare_surfaces),
            modifier = Modifier.clickable(role = Role.Button) { probe = !probe }.padding(16.dp),
            style = TextStyle(color = Color.White),
        )
        Box(Modifier.weight(1f)) {
            if (probe) {
                ProbeHost { alternate, frame, modifier -> ProbeSurface(alternate, frame, modifier) }
            } else {
                AndroidInteractiveSample(stringResource(R.string.exit_sample), stringResource(R.string.reopen_sample))
            }
        }
    }
}

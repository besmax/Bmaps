/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlin.time.TimeSource

internal class LabLive {
    private val origin = TimeSource.Monotonic.markNow()
    private var requested = 0L
    private var pending: ThumbnailKey? = null
    var latencyNanos: Long? = null
        private set
    var rasterNanos = 0L
        private set
    var superseded = 0L
        private set

    fun now() = origin.elapsedNow().inWholeNanoseconds

    fun change(gallery: LabGallery<*>, now: Long) {
        if (pending != null) superseded++
        requested = now
        pending = gallery.refresh()
    }

    fun <T> raster(clock: () -> Long, create: () -> T): T {
        val start = clock()
        val pixels = create()
        rasterNanos = clock() - start
        return pixels
    }

    fun drawn(key: ThumbnailKey, now: Long) {
        if (pending != key) return
        latencyNanos = now - requested
        pending = null
    }
}

@Composable
internal fun LabLiveControls(gallery: LabGallery<*>, live: LabLive) {
    var running by remember { mutableStateOf(false) }
    fun change() {
        live.change(gallery, live.now())
        if (!gallery.expanded) gallery.toggle()
    }
    LaunchedEffect(gallery, running) {
        if (running) {
            change()
            while (true) {
                delay(500)
                live.change(gallery, live.now())
            }
        }
    }
    LabControls {
        LabButton("Repaint " + (gallery.selected ?: "Peak"), ::change)
        LabButton(if (running) "Stop" else "Live 2 Hz") { running = !running }
        LabButton("Next photo", gallery::nextPhoto)
    }
}

@Composable
internal fun LabTiming(live: LabLive) {
    var timing by remember(live) { mutableStateOf(live.summary()) }
    LaunchedEffect(live) {
        while (true) {
            delay(200)
            timing = live.summary()
        }
    }
    LabText(timing)
}

private fun LabLive.summary(): String {
    val latency = latencyNanos?.let { "${it / 1000} µs" } ?: "—"
    return "Raster ${rasterNanos / 1000} µs   ·   Request → draw $latency   ·   Skipped $superseded"
}

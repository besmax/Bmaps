/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal data class LabStats(val recompositions: Long, val propertyUpdates: Long, val fills: Long, val screenRecompositions: Long)

internal class LabDriver {
    var compose by mutableStateOf(false)
        private set
    var recompositions = 0L
        private set
    var propertyUpdates = 0L
        private set
    private var last: MarkerPose? = null

    private var screens = 0L

    fun screenCommitted() {
        screens++
    }

    fun switch(pin: LabPin) {
        compose = !compose
        pin.resume()
    }

    fun sample(pin: LabPin, ms: Int, composeProgress: Float) {
        pin.sample(ms, if (compose) composeProgress else null)
    }

    fun committed(pose: MarkerPose) {
        last?.let {
            recompositions++
            if (it.scale != pose.scale) propertyUpdates++
            if (it.opacity != pose.opacity) propertyUpdates++
        }
        last = pose
    }

    fun stats(fills: Long) = LabStats(recompositions, propertyUpdates, fills, (screens - 1).coerceAtLeast(0))
}

@Composable
internal fun AnimatePin(pin: LabPin, driver: LabDriver) {
    LaunchedEffect(pin, pin.flight) {
        val flight = pin.flight
        if (driver.compose) {
            animate(0f, 1f, animationSpec = tween(FlightMs, easing = LinearEasing)) { progress, _ ->
                if (flight == pin.flight) {
                    driver.sample(pin, (progress * FlightMs).roundToInt(), FastOutSlowInEasing.transform(progress))
                }
            }
        } else {
            val start = withFrameNanos { it }
            do {
                val elapsed = withFrameNanos { ((it - start) / 1_000_000).toInt() }
                if (flight != pin.flight) break
                driver.sample(pin, elapsed, 0f)
            } while (elapsed < FlightMs)
        }
    }
}

@Composable
internal fun LabCounters(driver: LabDriver, gallery: LabGallery<*>) {
    var stats by remember(driver, gallery) { mutableStateOf(driver.stats(gallery.fills)) }
    LaunchedEffect(driver, gallery) {
        while (true) {
            delay(200)
            stats = driver.stats(gallery.fills)
        }
    }
    LabText("Screen ${stats.screenRecompositions}   ·   Pin ${stats.recompositions}   ·   Scale/α updates ${stats.propertyUpdates}   ·   Fills ${stats.fills}")
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import androidx.compose.runtime.*
import androidx.compose.ui.MotionDurationScale
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationHit
import kotlin.time.TimeSource

internal class ViewerHybridMotion {
    private var owners = emptyMap<String, String?>()
    private val starts = mutableMapOf<String, Long>()

    fun snapshot() = ViewerHybridMotion().also {
        it.owners = owners
        it.starts.putAll(starts)
    }

    fun update(next: Map<String, String?>, now: Long, reduced: Boolean) {
        if (reduced) starts.clear() else {
            if (starts.isNotEmpty()) starts.keys.retainAll(next.values.filterNotNull().toSet())
            for ((member, owner) in next) {
                if (owner == null || member !in owners || owners[member] == owner) continue
                starts.getOrPut(owner) { now }
            }
        }
        owners = next
    }

    fun weights(now: Long): Map<String, Float> {
        starts.entries.removeAll { now - it.value >= 160 }
        return starts.mapValues { (_, start) ->
            val left = 1f - (now - start).coerceAtLeast(0) / 160f
            1f - .24f * left * left
        }
    }
}

internal fun viewerHybridFrame(markers: List<MapMarker>, weights: Map<String, Float>): List<MapMarker> {
    if (weights.isEmpty()) return markers
    return markers.map { marker ->
        val weight = weights[marker.id] ?: return@map marker
        val art = marker.artwork ?: return@map marker
        if (!marker.gpu) return@map marker
        marker.copy(artwork = art.copy(pose = art.pose.copy(opacity = art.pose.opacity * weight)))
    }
}

private class ViewerMotionState(var motion: ViewerHybridMotion = ViewerHybridMotion())

@Composable
internal fun viewerHybridMarkers(markers: List<MapMarker>, targets: Map<String, AnnotationHit>): List<MapMarker> {
    val owners = remember(markers, targets) {
        buildMap {
            for (marker in markers) {
                val nativeOwner = marker.id.takeIf { marker.gpu && marker.artwork != null }
                when (val hit = targets[marker.id]) {
                    is AnnotationHit.Cluster -> for (id in hit.ids) put(id, nativeOwner)
                    is AnnotationHit.Object -> put(hit.id, nativeOwner)
                    else -> Unit
                }
            }
        }
    }
    val committed = remember { ViewerMotionState() }
    val clock = remember { TimeSource.Monotonic.markNow() }
    val reduced = (rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) <= 0f
    // Compose can abandon an in-progress composition. Only commit the handoff after successful application.
    val start = remember(owners, reduced) { clock.elapsedNow().inWholeMilliseconds }
    val motion = remember(owners, reduced) {
        committed.motion.snapshot().apply { update(owners, start, reduced) }
    }
    SideEffect { committed.motion = motion }
    var weights by remember(motion) { mutableStateOf(motion.weights(start)) }
    LaunchedEffect(motion) {
        while (weights.isNotEmpty()) {
            withFrameNanos { weights = motion.weights(clock.elapsedNow().inWholeMilliseconds) }
        }
    }
    return remember(markers, weights) { viewerHybridFrame(markers, weights) }
}

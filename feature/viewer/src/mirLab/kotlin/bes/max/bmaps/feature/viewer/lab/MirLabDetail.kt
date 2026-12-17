/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.mir.*
import kotlin.math.roundToInt

internal fun MapPoint.screen(window: MapWindow, size: IntSize) = ClusterPoint(
    (x - window.left) * size.width / (window.right - window.left),
    (y - window.top) * size.height / (window.bottom - window.top),
)

internal fun LabGroup.expansion(
    mode: ClusterExpansionMode, window: MapWindow, size: IntSize, unit: Float, scale: Double, maximum: Double,
): ClusterExpansion = ClusterExpansionPolicy(mode, minSpacingPx = 56.0 * unit, edgePaddingPx = 28.0 * unit,
    splitThresholdPx = separationPx.toDouble())
    .plan(center.screen(window, size), ids.size, radiusPx.toDouble(), scale, maximum,
        size.width.toDouble(), size.height.toDouble())

internal fun MirLabObject.detailIcon(detail: ClusterLod, automatic: Boolean): String? {
    if (kind == MirLabKind.TRACK_CURSOR || kind == MirLabKind.EDIT_HANDLE) return null
    if (automatic && kind != MirLabKind.POINT && kind != MirLabKind.CLUSTER_MEMBER) return null
    return when (detail) {
        ClusterLod.DOT -> "dot"
        ClusterLod.ICON -> "pin"
        ClusterLod.DETAIL -> null
    }
}

internal fun MirLabVisible.visualKey(item: MirLabObject) = group(item.id)?.key ?: item.id.toLong()

internal fun MirLabVisible.originsFrom(old: MirLabVisible): Map<Long, ClusterPoint> {
    val result = mutableMapOf<Long, ClusterPoint>()
    for (item in objects) {
        val key = visualKey(item)
        if (old.group(item.id)?.key == key) continue
        for (id in old.clusterCounts.keys) {
            val parent = old.group(id) ?: continue
            if (parent.ids.binarySearch(item.id) >= 0) {
                result[key] = ClusterPoint(parent.center.x, parent.center.y)
                break
            }
        }
    }
    return result
}

internal class LabSpider(val group: LabGroup, val origin: ClusterPoint, val positions: List<ClusterPoint>)

@Composable
internal fun SpiderOverlay(spider: LabSpider, select: (Int) -> Unit) {
    val progress = remember(spider) { Animatable(0f) }
    LaunchedEffect(spider) { progress.animateTo(1f) }
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize().zIndex(1f)) {
        val from = Offset(spider.origin.x.toFloat(), spider.origin.y.toFloat())
        for (item in spider.positions) {
            val end = Offset(item.x.toFloat(), item.y.toFloat())
            drawLine(color, from, from + (end - from) * progress.value, 2.dp.toPx())
        }
    }
    spider.positions.forEachIndexed { index, point ->
        val id = spider.group.ids[index]
        SpiderMember(id, spider.origin, point, progress.value) { select(id) }
    }
}

@Composable
private fun SpiderMember(id: Int, origin: ClusterPoint, point: ClusterPoint, fraction: Float, select: () -> Unit) {
    FilledIconButton(select, Modifier.offset {
        val offset = 24.dp.roundToPx()
        IntOffset((origin.x + (point.x - origin.x) * fraction).roundToInt() - offset,
            (origin.y + (point.y - origin.y) * fraction).roundToInt() - offset)
    }.size(48.dp).graphicsLayer { alpha = fraction }, shape = CircleShape) {
        Text(id.toString(), style = MaterialTheme.typography.labelSmall)
    }
}

internal fun MirLabVisible.posed(
    poses: Map<Long, ClusterPose>, origins: Map<Long, ClusterPoint>,
): MirLabVisible {
    if (poses.isEmpty() && origins.isEmpty()) return this
    return copy(objects = objects.map { item ->
        val key = visualKey(item)
        val point = poses[key]?.point ?: origins[key] ?: return@map item
        item.copy(position = MapPoint(point.x, point.y))
    })
}

private class LabMotion {
    val transition = ClusterTransition<Long>()
    val clock = kotlin.time.TimeSource.Monotonic.markNow()
    var previous: MirLabVisible? = null
    fun now() = clock.elapsedNow().inWholeMilliseconds
}

@Composable
internal fun animatedClusters(frame: MirLabVisible, window: MapWindow?, size: IntSize): MirLabVisible {
    val motion = remember { LabMotion() }
    var poses by remember { mutableStateOf(emptyMap<Long, ClusterPose>()) }
    val targets = remember(frame) {
        frame.objects.associate {
            frame.visualKey(it) to ClusterPose(ClusterPoint(it.position.x, it.position.y))
        }
    }
    val origins = remember(targets) { motion.previous?.let { frame.originsFrom(it) }.orEmpty() }
    var pending by remember(targets) { mutableStateOf(true) }
    LaunchedEffect(targets) {
        val exits = motion.previous?.originsFrom(frame).orEmpty()
        motion.previous = frame
        val start = motion.now()
        motion.transition.retarget(targets, start, origins, exits)
        poses = motion.transition.sample(start)
        pending = false
        while (motion.transition.isRunning) {
            poses = withFrameNanos { motion.transition.sample(motion.now()) }
        }
        poses = emptyMap()
    }
    if (window != null && poses.isNotEmpty()) {
        val color = MaterialTheme.colorScheme.primary
        Canvas(Modifier.fillMaxSize().zIndex(1f)) {
            for ((key, pose) in poses) {
                if (key in targets) continue
                val point = MapPoint(pose.point.x, pose.point.y).screen(window, size)
                drawCircle(color, 12.dp.toPx() * pose.scale.toFloat(),
                    Offset(point.x.toFloat(), point.y.toFloat()), alpha = pose.opacity.toFloat())
            }
        }
    }
    return frame.posed(poses, if (pending) origins else emptyMap())
}

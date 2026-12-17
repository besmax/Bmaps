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
    Canvas(Modifier.fillMaxSize()) {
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

internal data class LabDetail(val level: ClusterLod, val automatic: Boolean)

internal data class LabMarkerPose(val position: MapPoint, val scale: Float, val opacity: Float)

internal class LabMarkerMotion {
    private val transition = ClusterTransition<Int>()
    private var previous: MirLabVisible? = null
    private var detail: LabDetail? = null
    private var targets = emptyMap<Int, ClusterPose>()
    private var sampleTime: Long? = null
    private var lastSample = emptyMap<Int, LabMarkerPose>()
    val isRunning get() = transition.isRunning

    fun retarget(
        frame: MirLabVisible, next: LabDetail, now: Long, reducedMotion: Boolean = false, bulk: Boolean = false,
    ) {
        val old = previous
        val before = detail
        if (old === frame && next == before && !(reducedMotion && isRunning)) return
        sampleTime = null
        lastSample = emptyMap()
        targets = frame.destinations(next)
        val displayed = transition.sample(now)
        val origins = mutableMapOf<Int, ClusterPoint>()
        val exits = mutableMapOf<Int, ClusterPoint>()
        if (old != null && !reducedMotion && !bulk) {
            for (item in frame.objects) {
                if (item.id in displayed) continue
                val parent = old.parentOf(item.id)
                val origin = parent?.let { displayed[it]?.point }
                    ?: frame.group(item.id)?.ids?.firstNotNullOfOrNull { displayed[it]?.point }
                if (origin != null) origins[item.id] = origin
            }
            for (item in old.objects) {
                if (item.id in targets) continue
                val parent = frame.parentOf(item.id) ?: continue
                val center = frame.group(parent)?.center ?: continue
                exits[item.id] = ClusterPoint(center.x, center.y)
            }
        }
        if (bulk && before != null && !reducedMotion) {
            // A new viewport sample may contain IDs that were outside the last detail change.
            val start = frame.destinations(before).mapValues { (id, pose) -> displayed[id] ?: pose }
            transition.retarget(start, now, reducedMotion = true)
        }
        transition.retarget(targets, now, origins, exits, reducedMotion, animateExits = exits.isNotEmpty())
        previous = frame
        detail = next
    }

    fun sample(now: Long): Map<Int, LabMarkerPose> {
        if (sampleTime == now) return lastSample
        val poses = transition.sample(now)
        if (!isRunning) {
            lastSample = emptyMap()
            return lastSample
        }
        // Exits exist only for rapid reversal. A merging badge follows its representative member.
        sampleTime = now
        lastSample = buildMap {
            for ((id, target) in targets) {
                val pose = poses[id] ?: continue
                if (pose == target) continue
                val ratio = (pose.scale / target.scale).toFloat().coerceIn(.35f, 1.6f)
                val alpha = (pose.opacity * (1 - kotlin.math.abs(pose.scale - target.scale) * .75))
                    .toFloat().coerceIn(.3f, 1f)
                put(id, LabMarkerPose(MapPoint(pose.point.x, pose.point.y), ratio, alpha))
            }
        }
        return lastSample
    }

    private fun MirLabVisible.parentOf(id: Int) =
        clusterCounts.keys.firstOrNull { anchor -> group(anchor)?.ids?.binarySearch(id)?.let { it >= 0 } == true }

    private fun MirLabVisible.destinations(detail: LabDetail) = buildMap {
        for (item in objects) {
            if (item.kind == MirLabKind.TRACK_CURSOR || item.kind == MirLabKind.EDIT_HANDLE) continue
            val size = if (item.id in clusterCounts) 1.15 else when (item.detailIcon(detail.level, detail.automatic)) {
                "dot" -> .5
                "pin" -> .8
                else -> 1.0
            }
            put(item.id, ClusterPose(ClusterPoint(item.position.x, item.position.y), size))
        }
    }
}

// Sample once at a detail boundary. Keep the full bulk layer indexed between animation ticks.
internal fun MirLabVisible.bulkMotionFrame(window: MapWindow?): MirLabVisible {
    // Showcase cards and photos precede the points in the catalog but draw above them.
    val special = objects.takeWhile { it.kind != MirLabKind.POINT }
    val frontToBack = special.asSequence() + objects.asReversed().asSequence().take(objects.size - special.size)
    val candidates = if (window == null) emptyList() else frontToBack.filter {
        it.position.x in window.left..window.right && it.position.y in window.top..window.bottom
    }.take(10_000).toList()
    return MirLabVisible(candidates, emptyMap(), candidates.size, 0)
}

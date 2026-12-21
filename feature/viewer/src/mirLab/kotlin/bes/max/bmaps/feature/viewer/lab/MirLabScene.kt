/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import kotlin.math.abs

enum class MirLabPreset(val id: String) {
    SHOWCASE("showcase"),
    RASTER_ONLY("raster-only"),
    DENSE_POINTS("dense-points"),
    ANIMATED_CARDS("animated-cards"),
    HYBRID_SELECTION("hybrid-selection"),
    PHOTOS("photos"),
    CLUSTERS("clusters"),
    TRACK("track"),
    EDITING("editing"),
}

enum class MirLabDensity(val count: Int) {
    N100(100), N1K(1_000), N10K(10_000), N50K(50_000), N100K(100_000),
}

enum class MirLabKind { POINT, CARD, HYBRID, PHOTO, CLUSTER_MEMBER, TRACK_CURSOR, TRACK_VERTEX, EDIT_HANDLE }

data class MirLabObject(
    val id: Int,
    val position: MapPoint,
    val kind: MirLabKind,
    val phase: Double,
    val groupId: Int?,
    /** Logical photo ordinal. Both adapters map it into the same ordered manifest. */
    val photoIndex: Int?,
)

/** Package-local normalized center and fractional zoom above the lowest source level. */
data class MirLabPose(val center: MapPoint, val zoom: Double)

data class MirLabPlayback(
    val elapsedMillis: Long = 0,
    val paused: Boolean = false,
    val selectedId: Int? = null,
    val expandedId: Int? = null,
) {
    init { require(elapsedMillis in 0 until MirLabScene.PERIOD_MILLIS) }

    fun advanceBy(deltaMillis: Long): MirLabPlayback {
        require(deltaMillis >= 0)
        if (paused) return this
        val period = MirLabScene.PERIOD_MILLIS
        return copy(elapsedMillis = (elapsedMillis + deltaMillis % period) % period)
    }
}

class MirLabScene(
    val seed: Long,
    val preset: MirLabPreset,
    val density: MirLabDensity,
    route: List<MapPoint> = DEFAULT_ROUTE,
    val animatePositions: Boolean = true,
    cursorOnly: Boolean = false,
    val sourceGeometry: bes.max.mir.PathGeometry? = null,
) {
    val route: List<MapPoint> = route.toList()
    val objectCount = when {
        preset == MirLabPreset.RASTER_ONLY -> 0
        preset == MirLabPreset.TRACK && cursorOnly -> 1
        else -> density.count
    }

    private val baseX = DoubleArray(objectCount)
    private val baseY = DoubleArray(objectCount)
    private val cellHeads = IntArray(GRID_SIZE * GRID_SIZE) { -1 }
    private val nextInCell = IntArray(objectCount)
    private val motionRadius = if (!animatePositions) 0.0 else when (preset) {
        MirLabPreset.ANIMATED_CARDS, MirLabPreset.HYBRID_SELECTION -> .006
        MirLabPreset.PHOTOS, MirLabPreset.CLUSTERS -> .002
        else -> 0.0
    }

    init {
        require(this.route.size >= 2 && this.route.all { it.isValid })
        for (id in 0 until objectCount) {
            val point = basePosition(id)
            baseX[id] = point.x
            baseY[id] = point.y
            // The cursor can cross the entire route. Query it separately from the bounded movers.
            if (preset == MirLabPreset.TRACK && id == 0) continue
            val cell = cell(point.y) * GRID_SIZE + cell(point.x)
            nextInCell[id] = cellHeads[cell]
            cellHeads[cell] = id
        }
    }

    fun objectById(id: Int, elapsedMillis: Long): MirLabObject? {
        if (id !in 0 until objectCount) return null
        val phase = phase(id, replayTime(elapsedMillis))
        return sample(id, position(id, phase), phase)
    }

    /** Half-open package-local window. Results are ordered by ID, including at the stress densities. */
    fun query(window: MapWindow, elapsedMillis: Long): List<MirLabObject> {
        val time = replayTime(elapsedMillis)
        if (objectCount == 0 || !(window.left < window.right && window.top < window.bottom) ||
            window.right <= 0 || window.bottom <= 0 || window.left > 1 || window.top > 1) return emptyList()

        val result = mutableListOf<MirLabObject>()
        fun collect(id: Int) {
            val phase = phase(id, time)
            val p = position(id, phase)
            if (p.x >= window.left && p.x < window.right && p.y >= window.top && p.y < window.bottom) {
                result.add(sample(id, p, phase))
            }
        }
        if (window.left <= 0 && window.top <= 0 && window.right >= 1 && window.bottom >= 1) {
            for (id in 0 until objectCount) collect(id)
            return result
        }

        if (preset == MirLabPreset.TRACK) collect(0)
        val columns = cell(window.left - motionRadius)..cell(window.right + motionRadius)
        val rows = cell(window.top - motionRadius)..cell(window.bottom + motionRadius)
        for (row in rows) for (column in columns) {
            var id = cellHeads[row * GRID_SIZE + column]
            while (id >= 0) {
                collect(id)
                id = nextInCell[id]
            }
        }
        result.sortBy { it.id }
        return result
    }

    fun cameraAt(elapsedMillis: Long): MirLabPose {
        val leg = replayTime(elapsedMillis) * CAMERA_TRACK.size
        val index = leg.toInt()
        val from = CAMERA_TRACK[index]
        val to = CAMERA_TRACK[(index + 1) % CAMERA_TRACK.size]
        val fraction = leg - index
        return MirLabPose(interpolate(from.center, to.center, fraction), from.zoom + (to.zoom - from.zoom) * fraction)
    }

    private fun sample(id: Int, p: MapPoint, phase: Double): MirLabObject {
        val kind = when (preset) {
            MirLabPreset.SHOWCASE -> when (id) {
                in 0..6 -> MirLabKind.PHOTO
                7, 8 -> MirLabKind.CARD
                else -> MirLabKind.POINT
            }
            MirLabPreset.RASTER_ONLY, MirLabPreset.DENSE_POINTS -> MirLabKind.POINT
            MirLabPreset.ANIMATED_CARDS -> MirLabKind.CARD
            MirLabPreset.HYBRID_SELECTION -> MirLabKind.HYBRID
            MirLabPreset.PHOTOS -> MirLabKind.PHOTO
            MirLabPreset.CLUSTERS -> MirLabKind.CLUSTER_MEMBER
            MirLabPreset.TRACK -> if (id == 0) MirLabKind.TRACK_CURSOR else MirLabKind.TRACK_VERTEX
            MirLabPreset.EDITING -> MirLabKind.EDIT_HANDLE
        }
        return MirLabObject(id, p, kind, phase, group(id), if (kind == MirLabKind.PHOTO) id else null)
    }

    private fun group(id: Int): Int? = when (preset) {
        MirLabPreset.PHOTOS -> id / 4
        MirLabPreset.CLUSTERS -> id / 16
        else -> null
    }

    private fun basePosition(id: Int): MapPoint {
        if (preset == MirLabPreset.TRACK || preset == MirLabPreset.EDITING) {
            if (preset == MirLabPreset.EDITING && id < route.size) return route[id]
            return routePoint(randomUnit(id, 0))
        }
        if (preset == MirLabPreset.SHOWCASE && id < SHOWCASE_ANCHORS.size) return SHOWCASE_ANCHORS[id]
        if (preset == MirLabPreset.PHOTOS && !animatePositions) {
            return MapPoint(.04 + .92 * randomUnit(id, 0), .04 + .92 * randomUnit(id, 1))
        }
        val group = group(id)
        val anchor = group ?: id
        val x = .04 + .92 * randomUnit(anchor, 0)
        val y = .04 + .92 * randomUnit(anchor, 1)
        if (group == null) return MapPoint(x, y)
        return MapPoint(x + .012 * (randomUnit(id, 2) - .5), y + .012 * (randomUnit(id, 3) - .5))
    }

    private fun phase(id: Int, time: Double): Double = when {
        motionRadius > 0 -> (time + randomUnit(id, 4)) % 1.0
        preset == MirLabPreset.TRACK && id == 0 -> time
        else -> 0.0
    }

    private fun position(id: Int, phase: Double): MapPoint {
        if (preset == MirLabPreset.TRACK && id == 0) return routePoint(1.0 - abs(2.0 * phase - 1.0))
        if (motionRadius == 0.0) return MapPoint(baseX[id], baseY[id])
        fun wave(t: Double) = 1.0 - 4.0 * abs(t - .5)
        return MapPoint(baseX[id] + motionRadius * wave(phase), baseY[id] + motionRadius * wave((phase + .25) % 1.0))
    }

    private fun routePoint(fraction: Double): MapPoint {
        sourceGeometry?.let { source ->
            val offset = fraction * (source.vertexCount - 1)
            val i = offset.toInt().coerceAtMost(source.vertexCount - 2)
            val a = source[i]
            val b = source[i + 1]
            return interpolate(MapPoint(a.x, a.y), MapPoint(b.x, b.y), offset - i)
        }
        val offset = fraction * route.lastIndex
        val index = offset.toInt()
        if (index == route.lastIndex) return route.last()
        return interpolate(route[index], route[index + 1], offset - index)
    }

    // A counter-based SplitMix64 finalizer keeps each object's samples independent of traversal and density.
    private fun randomUnit(id: Int, channel: Int): Double {
        var bits = seed + (id.toLong() * 8 + channel + 1) * -7046029254386353131L
        bits = (bits xor (bits ushr 30)) * -4658895280553007687L
        bits = (bits xor (bits ushr 27)) * -7723592293110705685L
        return ((bits xor (bits ushr 31)) ushr 11).toDouble() / 9007199254740992.0
    }

    companion object {
        const val PERIOD_MILLIS = 24_000L
        private const val GRID_SIZE = 64
        private val SHOWCASE_ANCHORS = listOf(
            MapPoint(.36, .38), MapPoint(.64, .38), MapPoint(.36, .62), MapPoint(.64, .62),
            MapPoint(.36, .50), MapPoint(.64, .50), MapPoint(.50, .50),
            MapPoint(.50, .42), MapPoint(.50, .65),
        )
        internal val DEFAULT_ROUTE = listOf(MapPoint(.24, .60), MapPoint(.38, .43), MapPoint(.52, .48),
            MapPoint(.61, .34), MapPoint(.75, .40))
        private val CAMERA_TRACK = listOf(MirLabPose(MapPoint(.50, .50), 0.0), MirLabPose(MapPoint(.38, .43), 1.5),
            MirLabPose(MapPoint(.61, .34), 2.0), MirLabPose(MapPoint(.52, .48), .75))

        private fun cell(value: Double) = (value * GRID_SIZE).toInt().coerceIn(0, GRID_SIZE - 1)
        private fun replayTime(elapsedMillis: Long): Double {
            require(elapsedMillis >= 0)
            return (elapsedMillis % PERIOD_MILLIS).toDouble() / PERIOD_MILLIS
        }

        private fun interpolate(a: MapPoint, b: MapPoint, t: Double) =
            MapPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
    }
}

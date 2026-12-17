/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb

enum class MapMarkerMode { Native, Compose, Hybrid }

/** Counts for a planned frame. Compose markers count admitted anchors, including the configured overscan. */
data class MapMarkerStats(
    val loaded: Int,
    val visible: Int,
    val nativeDrawn: Int,
    val composeMarkers: Int,
    val overflow: Int,
    val nativeFallback: Boolean,
)

/** UI-thread-owned marker catalog. Compose anchors can opt into a screen-pixel culling margin. */
class MapMarkerLayer(val composeOverscanPx: Int = 0) {
    init { require(composeOverscanPx >= 0) }

    private val records = mutableMapOf<String, Entry>()
    private val artworkMargins = mutableMapOf<Int, Int>()
    private var largestArtworkMargin = 0
    private val root = Cell(0.0, 0.0, 1.0)
    internal var revision by mutableLongStateOf(0L)
        private set

    /** Applies a validated batch once per stable ID and returns the number of records changed. */
    fun apply(upserts: List<MapMarker> = emptyList(), removals: Set<String> = emptySet()): Int {
        require(upserts.size <= MAX_RECORDS)
        val ids = HashSet<String>(upserts.size)
        var size = records.size - removals.count(records::containsKey)
        for (marker in upserts) {
            require(marker.id.isNotBlank() && marker.position.isValid && marker.zIndex.isFinite())
            require(ids.add(marker.id) && marker.id !in removals)
            if (marker.id !in records) size++
        }
        require(size <= MAX_RECORDS) { "A marker layer can hold at most $MAX_RECORDS records" }

        var changes = 0
        for (id in removals) {
            val old = records.remove(id) ?: continue
            root.remove(old)
            removeMargin(old.margin)
            changes++
        }
        for (marker in upserts) {
            val old = records[marker.id]
            if (old?.marker == marker) continue
            val entry = Entry(marker)
            if (old != null && old.marker.position != marker.position) {
                root.remove(old)
                root.put(entry)
            } else {
                root.put(entry, replacing = old)
            }
            if (old?.margin != entry.margin) {
                if (old != null) removeMargin(old.margin)
                if (entry.margin > 0) {
                    artworkMargins[entry.margin] = artworkMargins.getOrElse(entry.margin) { 0 } + 1
                    largestArtworkMargin = maxOf(largestArtworkMargin, entry.margin)
                }
            }
            records[marker.id] = entry
            changes++
        }
        if (largestArtworkMargin > 0 && largestArtworkMargin !in artworkMargins) {
            largestArtworkMargin = artworkMargins.keys.maxOrNull() ?: 0
        }
        if (changes > 0) revision++
        return changes
    }

    private fun removeMargin(margin: Int) {
        if (margin == 0) return
        val count = artworkMargins.getValue(margin)
        if (count == 1) artworkMargins.remove(margin) else artworkMargins[margin] = count - 1
    }

    internal fun query(camera: MapCameraSnapshot?, mode: MapMarkerMode, mir: Boolean): MarkerSelection {
        val fallback = !mir && mode != MapMarkerMode.Compose
        val result = MarkerSelection(records.size, fallback)
        if (camera == null || records.isEmpty()) return result
        val window = camera.visibleWindow
        val dx = (window.right - window.left) / camera.layout.width
        val dy = (window.bottom - window.top) / camera.layout.height
        if (!dx.isFinite() || !dy.isFinite() || dx <= 0 || dy <= 0) return result

        val effectiveMode = if (mir) mode else MapMarkerMode.Compose
        val artMargin = if (effectiveMode == MapMarkerMode.Compose) 0 else largestArtworkMargin
        val margin = maxOf(MIR_PIN_SIZE, composeOverscanPx, artMargin)
        val interior = MapWindow(window.left + artMargin * dx, window.top + artMargin * dy,
            window.right - artMargin * dx, window.bottom - artMargin * dy)
        val search = MapWindow(window.left - margin * dx, window.top - margin * dy,
            window.right + margin * dx, window.bottom + margin * dy)
        root.visit(interior, search, result, effectiveMode) { entry ->
            val marker = entry.marker
            val native = effectiveMode == MapMarkerMode.Native || effectiveMode == MapMarkerMode.Hybrid && marker.gpu
            if (inView(entry, native, camera, dx, dy)) {
                result.visible++
                if (!result.full) result.admit(entry.withOwner(native))
            }
        }
        return result
    }

    private fun inView(entry: Entry, native: Boolean, camera: MapCameraSnapshot, dx: Double, dy: Double): Boolean {
        val window = camera.visibleWindow
        val marker = entry.marker
        val (x, y) = marker.position
        if (!native) {
            return x >= window.left - composeOverscanPx * dx && x <= window.right + composeOverscanPx * dx &&
                y >= window.top - composeOverscanPx * dy && y <= window.bottom + composeOverscanPx * dy
        }
        if (marker.artwork != null) {
            return marker.artworkVisible(mirScreenPosition(camera, marker.position), camera.layout.width, camera.layout.height)
        }
        val radius = MIR_PIN_SIZE / 2.0
        val centered = marker.anchor == MapMarkerAnchor.CENTER
        return !entry.transparent && x > window.left - radius * dx && x < window.right + radius * dx &&
            y > window.top - (if (centered) radius else 0.0) * dy &&
            y < window.bottom + (if (centered) radius else MIR_PIN_SIZE.toDouble()) * dy
    }

    private class Entry(val marker: MapMarker) {
        val margin = marker.artworkOverscanPx
        val transparent = if (marker.artwork == null) marker.color.toArgb() ushr 24 == 0 else margin == 0
        private var alternate: MapMarker? = null

        fun withOwner(native: Boolean): MapMarker {
            if (marker.gpu == native) return marker
            return alternate ?: marker.copy(gpu = native).also { alternate = it }
        }
    }

    private class Cell(val left: Double, val top: Double, val span: Double) {
        private val leaf = linkedMapOf<String, Entry>()
        private var children: Array<Cell?>? = null
        private var size = 0
        private var transparent = 0
        private var transparentGpu = 0

        private fun childIndex(point: MapPoint): Int {
            val x = if (point.x >= left + span / 2) 1 else 0
            return x + if (point.y >= top + span / 2) 2 else 0
        }

        private fun child(branch: Array<Cell?>, entry: Entry): Cell {
            val index = childIndex(entry.marker.position)
            val half = span / 2
            return branch[index] ?: Cell(left + index % 2 * half, top + index / 2 * half, half)
                .also { branch[index] = it }
        }

        fun put(entry: Entry, replacing: Entry? = null) {
            var branch = children
            if (replacing == null && branch == null && size == LEAF_CAPACITY && span > MIN_CELL_SPAN) {
                val split = arrayOfNulls<Cell>(4)
                for (existing in leaf.values) child(split, existing).put(existing)
                leaf.clear()
                children = split
                branch = split
            }
            if (branch == null) leaf[entry.marker.id] = entry else child(branch, entry).put(entry, replacing)
            if (replacing != null) updateCount(replacing, -1)
            updateCount(entry, 1)
        }

        fun remove(entry: Entry) {
            val branch = children
            if (branch == null) leaf.remove(entry.marker.id) else {
                val index = childIndex(entry.marker.position)
                val child = checkNotNull(branch[index])
                child.remove(entry)
                if (child.size == 0) branch[index] = null
            }
            updateCount(entry, -1)
            if (size == 0) children = null
        }

        private fun updateCount(entry: Entry, delta: Int) {
            size += delta
            if (entry.transparent) {
                transparent += delta
                if (entry.marker.gpu) transparentGpu += delta
            }
        }

        fun visit(window: MapWindow, search: MapWindow, result: MarkerSelection, mode: MapMarkerMode, accept: (Entry) -> Unit) {
            if (left > search.right || top > search.bottom || left + span < search.left || top + span < search.top) return
            val interior = left > window.left && top > window.top && left + span < window.right && top + span < window.bottom
            fun countVisible() = size - when (mode) {
                MapMarkerMode.Native -> transparent
                MapMarkerMode.Hybrid -> transparentGpu
                MapMarkerMode.Compose -> 0
            }
            if (result.full && interior) {
                result.visible += countVisible()
                return
            }
            val branch = children
            if (branch != null) {
                for (child in branch) child?.visit(window, search, result, mode, accept)
            } else {
                val start = result.visible
                for (entry in leaf.values) {
                    result.examined++
                    accept(entry)
                    if (result.full && interior) {
                        result.visible = start + countVisible()
                        break
                    }
                }
            }
        }
    }

    private companion object {
        const val LEAF_CAPACITY = 64
        const val MIN_CELL_SPAN = 1.0 / 16_777_216
        const val MAX_RECORDS = 100_000
    }
}

internal class MarkerSelection(private val loaded: Int, private val fallback: Boolean) {
    private val admitted = mutableListOf<MapMarker>()
    val markers: List<MapMarker> get() = admitted
    val full get() = admitted.size >= MAX_QUADS
    var visible = 0
    var examined = 0

    fun admit(marker: MapMarker) { admitted.add(marker) }

    fun stats(emitted: List<MapMarker>): MapMarkerStats {
        val native = emitted.count { it.gpu }
        return MapMarkerStats(loaded, visible, native, emitted.size - native, visible - emitted.size, fallback)
    }
}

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

    private var nextOrder = 0L
    private val records = mutableMapOf<String, Entry>()
    private val artworkMargins = mutableMapOf<Int, Int>()
    private var largestArtworkMargin = 0
    private val root = Cell(0.0, 0.0, 1.0)
    private var retained: Query? = null
    private val changedIds = mutableSetOf<String>()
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
            recordChange(id)
            root.remove(old)
            removeMargin(old.margin)
            changes++
        }
        for (marker in upserts) {
            val old = records[marker.id]
            if (old?.marker == marker) continue
            recordChange(marker.id)
            val entry = Entry(marker, old?.order ?: nextOrder++)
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

    private fun recordChange(id: String) {
        if (retained == null) return
        changedIds.add(id)
        if (changedIds.size > LEAF_CAPACITY) {
            retained = null
            changedIds.clear()
        }
    }

    private class Query(
        val camera: MapCameraSnapshot,
        val mode: MapMarkerMode,
        val mir: Boolean,
        val selection: MarkerSelection,
    )

    private fun removeMargin(margin: Int) {
        if (margin == 0) return
        val count = artworkMargins.getValue(margin)
        if (count == 1) artworkMargins.remove(margin) else artworkMargins[margin] = count - 1
    }

    internal fun query(camera: MapCameraSnapshot?, mode: MapMarkerMode, mir: Boolean): MarkerSelection {
        val fallback = !mir && mode != MapMarkerMode.Compose
        if (camera == null || records.isEmpty()) {
            retained = null
            changedIds.clear()
            return MarkerSelection(records.size, fallback)
        }
        val window = camera.visibleWindow
        val dx = (window.right - window.left) / camera.layout.width
        val dy = (window.bottom - window.top) / camera.layout.height
        if (!dx.isFinite() || !dy.isFinite() || dx <= 0 || dy <= 0) return MarkerSelection(records.size, fallback)

        val effectiveMode = if (mir) mode else MapMarkerMode.Compose
        val previous = retained
        if (previous != null && previous.camera == camera && previous.mode == mode && previous.mir == mir) {
            val selection = previous.selection
            if (changedIds.isEmpty()) return MarkerSelection(records.size, fallback, selection.markers, selection.visible)
            // Overflow may promote a previously omitted rank. Only patch a complete selection.
            if (selection.visible == selection.markers.size) {
                val patched = patch(selection, effectiveMode, camera, dx, dy, fallback)
                if (patched != null) return remember(camera, mode, mir, patched)
            }
        }
        val artMargin = if (effectiveMode == MapMarkerMode.Compose) 0 else largestArtworkMargin
        val margin = maxOf(MIR_PIN_SIZE, composeOverscanPx, artMargin)
        // The central square stays inside the viewport at any rotation, including the artwork margin.
        val inset = (minOf(camera.layout.width, camera.layout.height) * 0.35 - artMargin).coerceAtLeast(0.0)
        val interior = if (camera.viewport.rotation == 0.0 && camera.pitch == 0) {
            MapWindow(window.left + artMargin * dx, window.top + artMargin * dy,
                window.right - artMargin * dx, window.bottom - artMargin * dy)
        } else {
            val x = (window.left + window.right) / 2
            val y = (window.top + window.bottom) / 2
            MapWindow(x - inset * dx, y - inset * dy, x + inset * dx, y + inset * dy)
        }
        val coverage = camera.coverageWindow
        val padding = if (camera.viewport.rotation == 0.0) margin.toDouble() else margin * 1.415
        val search = MapWindow(coverage.left - padding * dx, coverage.top - padding * dy,
            coverage.right + padding * dx, coverage.bottom + padding * dy)
        val admission = Admission(effectiveMode, records.size > MAX_QUADS)
        root.visit(interior, search, admission) { entry ->
            val native = admission.isNative(entry)
            if (inView(entry, native, camera, dx, dy)) admission.offer(entry, native)
        }
        return remember(camera, mode, mir, admission.selection(records.size, fallback))
    }

    private fun remember(camera: MapCameraSnapshot, mode: MapMarkerMode, mir: Boolean, selection: MarkerSelection): MarkerSelection {
        retained = Query(camera, mode, mir, selection)
        changedIds.clear()
        return selection
    }

    private fun patch(
        previous: MarkerSelection, mode: MapMarkerMode, camera: MapCameraSnapshot, dx: Double, dy: Double, fallback: Boolean,
    ): MarkerSelection? {
        val updated = ArrayList<MapMarker>(previous.markers.size + changedIds.size)
        previous.markers.filterTo(updated) { it.id !in changedIds }
        var examined = 0
        for (id in changedIds) {
            val entry = records[id] ?: continue
            examined++
            val native = mode == MapMarkerMode.Native || mode == MapMarkerMode.Hybrid && entry.marker.gpu
            if (!inView(entry, native, camera, dx, dy)) continue
            val index = updated.binarySearch { records.getValue(it.id).compareTo(entry) }
            updated.add(-index - 1, entry.withOwner(native))
        }
        if (updated.size > MAX_QUADS) {
            val native = updated.count { it.gpu }
            if (native > MAX_QUADS || updated.size - native > MAX_QUADS) return null
        }
        return MarkerSelection(records.size, fallback, updated, updated.size, examined)
    }

    private fun inView(entry: Entry, native: Boolean, camera: MapCameraSnapshot, dx: Double, dy: Double): Boolean {
        val window = camera.visibleWindow
        val marker = entry.marker
        if (camera.viewport.rotation != 0.0 || camera.pitch != 0) {
            val anchor = camera.screenPosition(marker.position)
            val w = camera.layout.width
            val h = camera.layout.height
            if (!native) return anchor.x >= -composeOverscanPx && anchor.x <= w + composeOverscanPx &&
                anchor.y >= -composeOverscanPx && anchor.y <= h + composeOverscanPx
            if (marker.artwork != null) return marker.artworkVisible(anchor, w, h)
            val radius = MIR_PIN_SIZE / 2f
            val bottom = anchor.y + if (marker.anchor == MapMarkerAnchor.CENTER) radius else 0f
            return !entry.transparent && anchor.x > -radius && anchor.x < w + radius && bottom > 0 && bottom < h + MIR_PIN_SIZE
        }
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

    private class Entry(val marker: MapMarker, val order: Long) : Comparable<Entry> {
        val margin = marker.artworkOverscanPx
        val transparent = if (marker.artwork == null) marker.color.toArgb() ushr 24 == 0 else margin == 0
        private var alternate: MapMarker? = null

        override fun compareTo(other: Entry): Int {
            val priority = marker.zIndex.compareTo(other.marker.zIndex)
            return if (priority != 0) priority else order.compareTo(other.order)
        }

        fun withOwner(native: Boolean): MapMarker {
            if (marker.gpu == native) return marker
            return alternate ?: marker.copy(gpu = native).also { alternate = it }
        }
    }

    private class Admission(val mode: MapMarkerMode, val mayOverflow: Boolean) {
        val native = MarkerHeap()
        val compose = MarkerHeap()
        var visible = 0
        var examined = 0

        fun isNative(entry: Entry) = mode == MapMarkerMode.Native || mode == MapMarkerMode.Hybrid && entry.marker.gpu

        fun canImprove(rank: Entry, nativeCount: Int, composeCount: Int): Boolean =
            nativeCount > 0 && native.canAdmit(rank) || composeCount > 0 && compose.canAdmit(rank)

        fun offer(entry: Entry, toNative: Boolean) {
            visible++
            (if (toNative) native else compose).offer(entry)
        }

        fun selection(loaded: Int, fallback: Boolean): MarkerSelection {
            val ordered = ArrayList<Entry>(native.entries.size + compose.entries.size)
            ordered.addAll(native.entries)
            ordered.addAll(compose.entries)
            ordered.sort()
            return MarkerSelection(loaded, fallback, ordered.map { it.withOwner(isNative(it)) }, visible, examined)
        }
    }

    private class MarkerHeap {
        val entries = ArrayList<Entry>()
        fun canAdmit(rank: Entry) = entries.size < MAX_QUADS || rank > entries[0]

        fun offer(entry: Entry) {
            if (entries.size < MAX_QUADS) {
                var index = entries.size
                entries.add(entry)
                while (index > 0) {
                    val parent = (index - 1) / 2
                    if (entries[parent] <= entry) break
                    entries[index] = entries[parent]
                    index = parent
                }
                entries[index] = entry
                return
            }
            if (entry <= entries[0]) return
            var index = 0
            while (2 * index + 1 < entries.size) {
                var child = 2 * index + 1
                if (child + 1 < entries.size && entries[child + 1] < entries[child]) child++
                if (entry <= entries[child]) break
                entries[index] = entries[child]
                index = child
            }
            entries[index] = entry
        }
    }

    private class Cell(val left: Double, val top: Double, val span: Double) {
        private val leaf = linkedMapOf<String, Entry>()
        private var children: Array<Cell?>? = null
        private var size = 0
        private var gpuCount = 0
        private var maxRank: Entry? = null
        private var rankedChildren: List<Cell>? = null
        private var rankedLeaf: List<Entry>? = null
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
            rankedChildren = null
            rankedLeaf = null
            size += delta
            if (entry.marker.gpu) gpuCount += delta
            val maximum = maxRank
            if (delta > 0 && (size == 1 || maximum != null && entry >= maximum)) {
                maxRank = entry
            } else if (delta < 0 && entry === maximum) {
                maxRank = null
            }
            if (entry.transparent) {
                transparent += delta
                if (entry.marker.gpu) transparentGpu += delta
            }
        }

        // A batch can lower or remove many maxima. Refresh an affected subtree once when pruning needs it.
        private fun maximum(): Entry {
            maxRank?.let { return it }
            val highest = children?.filterNotNull()?.maxOf { it.maximum() } ?: leaf.values.max()
            maxRank = highest
            return highest
        }

        fun visit(window: MapWindow, search: MapWindow, admission: Admission, accept: (Entry) -> Unit) {
            if (left > search.right || top > search.bottom || left + span < search.left || top + span < search.top) return
            val interior = left > window.left && top > window.top && left + span < window.right && top + span < window.bottom
            if (interior && admission.mayOverflow) {
                val nativeCount = when (admission.mode) {
                    MapMarkerMode.Native -> size - transparent
                    MapMarkerMode.Hybrid -> gpuCount - transparentGpu
                    MapMarkerMode.Compose -> 0
                }
                val composeCount = when (admission.mode) {
                    MapMarkerMode.Native -> 0
                    MapMarkerMode.Hybrid -> size - gpuCount
                    MapMarkerMode.Compose -> size
                }
                if (!admission.canImprove(maximum(), nativeCount, composeCount)) {
                    admission.visible += nativeCount + composeCount
                    return
                }
                if (children == null) {
                    visitRankedLeaf(admission, nativeCount, composeCount, accept)
                    return
                }
            }
            val branch = children
            if (branch != null) {
                if (admission.mayOverflow) {
                    val ordered = rankedChildren ?: branch.filterNotNull().sortedByDescending { it.maximum() }
                        .also { rankedChildren = it }
                    for (child in ordered) child.visit(window, search, admission, accept)
                } else {
                    for (child in branch) child?.visit(window, search, admission, accept)
                }
            } else {
                for (entry in leaf.values) {
                    admission.examined++
                    accept(entry)
                }
            }
        }

        private fun visitRankedLeaf(admission: Admission, nativeCount: Int, composeCount: Int, accept: (Entry) -> Unit) {
            val ordered = rankedLeaf ?: leaf.values.sortedDescending().also { rankedLeaf = it }
            var nativeLeft = nativeCount
            var composeLeft = composeCount
            for (entry in ordered) {
                if (!admission.canImprove(entry, nativeLeft, composeLeft)) break
                if (admission.isNative(entry)) {
                    if (!entry.transparent) nativeLeft--
                } else {
                    composeLeft--
                }
                admission.examined++
                accept(entry)
            }
            admission.visible += nativeLeft + composeLeft
        }
    }

    private companion object {
        const val LEAF_CAPACITY = 64
        const val MIN_CELL_SPAN = 1.0 / 16_777_216
        const val MAX_RECORDS = 100_000
    }
}

internal class MarkerSelection(
    private val loaded: Int,
    private val fallback: Boolean,
    val markers: List<MapMarker> = emptyList(),
    val visible: Int = 0,
    val examined: Int = 0,
) {
    fun stats(emitted: List<MapMarker>): MapMarkerStats {
        val native = emitted.count { it.gpu }
        return MapMarkerStats(loaded, visible, native, emitted.size - native, visible - emitted.size, fallback)
    }
}

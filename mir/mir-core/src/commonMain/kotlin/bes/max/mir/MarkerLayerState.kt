/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A single-owner, insertion-ordered layer of markers in the scene's world coordinates.
 *
 * Confine reads, edits and iteration to one owner thread. The layer copies marker image
 * maps on entry and shares immutable [SceneImage] instances. Editing k IDs takes expected
 * O(k) time and temporary space, excluding the caller's work and image map entries.
 * Use [snapshot] to export an independent scene layer and [selectedId] for [MirScene.frame].
 *
 * @param id Stable, nonblank layer ID, unique among layers in the destination scene.
 * @throws IllegalArgumentException if [id] is blank.
 */
class MarkerLayerState(
    /** Stable identifier used by [snapshot]. */
    val id: String,
) {
    init { require(id.isNotBlank()) { "Layer ID must not be blank" } }

    private val byId = linkedMapOf<String, SceneMarker>()
    private val changes = MutableStateFlow(0L)
    private var editing = false
    private var shown = true
    private var alpha = 1.0
    private var selection: String? = null

    /** Latest committed revision, initially zero. Effective edits advance it once per transaction. */
    val revision: Long get() = changes.value

    /**
     * Conflated stream of committed [revision] values, including the current value on subscription.
     * Collectors own cancellation and may skip intermediate revisions during a burst of edits.
     */
    val revisions: StateFlow<Long> = changes.asStateFlow()

    /**
     * Live, read-only view in insertion order. Updates retain position and a removed ID
     * added again goes to the end. Finish iteration before editing, or use [snapshot].
     */
    val markers: Collection<SceneMarker> = object : AbstractCollection<SceneMarker>() {
        override val size: Int get() = byId.size

        override fun iterator(): Iterator<SceneMarker> {
            val source = byId.values.iterator()
            return object : Iterator<SceneMarker> {
                override fun hasNext() = source.hasNext()
                override fun next() = source.next()
            }
        }
    }

    /** Whether the layer participates in drawing and picking. Initially true. Hiding retains selection. */
    var visible: Boolean
        get() = shown
        set(value) { transaction { visible = value } }

    /** Multiplier for marker opacity, initially 1. Values outside 0..1 throw [IllegalArgumentException]. */
    var opacity: Double
        get() = alpha
        set(value) { transaction { opacity = value } }

    /**
     * Selected marker ID, initially null. Set null to clear. Unknown IDs throw [IllegalArgumentException].
     * Updating a marker keeps its selection. Removing it clears selection, even if its ID is reused.
     */
    var selectedId: String?
        get() = selection
        set(value) { transaction { selectedId = value } }

    /** Looks up a committed marker by [id] in expected constant time, returning null if absent. */
    operator fun get(id: String): SceneMarker? = byId[id]

    /** Selects an existing [id] or clears selection with null. Unknown IDs throw [IllegalArgumentException]. */
    fun select(id: String?) { selectedId = id }

    /** Appends [marker]. Duplicate or invalid IDs and invalid opacity throw [IllegalArgumentException]. */
    fun add(marker: SceneMarker) = transaction { add(marker) }

    /** Replaces [marker] by its ID in place. Unknown IDs and invalid opacity throw [IllegalArgumentException]. */
    fun update(marker: SceneMarker) = transaction { update(marker) }

    /** Applies [change] to [id] in place. Missing or changed IDs and invalid opacity throw [IllegalArgumentException]. */
    fun update(id: String, change: (SceneMarker) -> SceneMarker) = transaction { update(id, change) }

    /** Removes [id] and its selection, if any. An absent ID throws [IllegalArgumentException]. */
    fun remove(id: String) = transaction { remove(id) }

    /**
     * Stages [edit] synchronously, then commits the touched IDs and layer properties together.
     * Use the [Transaction] receiver for staged reads and writes. The layer itself still exposes
     * the prior commit during [edit]. Any exception escaping [edit], including cancellation,
     * discards the batch and propagates to the caller. An empty or unchanged batch emits nothing.
     * Removing and reinserting a committed ID counts as a structural edit.
     *
     * @throws IllegalStateException for nested edits on this layer or use of an expired receiver.
     */
    fun transaction(edit: Transaction.() -> Unit) {
        check(!editing) { "Use the active marker transaction" }
        editing = true
        val batch = Pending()
        val changed = try {
            batch.edit()
            batch.commit()
        } finally {
            batch.close()
            editing = false
        }
        if (changed) changes.value++
    }

    /**
     * Copies the ordered collection, visibility and opacity into a detached [SceneLayer] in O(n).
     * Marker values and image bytes are shared safely. Selection is supplied separately to [MirScene.frame].
     */
    fun snapshot(): SceneLayer = SceneLayer(id, buildList(byId.size) { addAll(byId.values) }, shown, alpha)

    /** Staged view valid only inside [transaction]. Later operations see earlier edits in the batch. */
    interface Transaction {
        /** Visibility to publish on commit. */
        var visible: Boolean

        /** Opacity multiplier to publish. Values outside 0..1 throw [IllegalArgumentException]. */
        var opacity: Double

        /** Staged selection. Null clears it and an absent ID throws [IllegalArgumentException]. */
        var selectedId: String?

        /** Resolves [id] against staged edits first, returning null for missing or removed markers. */
        operator fun get(id: String): SceneMarker?

        /** Selects a staged or existing [id], or clears it with null. An absent ID throws [IllegalArgumentException]. */
        fun select(id: String?) { selectedId = id }

        /**
         * Appends [marker] with its own image map. Blank, duplicate and reserved `@mir:group:` IDs
         * or opacity outside 0..1 throw [IllegalArgumentException].
         */
        fun add(marker: SceneMarker)

        /** Replaces [marker] by ID, preserving order. Unknown IDs or invalid opacity throw [IllegalArgumentException]. */
        fun update(marker: SceneMarker)

        /** Transforms [id] using [change]. Missing or changed IDs and invalid opacity throw [IllegalArgumentException]. */
        fun update(id: String, change: (SceneMarker) -> SceneMarker) {
            val next = change(requireNotNull(get(id)) { "Unknown marker ID: $id" })
            require(next.id == id) { "Updating a marker cannot change its ID" }
            update(next)
        }

        /** Removes [id] and clears its selection. An absent ID throws [IllegalArgumentException]. */
        fun remove(id: String)
    }

    private inner class Pending : Transaction {
        private val writes = linkedMapOf<String, SceneMarker>()
        private val removals = mutableSetOf<String>()
        private var open = true

        override var visible = shown
            get() { check(open); return field }
            set(value) { check(open); field = value }

        override var opacity = alpha
            get() { check(open); return field }
            set(value) {
                check(open)
                require(value in 0.0..1.0) { "Layer opacity must be in 0..1" }
                field = value
            }

        override var selectedId = selection
            get() { check(open); return field }
            set(value) {
                check(open)
                require(value == null || get(value) != null) { "Unknown marker ID: $value" }
                field = value
            }

        override fun get(id: String): SceneMarker? {
            check(open)
            return writes[id] ?: if (id in removals) null else byId[id]
        }

        override fun add(marker: SceneMarker) {
            require(get(marker.id) == null) { "Duplicate marker ID: ${marker.id}" }
            writes[marker.id] = marker.owned()
        }

        override fun update(marker: SceneMarker) {
            require(get(marker.id) != null) { "Unknown marker ID: ${marker.id}" }
            writes[marker.id] = marker.owned()
        }

        override fun remove(id: String) {
            require(get(id) != null) { "Unknown marker ID: $id" }
            writes.remove(id)
            if (id in byId) removals.add(id)
            if (selectedId == id) selectedId = null
        }

        fun commit(): Boolean {
            var changed = removals.isNotEmpty() || visible != shown || opacity != alpha || selectedId != selection
            for (id in removals) byId.remove(id)
            for ((id, marker) in writes) {
                if (byId[id] == marker) continue
                byId[id] = marker
                changed = true
            }
            shown = visible
            alpha = opacity
            selection = selectedId
            return changed
        }

        fun close() { open = false }
    }
}

private fun SceneMarker.owned(): SceneMarker {
    require(id.isNotBlank() && !id.startsWith("@mir:group:")) { "Invalid marker ID: $id" }
    require(opacity in 0.0..1.0) { "Marker opacity must be in 0..1" }
    return copy(images = if (images.isEmpty()) emptyMap() else buildMap { putAll(images) })
}

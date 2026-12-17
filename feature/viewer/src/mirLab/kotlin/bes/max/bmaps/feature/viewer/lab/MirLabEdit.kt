/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.MapPoint
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

internal data class MirLabVertex(val id: Int, val position: MapPoint)

internal class MirLabEdit private constructor(
    private val draft: Draft,
    val moving: Boolean,
    private val history: PersistentList<Draft>,
    private val nextId: Long,
) {
    private data class Draft(val vertices: PersistentList<MirLabVertex>, val selectedIndex: Int?)

    val vertices: ImmutableList<MirLabVertex> get() = draft.vertices
    val selectedId: Int? get() = draft.selectedIndex?.let { vertices[it].id }
    val canUndo: Boolean get() = history.isNotEmpty()

    fun select(id: Int?): MirLabEdit {
        if (id == selectedId) return cancelMove()
        val index = id?.let { target ->
            val found = vertices.indexOfFirst { it.id == target }
            if (found < 0) return this
            found
        }
        return MirLabEdit(draft.copy(selectedIndex = index), false, history, nextId)
    }

    fun beginMove(): MirLabEdit =
        if (draft.selectedIndex == null || moving) this else MirLabEdit(draft, true, history, nextId)

    fun cancelMove(): MirLabEdit = if (moving) MirLabEdit(draft, false, history, nextId) else this

    fun tap(point: MapPoint): MirLabEdit {
        if (!moving || !point.isValid) return this
        val index = draft.selectedIndex ?: return this
        val vertex = vertices[index]
        if (point == vertex.position) return cancelMove()
        return record(Draft(draft.vertices.replacingAt(index, vertex.copy(position = point)), index))
    }

    fun insert(point: MapPoint): MirLabEdit {
        if (!point.isValid || nextId > Int.MAX_VALUE) return this
        val index = draft.selectedIndex?.plus(1) ?: vertices.size
        val inserted = MirLabVertex(nextId.toInt(), point)
        return record(Draft(draft.vertices.addingAt(index, inserted), index), nextId + 1)
    }

    fun remove(): MirLabEdit {
        val index = draft.selectedIndex ?: return this
        if (vertices.size <= 2) return this
        val remaining = draft.vertices.removingAt(index)
        return record(Draft(remaining, minOf(index, remaining.lastIndex)))
    }

    fun undo(): MirLabEdit {
        val previous = history.lastOrNull() ?: return cancelMove()
        return MirLabEdit(previous, false, history.removingAt(history.lastIndex), nextId)
    }

    private fun record(updated: Draft, followingId: Long = nextId): MirLabEdit {
        val retained = if (history.size == MAX_UNDO) history.removingAt(0) else history
        return MirLabEdit(updated, false, retained.adding(draft), followingId)
    }

    companion object {
        private const val MAX_UNDO = 1_000

        fun from(scene: MirLabScene): MirLabEdit {
            val vertices = scene.route.mapIndexed(::MirLabVertex).toPersistentList()
            // Generated scene objects use nonnegative IDs below the density count.
            val nextId = maxOf(vertices.size, MirLabDensity.N100K.count).toLong()
            return MirLabEdit(Draft(vertices, null), false, persistentListOf(), nextId)
        }
    }
}

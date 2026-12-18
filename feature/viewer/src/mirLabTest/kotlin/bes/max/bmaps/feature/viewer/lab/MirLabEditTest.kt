/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.MapPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MirLabEditTest {
    private val route = listOf(MapPoint(.2, .4), MapPoint(.5, .5), MapPoint(.8, .3))
    private val scene = MirLabScene(11, MirLabPreset.EDITING, MirLabDensity.N100, route)
    private val initial = MirLabEdit.from(scene)
    private val target = MapPoint(.72, .62)

    @Test fun moveReplacesOnlyTheSelectedVertexOnTheNextValidMapTap() {
        assertNull(initial.selectedId)
        assertSame(initial, initial.beginMove())
        val selected = initial.select(1)
        assertSame(selected, selected.tap(target))
        val armed = selected.beginMove()
        assertTrue(armed.moving)
        assertSame(armed, armed.tap(MapPoint(Double.NaN, .2)))
        val moved = armed.tap(target)
        assertFalse(moved.moving)
        assertEquals(1, moved.selectedId)
        assertEquals(listOf(0, 1, 2), moved.vertices.map { it.id })
        assertEquals(listOf(route.first(), target, route.last()), moved.vertices.map { it.position })
        assertSame(moved, moved.tap(route.first()))
        assertEquals(route, armed.vertices.map { it.position })
        assertEquals(route, scene.route)
        assertEquals(route[1], scene.objectById(1, 0)?.position)
        val undone = moved.undo()
        assertEquals(selected.vertices, undone.vertices)
        assertEquals(selected.selectedId, undone.selectedId)
        assertFalse(undone.moving)
        assertFalse(undone.canUndo)
    }

    @Test fun cancellingReselectingAndNoOpMovesCreateNoUndoEntry() {
        val armed = initial.select(0).beginMove()
        for (next in listOf(armed.cancelMove(), armed.select(2), armed.select(null), armed.tap(route.first()))) {
            assertFalse(next.moving)
            assertFalse(next.canUndo)
            assertSame(next, next.tap(target))
        }
        assertSame(armed, armed.select(Int.MAX_VALUE))
        assertFalse(armed.undo().moving)
    }

    @Test fun insertRemoveAndUndoRestoreOrderAndSelectionWithoutReusingAnId() {
        val selected = initial.select(0)
        val inserted = selected.insert(target)
        val id = assertNotNull(inserted.selectedId)
        assertEquals(listOf(0, id, 1, 2), inserted.vertices.map { it.id })
        assertEquals(target, inserted.vertices[1].position)
        val removed = inserted.remove()
        assertEquals(initial.vertices, removed.vertices)
        assertEquals(1, removed.selectedId)
        val restored = removed.undo()
        assertEquals(inserted.vertices, restored.vertices)
        assertEquals(id, restored.selectedId)
        val beforeInsert = restored.undo()
        assertFalse(beforeInsert.canUndo)
        assertEquals(selected.selectedId, beforeInsert.selectedId)
        assertNotEquals(id, beforeInsert.insert(target).selectedId)
        assertEquals(initial.vertices, beforeInsert.vertices)
    }

    @Test fun appendsWithoutSelectionAndPreservesTheLastTwoVertices() {
        assertSame(initial, initial.remove())
        assertSame(initial, initial.insert(MapPoint(1.1, .2)))
        val appended = initial.insert(target)
        assertEquals(target, appended.vertices.last().position)
        assertEquals(appended.selectedId, appended.vertices.last().id)
        val two = initial.select(2).remove()
        assertEquals(1, two.selectedId)
        assertSame(two, two.remove())
        assertEquals(route, MirLabEdit.from(scene).vertices.map { it.position })
    }
}

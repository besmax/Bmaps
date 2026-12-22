/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose.vector

import androidx.compose.ui.geometry.Offset
import kotlin.math.floor

private data class RoadKey(val text: String, val source: String, val priority: Int)

internal fun <P : Any> connectedNames(names: List<LabelCandidate<P>>, project: (P) -> Offset): List<LabelCandidate<P>> {
    val result = mutableListOf<LabelCandidate<P>>()
    val roads = linkedMapOf<RoadKey, MutableList<LabelCandidate<P>>>()
    for (name in names.take(2048)) {
        if (name.opacity !in 0f..1f || name.opacity == 0f) continue
        if (name.path.isEmpty()) result.add(name)
        else if (name.path.size in 2..2048) {
            if (!project(name.path.first()).validAnchor() || !project(name.path.last()).validAnchor()) continue
            val key = RoadKey(name.text, name.source, name.priority)
            roads.getOrPut(key) { mutableListOf() }.add(name)
        }
    }
    for (parts in roads.values) {
        if (parts.size == 1) result.add(parts.first())
        else joinRoad(parts, project, result)
    }
    return result
}

// Endpoint 2*i starts part i, 2*i+1 ends it. Require a unique mutual match so
// crossing streets and forks cannot splice unrelated arms together.
private fun <P : Any> joinRoad(parts: List<LabelCandidate<P>>, project: (P) -> Offset, result: MutableList<LabelCandidate<P>>) {
    val ends = parts.flatMap { listOf(project(it.path.first()), project(it.path.last())) }
    val cells = mutableMapOf<Pair<Int, Int>, MutableList<Int>>()
    fun cell(point: Offset) = floor(point.x).toInt() to floor(point.y).toInt()
    ends.forEachIndexed { index, point -> cells.getOrPut(cell(point)) { mutableListOf() }.add(index) }
    val pairing = IntArray(ends.size) { -1 }
    for ((i, end) in ends.withIndex()) {
        val (x, y) = cell(end)
        var match = -1
        search@ for (dx in -1..1) for (dy in -1..1) {
            val nearby = cells[x+dx to y+dy] ?: continue
            if (nearby.size > 16) {
                match = -1
                break@search
            }
            for (j in nearby) {
                if (i/2 == j/2 || (end-ends[j]).getDistanceSquared() > .5625f) continue
                if (match >= 0) {
                    match = -1
                    break@search
                }
                match = j
            }
        }
        pairing[i] = match
    }
    fun neighbor(i: Int) = pairing[i].takeIf { it >= 0 && pairing[it] == i } ?: -1
    val used = BooleanArray(parts.size)
    fun appendChain(start: Int) {
        if (used[start/2]) return
        val first = parts[start/2]
        var opacity = first.opacity
        val path = mutableListOf<P>()
        var i = start
        while (i >= 0 && !used[i/2]) {
            val part = parts[i/2]
            if (path.size + part.path.size > 2049) break
            used[i/2] = true
            opacity = minOf(opacity, part.opacity)
            val oriented = if (i%2 == 0) part.path else part.path.asReversed()
            if (path.isEmpty()) path.add(oriented.first())
            path.addAll(oriented.subList(1, oriented.size))
            i = neighbor(i xor 1)
        }
        result.add(first.copy(path = path, opacity = opacity))
    }
    for (i in ends.indices) if (neighbor(i) < 0) appendChain(i)
    for (i in parts.indices) appendChain(2*i)
}

internal fun Offset.validAnchor() = x.isFinite() && y.isFinite()

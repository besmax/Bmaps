/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose.vector

import androidx.compose.ui.geometry.Offset
import bes.max.mir.graphics.TextureImage
import bes.max.mir.graphics.TexturedQuad
import androidx.compose.ui.geometry.Rect

/**
 * Place world labels in a [width] by [height] pixel viewport. [project] maps world anchors to pixels.
 * Return [Offset.Unspecified] for a clipped anchor.
 * [unproject] recovers a world anchor or rejects a point outside the content. [axis] supplies a
 * straight road vector in pixels. With [clip], reject strips crossing the content boundary.
 * [limit], [measurements] and [bytes] bound accepted names, shaping calls and RGBA data.
 */
class VectorLabelLayout<P : Any>(
    private val width: Int,
    private val height: Int,
    private val project: (P) -> Offset,
    private val unproject: (Offset) -> P?,
    private val axis: ((LabelCandidate<P>) -> Offset)? = null,
    private val clip: Boolean = false,
    private val limit: Int = 12,
    private val measurements: Int = 32,
    private val bytes: Int = 1024 * 1024,
) {
    init {
        require(limit >= 0 && measurements >= 0 && bytes >= 0)
    }

    private fun LabelCandidate<P>.containsAnchor(anchor: Offset): Boolean {
        var start = project(path.first())
        for (index in 1 until path.size) {
            val end = project(path[index])
            val segment = end - start
            val lengthSquared = segment.getDistanceSquared()
            if (lengthSquared > .0001f) {
                val delta = anchor - start
                val t = ((delta.x * segment.x + delta.y * segment.y) / lengthSquared).coerceIn(0f, 1f)
                if ((anchor - (start + segment * t)).getDistanceSquared() <= 16f) return true
            }
            start = end
        }
        return false
    }

    /**
     * Place [names] with [previous] anchors and pixel [obstacles]. Call [texture] for measured text
     * and [accepted] once per complete label with its contiguous quad count.
     */
    fun place(
        names: List<LabelCandidate<P>>,
        previous: List<LabelCandidate<P>> = emptyList(),
        obstacles: List<Rect> = emptyList(),
        accepted: (LabelCandidate<P>, Int) -> Unit = { _, _ -> },
        texture: (String) -> TextureImage?,
    ): List<TexturedQuad> {
        val boxes = obstacles.toMutableList()
        val draws = mutableListOf<TexturedQuad>()
        val view = Rect(0f, 0f, width.toFloat(), height.toFloat())
        val roads = mutableSetOf<String>()
        var measured = 0
        var bytes = 0
        var count = 0
        val candidates = connectedNames(names, project).map { name ->
            val old = previous.firstOrNull {
                if (name.path.isEmpty()) name.source == it.source && name.text == it.text && name.road == it.road &&
                    (project(it.point) - project(name.point)).getDistanceSquared() <= 16f
                else it.road && it.text == name.text && it.source == name.source &&
                    name.containsAnchor(project(it.point))
            }
            name to old
        }.sortedWith(compareByDescending<Pair<LabelCandidate<P>, LabelCandidate<P>?>> { it.first.priority }
            .thenByDescending { it.second != null }.thenByDescending { it.first.opacity })
        for ((name, old) in candidates) {
            if (count == limit || measured == measurements) break
            if (name.road && name.text in roads) continue
            val center = project(name.point)
            if (name.path.isEmpty() && (!view.contains(center) || boxes.any { it.contains(center) })) continue
            val projected = name.path.map(project)
            if (projected.any { !it.validAnchor() }) continue
            if (projected.isNotEmpty() && (projected.all { it.x < view.left } || projected.all { it.x >= view.right } ||
                projected.all { it.y < view.top } || projected.all { it.y >= view.bottom })) continue
            measured++
            val image = texture(name.text) ?: continue
            if (image.rgba.size > this.bytes - bytes) continue
            val visible: LabelCandidate<P>
            val strips: List<TexturedQuad>
            if (name.road) {
                val path = if (projected.isNotEmpty()) projected else {
                    val axis = axis?.invoke(name) ?: continue
                    listOf(center - axis/2f, center + axis/2f)
                }
                val run = curvedVectorName(image, path, old?.let { project(it.point) }, name.opacity) ?: continue
                if (!view.contains(run.center)) continue
                val point = unproject(run.center) ?: continue
                visible = name.copy(point = point)
                strips = run.draws
            } else {
                visible = name
                val x = center.x - image.width / 2f
                val y = center.y - image.height / 2f
                val xy = floatArrayOf(x, y, x+image.width, y, x+image.width, y+image.height, x, y+image.height)
                strips = listOf(TexturedQuad(image, xy, name.opacity))
            }
            val bounds = strips.map { it.bounds() }
            if (bounds.any { box -> boxes.any { it.overlaps(box) } }) continue
            if (clip && strips.any { draw ->
                    (0..6 step 2).any { unproject(Offset(draw.xy[it], draw.xy[it+1])) == null }
                }) continue
            count++
            bytes += image.rgba.size
            boxes.addAll(bounds)
            accepted(visible, strips.size)
            if (name.road) roads.add(name.text)
            draws.addAll(strips)
        }
        return draws
    }

    private fun TexturedQuad.bounds() = Rect(
        minOf(xy[0], xy[2], xy[4], xy[6]), minOf(xy[1], xy[3], xy[5], xy[7]),
        maxOf(xy[0], xy[2], xy[4], xy[6]), maxOf(xy[1], xy[3], xy[5], xy[7]),
    ).inflate(4f)
}

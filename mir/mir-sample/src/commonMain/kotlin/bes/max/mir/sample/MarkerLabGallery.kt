/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal const val FanMs = 300L

internal class LabGallery<T : Any>(val side: Int) {
    private val stack = PhotoStack(side.toDouble(), FanMs)
    private val bytes = side * side * 4L
    private val cache = ThumbnailCache<T>(4 * bytes)
    private var time = 0L
    var expanded by mutableStateOf(false)
        private set
    var clip by mutableStateOf<PhotoClip>(PhotoClip.Square)
        private set
    var selected by mutableStateOf<String?>(null)
        private set
    val fills get() = cache.uploads

    init {
        stack.replace(sequenceOf("Dunes", "Lake", "Peak").map { StackPhoto(it, ThumbnailKey(it, 0, side)) })
    }

    private var poses by mutableStateOf(stack.frame(time))

    fun refresh(): ThumbnailKey {
        val current = poses.firstOrNull { it.slot.photo.id == selected } ?: poses.last()
        val original = current.slot.photo.thumbnail
        val changed = original.copy(revision = original.revision + 1)
        stack.replace(poses.asSequence().map {
            val photo = it.slot.photo
            if (it.slot == current.slot) photo.copy(thumbnail = changed) else photo
        })
        poses = stack.frame(time)
        return changed
    }

    fun nextPhoto() {
        val index = poses.indexOfFirst { it.slot.photo.id == selected }
        stack.select(poses[(index + 1) % poses.size].slot.photo.id)
        selected = stack.selectedId
        if (!expanded) toggle()
    }

    fun frame(anchorX: Double = 0.0, anchorY: Double = 0.0) = poses.map {
        it.copy(x = anchorX + it.x, y = anchorY + it.y)
    }

    fun image(slot: PhotoStack.Slot, fill: (ThumbnailKey) -> T): T =
        checkNotNull(stack.resource(slot, cache, bytes) { fill(slot.photo.thumbnail) })

    fun tap(x: Double, y: Double): Boolean {
        val photo = stack.pick(x, y, time, clip) ?: return false
        stack.select(photo.id)
        selected = stack.selectedId
        toggle()
        return true
    }

    fun toggle() {
        expanded = !expanded
        stack.expand(expanded, time)
    }

    fun advance(ms: Long) {
        time += ms
        poses = stack.frame(time)
    }

    fun nextClip() {
        clip = when (clip) {
            PhotoClip.Square -> PhotoClip.Circle
            PhotoClip.Circle -> PhotoClip.Rounded(side * .22)
            is PhotoClip.Rounded -> PhotoClip.Square
        }
    }
}

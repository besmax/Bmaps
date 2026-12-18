/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample


import kotlin.math.abs
import kotlin.math.roundToInt

private const val columns = 100
private const val pitch = 8
private const val imageBytes = 8 * 8 * 4
private const val cacheBudget = 4096L * imageBytes
private const val frames = 32

private class Scene(val size: Int, val shared: Boolean) {
    val rows = size / columns
    val worldX = FloatArray(size) { (it % columns) * pitch + 3.25f }
    val worldY = IntArray(size) { (it / columns) * pitch }
    val keys = Array(if (shared) 8 else size) { ThumbnailKey(it.toString(), 1, 8) }
}

private data class Frame(
    val visible: Int,
    val animated: Int,
    val maxError: Double,
    val uploads: Long,
    val reuses: Long,
    val cacheBytes: Long,
    val durationNs: Long,
    val heapBytes: Long,
)

private fun pixels(index: Int) = ByteArray(imageBytes) { offset ->
    // A solid RGBA swatch encodes the image index in its RGB channels.
    when (offset % 4) {
        3 -> 0xff.toByte()
        else -> (index ushr (8 * (offset % 4))).toByte()
    }
}

private fun render(scene: Scene, cache: ThumbnailCache<ByteArray>, frame: Int): Frame {
    val start = System.nanoTime()
    val cameraX = minOf(frame, frames - 1 - frame) * pitch
    val cameraY = (scene.rows / 4) * pitch
    val width = 40 * pitch
    val height = (scene.rows / 2) * pitch
    val phase = frame % 4
    val priorUploads = cache.uploads
    val priorReuses = cache.reuses
    var visible = 0
    var animated = 0
    var maxError = 0.0
    for (id in 0 until scene.size) {
        val moving = id % 4 == 0
        val motion = if (moving) phase * 0.125f else 0f
        val x = scene.worldX[id] + motion - cameraX
        val y = scene.worldY[id] - cameraY
        if (x < 0f || x >= width || y !in 0 until height) continue
        visible++
        if (moving) animated++
        val keyIndex = if (scene.shared) id % scene.keys.size else id
        checkNotNull(cache.get(scene.keys[keyIndex], imageBytes.toLong()) { pixels(keyIndex) })

        // Compare the integer anchor to the analytical subpixel pose. Y is integral.
        val expectedX = (id % columns) * pitch - cameraX + 3.25 +
            (if (moving) phase / 8.0 else 0.0)
        maxError = maxOf(maxError, abs(x.roundToInt() - expectedX))
    }
    val duration = System.nanoTime() - start
    val runtime = Runtime.getRuntime()
    return Frame(visible, animated, maxError, cache.uploads - priorUploads,
        cache.reuses - priorReuses, cache.bytes, duration, runtime.totalMemory() - runtime.freeMemory())
}

private fun replay(scene: Scene): List<Frame> {
    val cache = ThumbnailCache<ByteArray>(cacheBudget)
    return List(frames) { render(scene, cache, it) }
}

fun main(args: Array<String>) {
    println("objects,images,frame,visible,animated,cache_bytes,uploads,reuses," +
        "heap_used_bytes,frame_ns,max_anchor_error_px")
    val scenes = listOf(1_000, 10_000, 100_000).flatMap { size ->
        listOf(Scene(size, true), Scene(size, false))
    }
    val order = when (args.toList()) {
        emptyList<String>() -> scenes
        listOf("reverse") -> scenes.reversed()
        else -> error("Expected no arguments or reverse")
    }
    repeat(3) { order.forEach { replay(it) } }
    for (scene in order) {
        val images = if (scene.shared) "shared" else "unique"
        replay(scene).forEachIndexed { index, frame ->
            println(listOf(scene.size, images, index, frame.visible, frame.animated, frame.cacheBytes,
                frame.uploads, frame.reuses, frame.heapBytes, frame.durationNs,
                frame.maxError).joinToString(","))
        }
    }
}

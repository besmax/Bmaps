/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val key = ThumbnailKey("lake", 1, 16)
private fun photo(id: String) = StackPhoto(id, key)
private fun near(actual: Double, expected: Double) = check(abs(actual - expected) < 0.000001)

private fun motion() {
    val stack = PhotoStack(sidePx = 20.0, durationMs = 100)
    var reads = 0
    stack.replace(generateSequence(0) { it + 1 }.map { reads++; photo("$it") })
    check(reads == 3)
    val closed = stack.frame(0)
    check(closed.map { it.slot.photo.id } == listOf("0", "1", "2"))
    check(stack.pick(0.0, 0.0, 0, PhotoClip.Circle)?.id == "2")
    stack.expand(true, 10)
    val middle = stack.frame(60)
    near(middle.last().x, 11.0)
    near(middle.last().y, -2.5)
    near(middle.last().degrees, 15.0)
    stack.expand(true, 60)
    val open = stack.frame(110)
    near(open.first().x, -20.0)
    near(open.last().degrees, 24.0)
    stack.expand(false, 110)
    check(stack.frame(160) == middle)
    stack.expand(true, 160)
    check(stack.frame(160) == middle)
    check(stack.frame(260) == open)
    stack.select("1")
    stack.replace(sequenceOf(photo("2"), photo("1"), photo("0")))
    check(stack.selectedId == "1")
    stack.replace(emptySequence())
    check(stack.selectedId == null && stack.frame(300).isEmpty())
}

private fun clipping() {
    val stack = PhotoStack(20.0, 100)
    stack.replace(sequenceOf(photo("a"), photo("b"), photo("c")))
    stack.expand(true, 0)
    val top = stack.frame(100).last()
    val angle = 24 * kotlin.math.PI / 180
    fun hit(x: Double, y: Double, clip: PhotoClip) =
        stack.pick(top.x + x*cos(angle) - y*sin(angle),
            top.y + x*sin(angle) + y*cos(angle), 100, clip)?.id
    check(hit(9.0, 9.0, PhotoClip.Square) == "c")
    check(hit(9.0, 9.0, PhotoClip.Rounded(4.0)) == null)
    check(hit(9.0, 7.0, PhotoClip.Rounded(4.0)) == "c")
    check(hit(9.0, 7.0, PhotoClip.Circle) == null)
    check(hit(0.0, 9.0, PhotoClip.Circle) == "c")
    check(hit(10.1, 0.0, PhotoClip.Square) == null)
}

private fun resources() {
    val stack = PhotoStack(20.0, 100)
    val cache = ThumbnailCache<String>(byteBudget = 8)
    stack.replace(sequenceOf(photo("a"), photo("b")))
    val (a, b) = stack.frame(0).map { it.slot }
    check(stack.resource(a, cache, 4) { "shared" } == "shared")
    stack.expand(true, 0)
    for (frame in 1L..8) {
        check(stack.resource(stack.frame(frame).last().slot, cache, 4) { error("duplicate") } == "shared")
    }
    val revised = StackPhoto("a", key.copy(revision = 2))
    val larger = StackPhoto("b", key.copy(resolution = 32))
    stack.replace(sequenceOf(revised, larger))
    check(stack.resource(a, cache, 4) { error("stale revision") } == null)
    val (r, l) = stack.frame(9).map { it.slot }
    check(stack.resource(r, cache, 4) { "revision" } == "revision")
    stack.replace(sequenceOf(photo("b"), revised))
    check(stack.resource(b, cache, 4) { error("stale after ABA") } == null)
    val current = stack.frame(9).first().slot
    check(stack.resource(current, cache, 4) { error("reuse after reorder") } == "shared")
    stack.replace(sequenceOf(larger, revised))
    check(stack.resource(l, cache, 4) { error("replaced") } == null)
    val size = stack.frame(10).first().slot
    check(stack.resource(size, cache, 9) { error("oversize") } == null)
    check(stack.resource(size, cache, 4) { "size" } == "size")
    check(stack.resource(r, cache, 4) { "reloaded" } == "reloaded")
    check(cache.bytes == 8L && cache.uploads == 4L && cache.reuses == 9L)
    stack.replace(emptySequence())
    check(stack.resource(r, cache, 4) { error("removed") } == null)
}

fun main() {
    motion()
    clipping()
    resources()
    println("PhotoStack motion, clipping and resources passed")
}

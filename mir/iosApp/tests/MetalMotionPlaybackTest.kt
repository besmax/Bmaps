/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

fun main() {
    val queue = SubmissionQueue<Int>(MotionPath.Late)
    check(queue.submit(1) == 1 && queue.submit(2) == 1 && queue.submit(3) == 2)
    check(queue.submit(4, reset = true) == 4 && queue.submit(5) == 4)
    check(SubmissionQueue<Int>(MotionPath.Live).submit(7) == 7)
    val player = MetalMotionPlayback(Motion.Pan, false)
    check(player.tick(500, 900) == null)
    val first = checkNotNull(player.resize(800, 600, 1_000))
    check(first.marker.x == 400f && first.inputNanos == 1_000L)
    player.tick(1_000_000_000, 1_000_000_111)
    val moving = checkNotNull(player.tick(1_100_000_000, 1_100_000_111))
    check(moving.marker.x == 500f && moving.inputNanos == 1_100_000_111L)
    val held = checkNotNull(player.togglePause(1_120_000_000))
    check(player.paused && held.marker.x == moving.marker.x && held.inputNanos == 1_120_000_000L)
    check(player.tick(1_200_000_000, 1_200_000_111) == null)
    val resized = checkNotNull(player.resize(400, 400, 1_300_000_000))
    check(resized.marker.x == 300f && resized.revision > held.revision)
    val alternate = checkNotNull(player.toggleMode(1_400_000_000))
    check(alternate.alternate && alternate.marker.x == resized.marker.x)
    checkNotNull(player.nextMotion(1_500_000_000))
    check(player.motion == Motion.Zoom)
    player.togglePause(1_600_000_000)
    check(!player.paused)
    player.tick(1_700_000_000, 1_700_000_111)
    check(player.tick(2_200_000_000, 2_200_000_111)?.marker?.x == 296f)
    check(player.resize(0, 0, 2_300_000_000) == null)
    check(player.tick(2_400_000_000, 2_400_000_111) == null)
}

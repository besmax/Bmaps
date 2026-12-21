/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.math.*

/**
 * Channels relative to an unanimated scene item. The default pose displays the base frame.
 * @property x Horizontal marker translation in world units.
 * @property y Vertical marker translation in world units.
 * @property rotation Additional clockwise marker rotation in degrees.
 * @property scale Nonnegative marker size multiplier.
 * @property opacity Marker or path opacity multiplier from zero to one.
 * @property reveal Visible fraction of projected path length, from zero to one.
 * @property imageMix Destination bitmap contribution during a marker crossfade, from zero to one.
 */
data class ScenePose(
    val x: Double = 0.0, val y: Double = 0.0, val rotation: Double = 0.0,
    val scale: Double = 1.0, val opacity: Double = 1.0,
    val reveal: Double = 1.0, val imageMix: Double = 1.0,
) {
    init {
        require(x.isFinite() && y.isFinite() && rotation.isFinite() && scale.isFinite() && scale >= 0)
        require(opacity in 0.0..1.0 && reveal in 0.0..1.0 && imageMix in 0.0..1.0)
    }
}

private data class InterruptedFade(val source: SceneImage, val outgoing: SceneImage, val mix: Double)

private data class Motion(
    val from: ScenePose, val to: ScenePose, val start: Long, val duration: Long,
    val pulse: Double, val spring: Boolean, val previous: SceneImage?,
    val interrupted: InterruptedFade? = null,
) {
    fun active(now: Long) = now - start in 0 until duration

    // The destination bitmap belongs to the base frame and becomes known on first presentation.
    fun resolve(destination: SceneImage): Motion {
        val fade = interrupted ?: return this
        return if (destination === fade.source) {
            copy(from = from.copy(imageMix = 1 - fade.mix), previous = fade.outgoing, interrupted = null)
        } else copy(interrupted = null)
    }

    fun at(now: Long): ScenePose {
        if (!active(now)) return to
        if (now == start) return from
        val t = (now - start).toDouble() / duration
        val eased = t * t * (3 - 2 * t)
        fun mix(a: Double, b: Double) = a * (1 - eased) + b * eased
        val angle = from.rotation.signedDegrees()
        val turn = (to.rotation.signedDegrees() - angle).signedDegrees()
        val progress = if (spring) {
            1 - exp(-6 * t) * (1 - eased) * (cos(12 * t) + .5 * sin(12 * t))
        } else eased
        val scale = (from.scale + (to.scale - from.scale) * progress).coerceAtLeast(0.0)
        return ScenePose(mix(from.x, to.x), mix(from.y, to.y), angle + turn * eased,
            scale * (1 + pulse * sin(PI * t).pow(2)), mix(from.opacity, to.opacity),
            mix(from.reveal, to.reveal), mix(from.imageMix, to.imageMix))
    }
}

/**
 * Caller-driven animation in monotonic nanoseconds. Pass nondecreasing times across all IDs
 * and always sample an unanimated frame. Decreasing timestamps throw [IllegalArgumentException].
 */
class SceneTimeline {
    private val tracks = mutableMapOf<String, Motion>()
    private var last = Long.MIN_VALUE

    private fun advance(now: Long) {
        require(now >= last)
        last = now
    }

    /**
     * Retargets [id] from its pose at [now] toward [target] over [duration] nanoseconds.
     * [pulse] adds a nonnegative peak scale multiplier above the interpolated scale, and [spring]
     * enables scale overshoot. [reducedMotion] or zero duration applies the destination immediately.
     * For image replacement, pass the outgoing [previousImage]. A partial target mix needs an
     * outgoing bitmap, supplied now or retained from the current track.
     */
    fun animate(
        id: String, target: ScenePose, now: Long, duration: Long, pulse: Double = 0.0,
        spring: Boolean = false, reducedMotion: Boolean = false, previousImage: SceneImage? = null,
    ) {
        require(id.isNotBlank() && duration >= 0 && pulse.isFinite() && pulse >= 0)
        advance(now)
        val old = tracks[id]?.let { if (previousImage == null) it else it.resolve(previousImage) }
        val current = old?.at(now) ?: ScenePose()
        // A replacement supplies the outgoing base bitmap. Bound memory to the dominant source and new target.
        val replacing = previousImage != null && (current.imageMix == 1.0 || previousImage !== old?.previous)
        val previous = if (replacing && current.imageMix >= .5) previousImage else old?.previous
        val from = if (replacing && target.imageMix == 1.0) current.copy(imageMix = 0.0) else current
        require(target.imageMix == 1.0 || previous != null)
        require((max(from.scale, target.scale) * (if (spring) 2 else 1) * (1 + pulse)).isFinite())
        val instant = reducedMotion || duration == 0L || (from == target && pulse == 0.0)
        val interrupted = if (!instant && replacing && current.imageMix < 1 && target.imageMix == 1.0) {
            InterruptedFade(requireNotNull(old?.previous), requireNotNull(previousImage), current.imageMix)
        } else null
        val source = previous.takeUnless { instant && target.imageMix == 1.0 }
        tracks[id] = Motion(from, target, now, if (instant) 0 else duration, pulse, spring, source, interrupted)
    }

    /** Freezes [id] at its pose at [now] nanoseconds until retargeted or removed. Unknown IDs are ignored. */
    fun cancel(id: String, now: Long) {
        advance(now)
        val old = tracks[id] ?: return
        val frozen = old.at(now)
        tracks[id] = old.copy(to = frozen, duration = 0, interrupted = null,
            previous = old.previous.takeIf { frozen.imageMix < 1 })
    }

    /** Discards animation state for [id]. Subsequent frames use the unanimated item. */
    fun remove(id: String) { tracks.remove(id) }

    /** Returns whether any track still needs another sample at [now], in nanoseconds. */
    fun running(now: Long): Boolean {
        advance(now)
        return tracks.values.any { it.active(now) }
    }

    /**
     * Applies the tracked poses to unanimated [base] at [now] nanoseconds. Returns [base] itself
     * when there are no tracks. The returned snapshot also supplies the geometry for picking.
     */
    fun sample(base: SceneFrame, now: Long): SceneFrame {
        advance(now)
        if (tracks.isEmpty()) return base
        val animated = base.items.map { item ->
            val track = tracks[item.id] ?: return@map item
            val motion = if (item is MarkerItem) track.resolve(item.image) else track
            if (motion !== track) tracks[item.id] = motion
            if (!motion.active(now) && motion.to.imageMix == 1.0 && motion.previous != null) {
                tracks[item.id] = motion.copy(previous = null)
            }
            val pose = motion.at(now)
            val alpha = item.opacity * pose.opacity
            when (item) {
                is ImageItem -> item.copy(
                    center = base.viewport.translate(item.center, pose),
                    widthPx = item.widthPx * pose.scale, heightPx = item.heightPx * pose.scale,
                    rotation = item.rotation + pose.rotation, opacity = alpha,
                )
                is MarkerItem -> {
                    val center = base.viewport.translate(item.center, pose)
                    item.copy(center = center, sizePx = item.sizePx * pose.scale, opacity = alpha,
                        rotation = item.rotation + pose.rotation, imageMix = pose.imageMix,
                        previousImage = motion.previous.takeIf { pose.imageMix < 1.0 })
                }
                is PathItem -> item.copy(opacity = alpha, points = revealed(pose.reveal, item),
                    closed = item.closed && pose.reveal == 1.0)
            }
        }
        return SceneFrame(base.viewport, animated, base.isolation)
    }
}

private fun SceneViewport.translate(center: ScenePoint, pose: ScenePose): ScenePoint {
    if (pose.x == 0.0 && pose.y == 0.0) return center
    val point = unproject(center)
    return project(ScenePoint(point.x + pose.x, point.y + pose.y))
}

private fun revealed(fraction: Double, path: PathItem): List<ScenePoint> {
    if (fraction == 1.0) return path.points
    if (fraction == 0.0) return emptyList()
    val points = if (path.closed) path.points + path.points.first() else path.points
    fun length(i: Int) = hypot(points[i].x - points[i-1].x, points[i].y - points[i-1].y)
    var left = (1..points.lastIndex).sumOf(::length) * fraction
    return buildList {
        add(points.first())
        for (i in 1..points.lastIndex) {
            if (left <= 0) break
            val distance = length(i)
            val a = points[i-1]
            val b = points[i]
            if (left >= distance) add(b) else {
                val ratio = left / distance
                add(ScenePoint(a.x + (b.x-a.x)*ratio, a.y + (b.y-a.y)*ratio))
            }
            left -= distance
        }
    }
}

// Two turns preserve ties to even at half turns and keep arithmetic bounded.
private fun Double.signedDegrees(): Double {
    val degrees = this % 720.0
    return degrees - round(degrees / 360.0) * 360.0
}

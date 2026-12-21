/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import bmaps.feature.viewer.generated.resources.*
import kotlin.math.abs
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun viewerImmersiveGesture(immersive: Boolean, onToggle: () -> Unit, tiltEnabled: Boolean = false): Modifier {
    val toggle by rememberUpdatedState(onToggle)
    val actionLabel = stringResource(
        if (immersive) Res.string.viewer_show_controls else Res.string.viewer_hide_controls
    )
    return Modifier.semantics {
        customActions = listOf(CustomAccessibilityAction(actionLabel) { toggle(); true })
    }.pointerInput(tiltEnabled) {
        val required = if (tiltEnabled) 3 else 2
        val distance = maxOf(48.dp.toPx(), viewConfiguration.touchSlop * 3)
        val separationTolerance = viewConfiguration.touchSlop * 2
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var origins: Map<PointerId, Offset>? = null
            var rejected = false
            var triggered = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val fingers = event.changes.filter { it.pressed }
                if (triggered) {
                    event.changes.forEach { it.consume() }
                } else if (!rejected) {
                    val start = origins
                    when {
                        fingers.size > required -> rejected = true
                        start != null && (fingers.size != required || fingers.any { it.id !in start }) -> rejected = true
                        fingers.size == required && start == null -> origins = fingers.associate { it.id to it.position }
                        fingers.size == required && start != null -> {
                            val deltas = fingers.map { it.position - start.getValue(it.id) }
                            when (immersiveSwipe(tiltEnabled, deltas, distance, separationTolerance)) {
                                SwipeDecision.Wait -> Unit
                                SwipeDecision.Reject -> rejected = true
                                SwipeDecision.Toggle -> {
                                    triggered = true
                                    event.changes.forEach { it.consume() }
                                    toggle()
                                }
                            }
                        }
                    }
                }
            } while (event.changes.any { it.pressed })
        }
    }
}

internal enum class SwipeDecision { Wait, Reject, Toggle }

internal fun immersiveSwipe(
    tiltEnabled: Boolean, motion: List<Offset>, distance: Float, separationTolerance: Float,
): SwipeDecision {
    if (motion.size != (if (tiltEnabled) 3 else 2)) return SwipeDecision.Reject
    for (i in motion.indices) {
        if (abs(motion[i].x) > distance) return SwipeDecision.Reject
        for (j in 0 until i) {
            if ((motion[i] - motion[j]).getDistance() > separationTolerance) return SwipeDecision.Reject
        }
    }
    return if (motion.all { abs(it.y) >= distance && it.y * motion.first().y > 0 && abs(it.x) < abs(it.y) / 2 })
        SwipeDecision.Toggle else SwipeDecision.Wait
}

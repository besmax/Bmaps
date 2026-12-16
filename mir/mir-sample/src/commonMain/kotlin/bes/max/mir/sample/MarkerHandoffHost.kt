/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Wrap one GPU map with a single-action fixed panel. In [map], draw the selected
 * preview only for showGpuPreview. Capture activatePreview at pointer down and
 * pass it the ID from the native pick on release. Route new picks to state.select.
 * Leave other symbols in the batch.
 *
 * [previewBounds] supplies map-local pixels for accessibility, never for native
 * picking. [panel] supplies visual content only. Emit no content until ready.
 * Provide localized [description] and [actionLabel] for the current owner.
 */
@Composable
fun MarkerHandoffHost(
    state: MarkerHandoffState,
    previewBounds: IntRect,
    description: String,
    actionLabel: String,
    onActivate: (Long) -> Unit,
    modifier: Modifier = Modifier,
    map: @Composable (selection: MarkerHandoffSelection?, activatePreview: (Long) -> Boolean) -> Unit,
    panel: @Composable (Long) -> Unit,
) {
    val selected = state.selection
    val action = rememberUpdatedState(onActivate)
    Box(modifier) {
        map(selected) { hit ->
            selected != null && selected.target.id == hit &&
                state.activate(selected, MarkerHandoffOwner.Gpu, action.value)
        }
        if (selected != null) key(state, selected.target.id) {
            val target = selected.target
            val scope = rememberCoroutineScope()
            val placement = remember(target) { PanelPlacement(scope, state, target) }
            Layout(
                modifier = Modifier.matchParentSize(),
                content = {
                    MarkerHandoffAction(state, selected, description, actionLabel, onActivate)
                    if (target.settled) key(target) {
                        DisposableEffect(target) { onDispose(placement::clear) }
                        Box(Modifier.clearAndSetSemantics {}) { panel(target.id) }
                        if (selected.showPanel) BasicText(actionLabel, Modifier.clearAndSetSemantics {})
                    }
                },
            ) { children, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val body = children.getOrNull(1)?.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val ready = body != null && body.width > 0 && body.height > 0
                // Keep the action visible until the next frame returns ownership to the map.
                val visible = when {
                    !selected.showPanel -> null
                    ready -> body
                    else -> children[2].measure(constraints.copy(minWidth = 0, minHeight = 0))
                }
                val bounds = if (visible == null) {
                    previewBounds
                } else {
                    val left = (width - visible.width) / 2
                    IntRect(left, height - visible.height, left + visible.width, height)
                }
                val control = children.first().measure(
                    Constraints.fixed(bounds.width.coerceIn(0, width), bounds.height.coerceIn(0, height)),
                )
                layout(width, height) {
                    visible?.place(bounds.left, bounds.top)
                    control.place(bounds.left, bounds.top)
                    if (body != null) placement.update(ready, selected.showPanel)
                }
            }
        }
    }
}

private class PanelPlacement(
    private val scope: CoroutineScope,
    private val state: MarkerHandoffState,
    private val target: MarkerHandoffTarget,
) {
    private var promotion: Job? = null

    private var requested: Boolean? = null

    fun update(ready: Boolean, showing: Boolean) {
        if (requested == ready && promotion?.isActive == true) return
        promotion?.cancel()
        if (ready == showing) return
        requested = ready
        promotion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withFrameNanos { state.panelPlaced(target, ready) }
        }
    }

    fun clear() {
        promotion?.cancel()
        promotion = null
        state.panelPlaced(target, false)
    }
}

@Composable
private fun MarkerHandoffAction(
    state: MarkerHandoffState,
    selected: MarkerHandoffSelection,
    description: String,
    actionLabel: String,
    onActivate: (Long) -> Unit,
) {
    val focus = remember { FocusRequester() }
    val input = remember { MarkerHandoffInput(state) }
    val action = rememberUpdatedState(onActivate)
    val pointer = if (selected.showPanel) {
        Modifier.pointerInput(selected) {
            detectTapGestures {
                state.activate(selected, MarkerHandoffOwner.Panel, action.value)
            }
        }
    } else {
        Modifier
    }
    Box(
        Modifier.focusRequester(focus)
            .onFocusChanged { if (!it.isFocused) input.focusLost() }
            .onKeyEvent { input.key(selected, it.key, it.type, action.value) }
            .semantics {
                role = Role.Button
                contentDescription = description
                onClick(actionLabel) { state.activate(selected, selected.owner, action.value) }
            }
            .focusable()
            .then(pointer),
    )
    LaunchedEffect(focus) { focus.requestFocus() }
}

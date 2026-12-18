/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bes.max.bmaps.core.mapengine.*
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.*
import org.jetbrains.compose.resources.stringResource

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState

@Composable
internal fun LabEditBar(draft: MirLabEdit, center: MapPoint, update: (MirLabEdit) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton({ update(if (draft.moving) draft.cancelMove() else draft.beginMove()) }, enabled = draft.selectedId != null) {
            Text(stringResource(if (draft.moving) Res.string.lab_tap else Res.string.lab_move))
        }
        TextButton({ update(draft.insert(center)) }) { Text(stringResource(Res.string.lab_insert)) }
        TextButton({ update(draft.remove()) }, enabled = draft.selectedId != null && draft.vertices.size > 2) {
            Text(stringResource(Res.string.lab_remove))
        }
        TextButton({ update(draft.undo()) }, enabled = draft.canUndo) { Text(stringResource(Res.string.lab_undo)) }
    }
}

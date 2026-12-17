/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import bmaps.feature.viewer.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun OfflineRendererControl(mir: Boolean, select: (Boolean) -> Unit) {
    Text(stringResource(Res.string.offline_viewer_renderer))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !mir, onClick = { select(false) }, label = { Text(stringResource(Res.string.offline_viewer_renderer_reference)) })
        FilterChip(selected = mir, onClick = { select(true) }, label = { Text(stringResource(Res.string.offline_viewer_renderer_mir)) })
    }
}

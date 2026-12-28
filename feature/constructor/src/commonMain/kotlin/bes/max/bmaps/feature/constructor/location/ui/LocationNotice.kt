/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.location.ui
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import bmaps.feature.constructor.generated.resources.*
import bes.max.bmaps.core.location.*
import bes.max.bmaps.core.ui.components.MapStatusNotice
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LocationNotice(
    status: LocationStatus,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (status == LocationStatus.ACTIVE) return
    val label = if (status.action == LocationAction.UseLocation) Res.string.location_retry else Res.string.location_settings
    MapStatusNotice(
        message = stringResource(locationMessage(status)),
        busy = status == LocationStatus.WAITING,
        modifier = modifier,
        actionLabel = stringResource(label),
        onAction = onAction,
    )
}

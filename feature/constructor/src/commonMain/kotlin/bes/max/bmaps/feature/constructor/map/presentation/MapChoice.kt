/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.map.presentation

import bes.max.bmaps.core.mapengine.TileContentKind
import bes.max.bmaps.core.mapengine.ZoomRange
import bes.max.bmaps.domain.providers.*
import bmaps.feature.constructor.generated.resources.*
import org.jetbrains.compose.resources.StringResource

data class MapChoice(val provider: TileProvider, val style: TileStyle) {
    internal val downloadRange: ZoomRange get() {
        val limits = provider.configFor(style).levelLimits
        return ZoomRange(limits.levelMin, limits.levelMax ?: limits.levelMin)
    }
    val detailLevel get() = provider.configFor(style).levelLimits.levelMax?.takeIf {
        style.content.isBasicVector && it in 0..49
    }
    val supportsAreaSelection get() = style.content.kind == TileContentKind.RASTER || id == BuiltInProviders.openFreeMapId
    val id get() = ProviderStyleId(provider.id, style.id)
    val unavailableReason: StringResource? get() = when (id.onlineMapAvailability()) {
        OnlineMapAvailability.AVAILABLE, OnlineMapAvailability.ACCOUNT_KEY_REQUIRED -> null
        OnlineMapAvailability.PROVIDER_PERMISSION_REQUIRED -> Res.string.provider_permission_required
        OnlineMapAvailability.ESRI_LICENSE_REQUIRED -> Res.string.arcgis_unavailable
        OnlineMapAvailability.YANDEX_INTEGRATION_REQUIRED -> Res.string.yandex_unavailable
    }

    internal val display = MapSourceUi(
        provider.id.value, style.id.value, provider.name, style.name,
        provider.capabilitiesFor(style).policyUrl, style.endpoint.credential?.key,
        id.onlineMapAvailability() == OnlineMapAvailability.ACCOUNT_KEY_REQUIRED,
        supportsAreaSelection, unavailableReason,
    )
}

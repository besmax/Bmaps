/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.mir.graphics.StandardPoi
import kotlin.math.floor
import kotlin.math.log2

internal fun vectorPoiPages() = StandardPoi.pages()

internal fun MapCameraSnapshot.poiZoom(): Int =
    floor(pyramid.levels.max + log2(fitScale * viewport.scale)).toInt()

internal fun mapPoiCategory(raw: String?): String = when (raw?.lowercase()) {
    "food", "food_and_drink", "cafe", "restaurant", "fast_food", "bar", "pub", "bakery" -> "food"
    "lodging", "accommodation", "hotel", "hostel", "motel", "guest_house" -> "lodging"
    "transport", "bus", "bus_stop", "bus_station", "railway", "station", "airport", "aerodrome",
    "aerodrome_label", "parking", "bicycle_parking", "fuel" -> "transport"
    "health", "healthcare", "hospital", "clinic", "doctor", "doctors", "pharmacy" -> "health"
    "outdoors", "park", "peak", "mountain_peak", "viewpoint", "camp_site", "picnic_site", "shelter",
    "water", "toilets", "information" -> "outdoors"
    "shopping", "shop", "mall", "supermarket", "convenience", "grocery" -> "shopping"
    "education", "culture" -> "culture"
    else -> "other"
}

internal fun mapPoiIcon(primary: String?, subtype: String?): String =
    specificIcon(subtype) ?: specificIcon(primary) ?: mapPoiCategory(primary).takeUnless { it == "other" }
    ?: mapPoiCategory(subtype)

private fun specificIcon(type: String?) = when (val key = type?.lowercase()) {
    "parking", "bicycle_parking", "fuel", "toilets", "information", "cafe" -> key
    "drinking_water", "water_point" -> "water"
    "education", "school", "college", "university", "kindergarten" -> "education"
    "culture", "museum", "theatre", "library", "arts_centre" -> "culture"
    else -> null
}

internal fun sourcePoiIcon(layer: String, primary: String?, subtype: String?): String {
    val icon = mapPoiIcon(primary, subtype)
    return if (icon == "other") mapPoiCategory(layer) else icon
}

internal fun MapWindow.supportsPoiLayout(): Boolean {
    val width = right - left
    val height = bottom - top
    return width.isFinite() && height.isFinite() && width > 0 && height > 0
}

private const val POI_MIN_ZOOM = 16

internal fun MapCameraSnapshot.poiLayerZoom(): Int? {
    if (layout.width <= 0 || layout.height <= 0 || !visibleWindow.supportsPoiLayout()) return null
    return poiZoom().takeIf { it >= POI_MIN_ZOOM }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.overlay.MapMarkerArtwork
import bes.max.bmaps.core.mapengine.overlay.MapPhotoLayout

internal fun MirLabNativeArt.photoMarker(index: Int, sizePx: Float): MapMarkerArtwork {
    val layout = labPhotoLayout(index)
    return photo(index, layout, sizePx)
}

private fun labPhotoLayout(index: Int) = MapPhotoLayout.entries.getOrNull(index.mod(7) - 4)

internal fun labPhotoPages(id: String): List<String> {
    val index = id.toIntOrNull()?.takeIf { it >= 0 } ?: return emptyList()
    return if (labPhotoLayout(index) == null) listOfNotNull(mirLabPhotoPath(id))
    else List(4) { requireNotNull(mirLabPhotoPath(it.toString())) }
}

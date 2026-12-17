/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import bes.max.bmaps.core.mapengine.MapMarkerArtwork
import bes.max.bmaps.core.mapengine.MapPhotoLayout

internal fun MirLabNativeArt.photoMarker(index: Int, sizePx: Float): MapMarkerArtwork {
    val layout = MapPhotoLayout.entries.getOrNull(index.mod(7) - 4)
    return photo(index, layout, sizePx)
}

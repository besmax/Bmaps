/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.ui

import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind

internal class ObjectBrowserActions(
    val panel: (Boolean) -> Unit,
    val retry: () -> Unit,
    val visibility: (AnnotationKind, Boolean) -> Unit,
    val select: (String) -> Unit,
    val exportGeoJson: () -> Unit,
)

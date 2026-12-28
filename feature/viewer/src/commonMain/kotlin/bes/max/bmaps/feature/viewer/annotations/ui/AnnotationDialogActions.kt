/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.ui

import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind

internal class AnnotationDialogActions(
    val draft: DraftActions,
    val browser: ObjectBrowserActions,
    val create: (AnnotationKind) -> Unit,
    val closeChooser: () -> Unit,
    val confirmDelete: (String, Boolean) -> Unit,
    val delete: (String) -> Unit,
    val geoJson: (Boolean) -> Unit,
    val geoJsonText: (String) -> Unit,
    val importAnnotations: () -> Unit,
    val requestDiscard: (Boolean) -> Unit,
    val cancel: () -> Unit,
)

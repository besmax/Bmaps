/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import bes.max.bmaps.feature.viewer.annotations.presentation.AnnotationEditorViewModel
import bes.max.bmaps.feature.viewer.annotations.ui.AnnotationDialogActions
import bes.max.bmaps.feature.viewer.annotations.ui.DraftActions
import bes.max.bmaps.feature.viewer.annotations.ui.DrawingCallbacks
import bes.max.bmaps.feature.viewer.annotations.ui.ObjectBrowserActions
import bes.max.bmaps.feature.viewer.map.presentation.ViewerViewModel

internal fun AnnotationEditorViewModel.drawingCallbacks() = DrawingCallbacks(
    addPoint = this::addPoint,
    manualPoint = this::manualPoint,
    markerProperties = this::markerProperties,
    placeMarker = this::placeMarker,
    save = this::save,
    requestDiscard = { requestDiscard() },
    centerMode = this::centerMode,
    undo = this::undo,
    redo = this::redo,
    properties = this::properties,
)

internal fun AnnotationEditorViewModel.dialogActions(): AnnotationDialogActions {
    val draft = DraftActions(
        name = this::name,
        description = this::description,
        color = this::color,
        icon = this::icon,
        replaceVertex = this::replaceVertex,
        removeVertex = this::removeVertex,
        properties = this::properties,
        undo = this::undo,
        save = this::save,
        requestDiscard = { requestDiscard() },
    )
    val browser = ObjectBrowserActions(
        panel = this::panel,
        retry = this::retry,
        visibility = this::visibility,
        select = { select(it) },
        exportGeoJson = this::exportGeoJson,
    )
    return AnnotationDialogActions(
        draft, browser, this::create, this::closeChooser, this::confirmDelete,
        this::delete, this::geoJson, this::geoJsonText, this::importAnnotations,
        this::requestDiscard, this::cancel,
    )
}

internal fun ViewerViewModel.layerActions() = LayerActions(
    dismissLayers = this::dismissLayers,
    showReliefSettings = this::showReliefSettings,
    selectRegion = this::selectRegion,
    saveLayers = this::saveLayers,
    selectLevel = this::selectLevel,
    layerAppearance = this::layerAppearance,
    previewLayers = this::previewLayers,
    moveLayer = this::moveLayer,
)

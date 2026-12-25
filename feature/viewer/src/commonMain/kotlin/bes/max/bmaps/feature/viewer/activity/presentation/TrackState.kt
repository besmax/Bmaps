/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import org.jetbrains.compose.resources.StringResource

@Immutable
internal data class TrackState(
    val start: TrackStartSelection? = null,
    val draft: TrackStartDraft? = null,
    val markerCourse: Float? = null,
    val packageId: String? = null,
    val panelCollapsed: Boolean = false,
    val expanded: Boolean = false,
    val menu: Boolean = false,
    val preparing: Boolean = false,
    val choosing: Boolean = false,
    val correcting: Boolean = false,
    val finishConfirmation: Boolean = false,
    val details: Boolean = false,
    val busy: Boolean = false,
    val following: Boolean = false,
    val profile: Int = 0,
    val reverse: Boolean = false,
    val selectedAnnotationId: String? = null,
    val selectedAnnotationLength: String? = null,
    val route: TrackRouteDisplay? = null,
    val routes: ImmutableList<TrackRouteItem> = persistentListOf(),
    val moreRoutes: Boolean = false,
    val coverageMissing: Boolean = false,
    val metrics: TrackMetrics? = null,
    val preview: ImmutableList<TrackLine> = persistentListOf(),
    val planned: ImmutableList<TrackLine> = persistentListOf(),
    val guidance: ImmutableList<TrackLine> = persistentListOf(),
    val recorded: ImmutableList<TrackLine> = persistentListOf(),
    val position: TrackCoordinate? = null,
    val positionId: String? = null,
    val error: StringResource? = null,
) {
    private val current get() = draft?.selection ?: draft?.lastHitOnMiss ?: start
    val pickingStart get() = draft != null
    val pickLoading get() = draft?.loading == true
    val pickOptions get() = draft?.options ?: persistentListOf()
    val pickOption get() = draft?.index ?: 0
    val segment get() = current?.pick?.segment ?: 0
    val edge get() = current?.pick?.edge ?: 0
    val startFraction get() = current?.pick?.fraction ?: 0.0
    val startCoordinate get() = current?.pick?.coordinate
    val startDistance get() = current?.distance ?: "0.0"
    val startBearing get() = current?.pick?.bearing?.let { (it + if (reverse) 180f else 0f) % 360f }
    val selectedSection get() = current?.section ?: persistentListOf()
}

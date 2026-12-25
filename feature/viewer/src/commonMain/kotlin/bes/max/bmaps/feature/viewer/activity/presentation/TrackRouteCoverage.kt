/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.positionOf
import bes.max.bmaps.domain.activity.model.ActivityRoute
import kotlinx.coroutines.*

internal class TrackRouteCoverage(
    private val scope: CoroutineScope,
    private val reportMissing: (Boolean) -> Unit,
) {
    private var coveragePyramid: TilePyramid? = null
    private var coverageJob: Job? = null

    fun mapCoverage(pyramid: TilePyramid?, route: ActivityRoute?) {
        if (coveragePyramid == pyramid) return
        coveragePyramid = pyramid
        update(route)
    }

    fun update(route: ActivityRoute?) {
        coverageJob?.cancel()
        val pyramid = coveragePyramid
        coverageJob = scope.launch {
            val missing = withContext(Dispatchers.Default) {
                route?.segments?.any { segment ->
                    segment.vertices.any { pyramid?.positionOf(it.coordinate) == null }
                } == true
            }
            reportMissing(missing)
        }
    }
}

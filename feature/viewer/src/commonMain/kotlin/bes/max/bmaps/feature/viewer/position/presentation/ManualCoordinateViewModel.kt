/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.position.presentation

import bes.max.bmaps.core.mapengine.projection.ProjTransformerFactory
import androidx.lifecycle.ViewModel
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.mapengine.*
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.StringResource

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class ManualCoordinateViewModel(private val transformers: ProjTransformerFactory) : ViewModel() {
    internal suspend fun resolve(input: ProjectedCoordinate, pyramid: TilePyramid): PositionResolution {
        val result = try {
            val session = transformers.openSession()
            try {
                session.transform(input, CoordinateSystemId.Wgs84)
            } finally {
                session.close()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            TransformResult.Failed
        }
        val error = when (result) {
            is TransformResult.Success -> {
                val point = pyramid.coveredCoordinate(result.coordinate)
                if (point != null) return PositionResolution.Found(point)
                Res.string.manual_position_outside
            }
            TransformResult.UnsupportedCoordinateSystem -> Res.string.position_coordinates_unsupported
            TransformResult.OutsideCoverage -> Res.string.position_transform_outside
            TransformResult.MissingTransformationData -> Res.string.position_transform_resources_missing
            TransformResult.Failed -> Res.string.position_transform_failed
        }
        return PositionResolution.Error(error)
    }
}

internal sealed interface PositionResolution {
    data class Found(val point: GeographicCoordinate) : PositionResolution
    data class Error(val message: StringResource) : PositionResolution
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.domain.mapbuilder.model

import bes.max.bmaps.core.mapengine.BoundingBox
import bes.max.bmaps.core.mapengine.CoordinateSystemId
import bes.max.bmaps.core.mapengine.TileContentDescriptor
import bes.max.bmaps.core.mapengine.TileContentKind
import bes.max.bmaps.core.mapengine.TileRowOrigin
import bes.max.bmaps.core.mapengine.ZoomRange
import bes.max.bmaps.domain.mapbuilder.elevation.relief.ElevationReliefStyle
import bes.max.bmaps.domain.providers.Attribution
import bes.max.bmaps.domain.providers.BuiltInProviders
import bes.max.bmaps.domain.providers.ProviderStyleId
import kotlinx.serialization.Serializable

@Serializable
data class PackageId(val value: String)

@Serializable
data class LayerId(val value: String)

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
data class PackageSizePolicy(
    @kotlinx.serialization.json.JsonNames("maxBytes")
    val maxLayerBytes: Long = MAX_LAYER_BYTES,
) {
    val effectiveLayerLimit: Long get() = if (ENFORCE_LAYER_SIZE_LIMIT) minOf(maxLayerBytes, MAX_LAYER_BYTES) else Long.MAX_VALUE
    companion object {
        const val MAX_LAYER_BYTES: Long = 300_000_000L
        const val ENFORCE_LAYER_SIZE_LIMIT: Boolean = false
    }
}

@Serializable
data class PackageAsset(val relativePath: String, val sizeBytes: Long, val sha256: String? = null)

@Serializable
data class PackageLayer(
    val id: LayerId,
    val name: String,
    val source: ProviderStyleId?,
    val tiles: PackageAsset,
    val bounds: BoundingBox,
    val zoomRange: ZoomRange,
    val content: TileContentDescriptor = TileContentDescriptor(),
    val coordinateSystem: CoordinateSystemId = CoordinateSystemId.WebMercator,
    val rowOrigin: TileRowOrigin = TileRowOrigin.BOTTOM,
    val tileWidth: Int = 256,
    val tileHeight: Int = 256,
    val visible: Boolean = true,
    val opacity: Double = 1.0,
    val attribution: List<Attribution> = emptyList(),
    val zoomLevels: Set<Int> = emptySet(),
    val tileCount: Long? = null,
    val renderOrder: Int = 0,
    val elevationRelief: ElevationReliefStyle? = null,
)

@Serializable
data class PackageManifest(
    val schemaVersion: Int,
    val id: PackageId,
    val name: String,
    val bounds: BoundingBox,
    val zoomRange: ZoomRange,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val layers: List<PackageLayer>,
    val annotations: PackageAsset? = null,
    val elevation: PackageAsset? = null,
    val auxiliaryAssets: List<PackageAsset> = emptyList(),
    val sizePolicy: PackageSizePolicy = PackageSizePolicy(),
    val elevationDataset: bes.max.bmaps.domain.providers.ElevationDataset = bes.max.bmaps.domain.providers.ElevationDataset.NONE,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
    }
}

val PackageLayer.isDownloadedVector: Boolean
    get() = content.isBasicVector && source == BuiltInProviders.openFreeMapId

enum class ManifestCompatibility { SUPPORTED, UNSUPPORTED_VERSION, UNSUPPORTED_TILE_CONTENT }

fun PackageManifest.compatibility(): ManifestCompatibility = when {
    schemaVersion != PackageManifest.CURRENT_SCHEMA_VERSION -> ManifestCompatibility.UNSUPPORTED_VERSION
    layers.any { layer ->
        val content = layer.content
        when (content.kind) {
            TileContentKind.RASTER -> content.rasterFormats.isEmpty() || content.vectorStyle != null
            TileContentKind.VECTOR -> !content.isBasicVector || layer.tileWidth != 512 ||
                (layer.source != null && (!layer.isDownloadedVector || layer.zoomRange.max > 14 ||
                    layers.first() != layer || layers.drop(1).any { it.elevationRelief == null } || layer.attribution.isEmpty())) ||
                layer.tileHeight != 512 || layer.zoomRange.max > 30 || layer.elevationRelief != null
        }
    } ->
        ManifestCompatibility.UNSUPPORTED_TILE_CONTENT
    else -> ManifestCompatibility.SUPPORTED
}

@Serializable
enum class PackageState { BUILDING, PAUSED, FINALIZING, READY, FAILED, DELETING, CORRUPT, MISSING }

enum class MapAvatar(val storageKey: String) {
    MAP("map"), MOUNTAIN("mountain"), FOREST("forest"), WATER("water"), CITY("city"), CAMP("camp")
}

@Serializable
data class PackageSummary(
    val id: PackageId,
    val name: String,
    val bounds: BoundingBox?,
    val state: PackageState,
    val sizeBytes: Long,
    val updatedAtEpochMillis: Long,
    val hasElevationData: Boolean = false,
    val totalTiles: Long = 0,
    val downloadedTiles: Long = 0,
    val failedTiles: Long = 0,
    val favourite: Boolean = false,
    val avatarKey: String = "map",
    val zoomLevels: Set<Int> = emptySet(),
) {
    val missingTiles: Long get() = (totalTiles - downloadedTiles).coerceAtLeast(0)
}

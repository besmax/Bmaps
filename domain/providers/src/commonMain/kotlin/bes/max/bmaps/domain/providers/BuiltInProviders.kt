/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.domain.providers

import bes.max.bmaps.core.mapengine.RasterTileFormat
import bes.max.bmaps.core.mapengine.TileContentDescriptor
import bes.max.bmaps.core.mapengine.TileContentKind

object BuiltInProviders {
    private val osmAttribution =
        Attribution("© OpenStreetMap contributors", "https://www.openstreetmap.org/copyright")
    private val png = TileContentDescriptor(rasterFormats = setOf(RasterTileFormat.PNG))

    val osm = TileProvider(
        id = ProviderId("osm"),
        name = "OSM",
        styles = listOf(
            TileStyle(
                id = StyleId("world-street-map"),
                name = "WorldStreetMap",
                endpoint = TileEndpoint("https://tile.openstreetmap.org/{z}/{x}/{y}.png"),
                content = png,
            ),
            TileStyle(
                id = StyleId("osmand-hd"),
                name = "OsmAndHd",
                endpoint = TileEndpoint("https://tile.osmand.net/hd/{z}/{x}/{y}.png"),
                content = png,
                configOverride = ProviderConfig(
                    levelLimits = LevelLimitsConfig(1, 19),
                    tileMatrix = TileMatrixConfig(tileWidth = 512, tileHeight = 512),
                ),
                attributionOverride = listOf(
                    osmAttribution,
                    Attribution("OsmAnd", "https://osmand.net/")
                ),
                capabilitiesOverride = ProviderCapabilities(policyUrl = "https://osmand.net/docs/user/map/raster-maps/"),
            ),
        ),
        config = ProviderConfig(levelLimits = LevelLimitsConfig(0, 19)),
        requestPolicy = TileRequestPolicy(cachePublicResponses = true),
        attribution = listOf(osmAttribution),
        capabilities = ProviderCapabilities(
            offlineDownload = OfflineDownloadPermission.PROHIBITED,
            policyUrl = "https://operations.osmfoundation.org/policies/tiles/",
            requiresIdentifyingUserAgent = true,
        ),
    )

    val arcGis = TileProvider(
        id = ProviderId("arcgis"),
        name = "ArcGIS",
        styles = listOf(
            TileStyle(
                id = StyleId("world-imagery"),
                name = "Satellite",
                endpoint = TileEndpoint("https://services.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"),
                content = TileContentDescriptor(rasterFormats = setOf(RasterTileFormat.JPEG)),
            ),
        ),
        config = ProviderConfig(levelLimits = LevelLimitsConfig(0, 19)),
        attribution = listOf(
            Attribution(
                "Esri, Vantor, Earthstar Geographics, and the GIS User Community",
                "https://services.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer"
            )
        ),
        capabilities = ProviderCapabilities(
            offlineDownload = OfflineDownloadPermission.ALLOWED,
            policyUrl = "https://www.esri.com/en-us/legal/terms/full-master-agreement"
        ),
    )

    val yandex = TileProvider(
        id = ProviderId("yandex"),
        name = "Yandex",
        styles = listOf(
            TileStyle(
                id = StyleId("map"),
                name = "Map",
                endpoint = TileEndpoint(
                    urlTemplate = "https://tiles.api-maps.yandex.ru/v1/tiles/",
                    queryTemplates = mapOf("x" to "{x}", "y" to "{y}", "z" to "{z}", "l" to "map"),
                    parameters = listOf(
                        EndpointParameter("lang", "en_US", required = true),
                        EndpointParameter("scale", "1.0"),
                        EndpointParameter("projection", "web_mercator"),
                        EndpointParameter("maptype", "map"),
                    ),
                    credential = CredentialReference("yandex-api-key", "apikey"),
                ),
                content = png,
            ),
        ),
        config = ProviderConfig(levelLimits = LevelLimitsConfig(0, 20)),
        attribution = listOf(
            Attribution(
                "© Yandex",
                "https://yandex.com/maps/",
                requiresLogo = true
            )
        ),
        capabilities = ProviderCapabilities(
            offlineDownload = OfflineDownloadPermission.ALLOWED,
            policyUrl = "https://yandex.com/legal/maps_api/"
        ),
    )

    val thunderforest = TileProvider(
        id = ProviderId("thunderforest"),
        name = "Thunderforest",
        styles = listOf(
            TileStyle(
                id = StyleId("atlas"),
                name = "Atlas",
                endpoint = TileEndpoint(
                    urlTemplate = "https://api.thunderforest.com/atlas/{z}/{x}/{y}.png",
                    credential = CredentialReference("thunderforest-api-key", "apikey"),
                ),
                content = png,
            ),
        ),
        config = ProviderConfig(levelLimits = LevelLimitsConfig(0, 22)),
        attribution = listOf(
            Attribution("© Thunderforest", "https://www.thunderforest.com/"),
            osmAttribution
        ),
        capabilities = ProviderCapabilities(
            offlineDownload = OfflineDownloadPermission.ALLOWED,
            policyUrl = "https://www.thunderforest.com/terms/"
        ),
    )

    val openFreeMapId = ProviderStyleId(ProviderId("openfreemap"), StyleId("vector"))
    const val VECTOR_AREA_TILES = 3000L
    const val VECTOR_AREA_BYTES = 50_000_000L

    val openFreeMap = TileProvider(
        id = openFreeMapId.provider,
        name = "OpenFreeMap",
        styles = listOf(
            TileStyle(
                id = openFreeMapId.style,
                name = "Vector",
                endpoint = TileEndpoint(OpenFreeMapTiles.CATALOG),
                content = TileContentDescriptor(TileContentKind.VECTOR, emptySet(), TileContentDescriptor.BASIC_VECTOR_STYLE),
            ),
        ),
        config = ProviderConfig(
            levelLimits = LevelLimitsConfig(0, 14),
            scaleLimits = ScaleLimitsConfig(maxScale = 32768.0),
            tileMatrix = TileMatrixConfig(tileWidth = 512, tileHeight = 512),
        ),
        requestPolicy = TileRequestPolicy(cachePublicResponses = true, maxConcurrentRequests = 4, maxTileBytes = 2097152),
        attribution = listOf(
            Attribution("OpenFreeMap", "https://openfreemap.org/"),
            Attribution("© OpenMapTiles", "https://openmaptiles.org/"),
            osmAttribution,
        ),
        capabilities = ProviderCapabilities(
            policyUrl = "https://openfreemap.org/tos/",
            requiresIdentifyingUserAgent = true,
            offlineDownload = OfflineDownloadPermission.ALLOWED,
        ),
    )

    val all: List<TileProvider> = listOf(osm, arcGis, yandex, thunderforest, openFreeMap)
}

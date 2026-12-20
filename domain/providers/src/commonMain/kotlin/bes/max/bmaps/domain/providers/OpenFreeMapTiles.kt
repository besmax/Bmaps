/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.domain.providers

import bes.max.bmaps.core.network.HttpResourceRequest
import bes.max.bmaps.core.network.HttpResourceResult
import bes.max.bmaps.core.network.HttpTransport
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.TimeSource

internal class OpenFreeMapTiles(endpoint: TileEndpoint, parameters: Map<String, String>) :
    EndpointUrlTileBuilder(endpoint, parameters) {
    private val lock = Mutex()
    private var resolved: UrlTileBuilder? = null
    private var lastFailure: TimeSource.Monotonic.ValueTimeMark? = null

    suspend fun resolve(gate: ProviderRequestGate, transport: HttpTransport): UrlTileBuilder? = lock.withLock {
        resolved?.let { return it }
        if ((lastFailure?.elapsedNow()?.inWholeSeconds ?: 10) < 10) return null
        val reply = gate.execute {
            transport.fetch(HttpResourceRequest(CATALOG, maxResponseBytes = 524288, cachePublicResponse = true))
        }
        val template = (reply as? HttpResourceResult.Content)?.let { parse(it.bytes.toByteArray()) }
        if (template == null) lastFailure = TimeSource.Monotonic.markNow()
        template?.let { EndpointUrlTileBuilder(TileEndpoint(it)) }?.also { resolved = it }
    }

    private fun parse(bytes: ByteArray): String? = try {
        val catalog = json.decodeFromString<Catalog>(bytes.decodeToString())
        catalog.tiles.singleOrNull()?.takeIf {
            catalog.minzoom == 0 && catalog.maxzoom >= 14 && allowed.matches(it)
        }
    } catch (_: IllegalArgumentException) {
        null
    }

    @Serializable
    private data class Catalog(val tiles: List<String>, val minzoom: Int, val maxzoom: Int)

    companion object {
        const val CATALOG = "https://tiles.openfreemap.org/planet"
        private val json = Json { ignoreUnknownKeys = true }
        private val allowed = Regex(Regex.escape(CATALOG) + "/[A-Za-z0-9_-]{1,80}/" + Regex.escape("{z}/{x}/{y}.pbf"))
    }
}

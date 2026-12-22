/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlinx.io.bytestring.ByteString
import kotlinx.serialization.Serializable

@Serializable
data class VectorDetail(val factor: Int = 1, val x: Int = 0, val y: Int = 0) {
    companion object {
        const val EXTRA_LEVELS = 3
    }

    init {
        require(factor in setOf(1, 2, 4, 8) && x in 0 until factor && y in 0 until factor)
    }
}

data class TileKey(val level: Int, val column: Long, val row: Long)

@Serializable
data class ZoomRange(val min: Int, val max: Int)

@Serializable
enum class TileRowOrigin { TOP, BOTTOM }

@Serializable
enum class TileContentKind { RASTER, VECTOR }

@Serializable
enum class RasterTileFormat(val extension: String, val mediaType: String) {
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg"),
}

@Serializable
data class TileContentDescriptor(
    val kind: TileContentKind = TileContentKind.RASTER,
    val rasterFormats: Set<RasterTileFormat> = setOf(RasterTileFormat.PNG, RasterTileFormat.JPEG),
    val vectorStyle: String? = null,
) {
    val isBasicVector: Boolean get() = kind == TileContentKind.VECTOR && rasterFormats.isEmpty() && vectorStyle == BASIC_VECTOR_STYLE

    companion object {
        const val BASIC_VECTOR_STYLE = "basic-v1"
    }
}

interface TileSource {
    suspend fun read(key: TileKey): TileReadResult
    suspend fun close()
}

sealed interface TileReadResult {
    data class Available(val bytes: ByteString, val format: RasterTileFormat) : TileReadResult
    data class Vector(val bytes: ByteString, val dense: Boolean = false, val detail: VectorDetail = VectorDetail()) : TileReadResult
    data object Missing : TileReadResult
    data class Failed(val reason: TileReadFailure) : TileReadResult
}

enum class TileReadFailure {
    IO, NETWORK, AUTHENTICATION, RATE_LIMITED, CORRUPT_DATA, UNSUPPORTED_CONTENT, CLOSED,
    TIMEOUT, RESPONSE_TOO_LARGE, INVALID_REQUEST, SERVER, HTTP,
}

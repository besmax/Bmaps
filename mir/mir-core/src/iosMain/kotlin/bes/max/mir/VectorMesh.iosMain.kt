/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir

import bes.max.mir.cinterop.mir_vector_mesh_names
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned

internal actual fun nativeMesh(bytes: ByteArray, names: ByteArray, widths: DoubleArray, pixels: Int, output: FloatArray, labels: ByteArray) =
    bytes.usePinned { input ->
        names.usePinned { layers ->
            widths.usePinned { lines ->
                output.usePinned { triangles ->
                    labels.usePinned { buffer ->
                        mir_vector_mesh_names(
                            if (bytes.isEmpty()) null else input.addressOf(0).reinterpret(), bytes.size.toULong(),
                            layers.addressOf(0), names.size.toULong(), lines.addressOf(0), widths.size.toULong(),
                            pixels.toDouble(), triangles.addressOf(0), (output.size / 9).toULong(),
                            buffer.addressOf(0).reinterpret(), labels.size.toULong(),
                        )
                    }
                }
            }
        }
    }

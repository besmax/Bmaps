/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir

import bes.max.mir.cinterop.mir_vector_features
import bes.max.mir.cinterop.mir_vector_mesh_names
import bes.max.mir.cinterop.mir_vector_paths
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

internal actual fun nativePaths(bytes: ByteArray, names: ByteArray, output: FloatArray, labels: ByteArray) =
    bytes.usePinned { input ->
        names.usePinned { layers ->
            output.usePinned { paths ->
                labels.usePinned { buffer ->
                    mir_vector_paths(
                        if (bytes.isEmpty()) null else input.addressOf(0).reinterpret(), bytes.size.toULong(),
                        layers.addressOf(0), names.size.toULong(), paths.addressOf(0), output.size.toULong(),
                        buffer.addressOf(0).reinterpret(), labels.size.toULong(),
                    )
                }
            }
        }
    }

internal actual fun nativeFeatures(
    bytes: ByteArray, names: ByteArray, output: FloatArray, labels: ByteArray, sidecar: ByteArray,
): Int {
    if (names.isEmpty() || output.isEmpty() || labels.isEmpty() || sidecar.isEmpty()) return -1
    return bytes.usePinned { input ->
        names.usePinned { layers ->
            output.usePinned { paths ->
                labels.usePinned { buffer ->
                    sidecar.usePinned { features ->
                        mir_vector_features(
                            if (bytes.isEmpty()) null else input.addressOf(0).reinterpret(), bytes.size.toULong(),
                            layers.addressOf(0), names.size.toULong(), paths.addressOf(0), output.size.toULong(),
                            buffer.addressOf(0).reinterpret(), labels.size.toULong(),
                            features.addressOf(0).reinterpret(), sidecar.size.toULong(),
                        )
                    }
                }
            }
        }
    }
}

internal actual fun nativeRender(paths: FloatArray, length: Int, rules: IntArray, scale: Int, x: Int, y: Int, step: Int, rgba: ByteArray) =
    step >= 1 && paths.usePinned { input ->
        rules.usePinned { paints ->
            rgba.usePinned { output ->
                if (step > 1) bes.max.mir.cinterop.mir_vector_overview(
                    input.addressOf(0), length.toULong(), paints.addressOf(0), rules.size.toULong(),
                    scale, x, y, step, output.addressOf(0).reinterpret(), rgba.size.toULong(),
                ) != 0 else bes.max.mir.cinterop.mir_vector_render(
                    input.addressOf(0), length.toULong(), paints.addressOf(0), rules.size.toULong(),
                    scale, x, y, output.addressOf(0).reinterpret(), rgba.size.toULong(),
                ) != 0
            }
        }
    }

internal actual fun nativeIndexed(paths: FloatArray, length: Int, rules: IntArray, scale: Int, x: Int, y: Int, rgba: ByteArray) =
    paths.usePinned { input ->
        rules.usePinned { paints ->
            rgba.usePinned { output ->
                bes.max.mir.cinterop.mir_vector_indexed(
                    input.addressOf(0), length.toULong(), paints.addressOf(0), rules.size.toULong(),
                    scale, x, y, output.addressOf(0).reinterpret(), rgba.size.toULong(),
                )
            }
        }
    }

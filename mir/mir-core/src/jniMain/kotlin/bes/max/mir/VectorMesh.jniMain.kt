/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

internal actual fun nativeMesh(bytes: ByteArray, names: ByteArray, widths: DoubleArray, pixels: Int, output: FloatArray, labels: ByteArray) =
    if (!MirJni.available) -1 else MirJni.vectorMeshNames(bytes, names, widths, pixels, output, labels)

internal actual fun nativePaths(bytes: ByteArray, names: ByteArray, output: FloatArray, labels: ByteArray) =
    if (!MirJni.available) -1 else MirJni.vectorPaths(bytes, names, output, labels)

internal actual fun nativeFeatures(
    bytes: ByteArray, names: ByteArray, output: FloatArray, labels: ByteArray, sidecar: ByteArray,
) = if (!MirJni.available) -1 else MirJni.vectorFeatures(bytes, names, output, labels, sidecar)

internal actual fun nativeRender(paths: FloatArray, length: Int, rules: IntArray, scale: Int, x: Int, y: Int, step: Int, rgba: ByteArray) =
    if (!MirJni.available) false
    else if (step == 1) MirJni.vectorRender(paths, length, rules, scale, x, y, rgba)
    else MirJni.vectorOverview(paths, length, rules, scale, x, y, step, rgba)

internal actual fun nativeIndexed(paths: FloatArray, length: Int, rules: IntArray, scale: Int, x: Int, y: Int, rgba: ByteArray) =
    if (!MirJni.available) -1 else MirJni.vectorIndexed(paths, length, rules, scale, x, y, rgba)

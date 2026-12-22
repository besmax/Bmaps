/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:JvmName("MirCapabilities")

package bes.max.mir

/** Returns the result of the first native binding check in this class loader. */
actual fun mirNativeAvailable(): Boolean = MirJni.available

internal object MirJni {
    private external fun protocol(): Int

    val available = try {
        System.loadLibrary("mir")
        protocol() == 0x10001
    } catch (_: LinkageError) {
        false
    } catch (_: SecurityException) {
        false
    }

    external fun trackIndex(xy: DoubleArray, values: DoubleArray, tolerance: Double, errors: DoubleArray): Boolean
    external fun trackRender(
        xy: DoubleArray, runs: IntArray, values: DoubleArray, stops: DoubleArray, color: Int,
        scale: Double, angle: Double, stroke: Double, width: Int, height: Int, output: ByteArray,
    ): Boolean
    external fun tileCapacity(state: IntArray, limit: Int, demand: Int, event: Int, flags: Int): Int
    external fun tilePlan(input: DoubleArray, output: DoubleArray, budget: IntArray): Int
    external fun create(): Long
    external fun destroy(handle: Long): Int
    external fun attach(handle: Long, token: SurfaceToken, width: Int, height: Int): Int
    external fun detach(handle: Long): Int
    external fun setLayer(handle: Long, id: ByteArray, revision: Long): Int
    external fun revision(handle: Long, id: ByteArray): Long

    // Four consecutive operands per command. Snapshot output keeps counters in integer space.
    external fun camera(handle: Long, kinds: IntArray?, operands: DoubleArray?, time: Long,
                        metadata: LongArray, fields: DoubleArray): Int

    external fun copyBuffer(bytes: ByteArray): Long
    external fun bufferBytes(handle: Long): ByteArray
    external fun releaseBuffer(handle: Long)

    external fun clusterCreate(): Long
    external fun clusterReplace(handle: Long, points: LongArray): Boolean
    external fun clusterQuery(handle: Long, left: Double, top: Double, right: Double, bottom: Double,
                              unitsPerPixelX: Double, unitsPerPixelY: Double, diameterPx: Double,
                              hasSelectedId: Boolean, selectedId: Long): LongArray?
    external fun clusterMembers(result: Long, index: Int): LongArray?
    external fun clusterReleaseResult(result: Long)
    external fun clusterDestroy(handle: Long)
    external fun vectorRender(paths: FloatArray, length: Int, rules: IntArray, scale: Int, x: Int, y: Int, rgba: ByteArray): Boolean
    external fun vectorOverview(paths: FloatArray, length: Int, rules: IntArray, scale: Int, x: Int, y: Int, step: Int, rgba: ByteArray): Boolean
    external fun vectorIndexed(paths: FloatArray, length: Int, rules: IntArray, scale: Int, x: Int, y: Int, rgba: ByteArray): Int
    external fun vectorPaths(bytes: ByteArray, names: ByteArray, output: FloatArray, labels: ByteArray): Int
    external fun vectorFeatures(bytes: ByteArray, names: ByteArray, output: FloatArray, labels: ByteArray, sidecar: ByteArray): Int
    external fun vectorMeshNames(bytes: ByteArray, names: ByteArray, widths: DoubleArray, pixels: Int, output: FloatArray, labels: ByteArray): Int
}

internal fun statusError(status: Int) = MirResult.Err(when (status) {
    2 -> MirError.InvalidArgument
    3 -> MirError.WrongThread
    4 -> MirError.Closed
    5 -> MirError.AlreadyAttached
    6 -> MirError.Detached
    7 -> MirError.Missing
    else -> MirError.DriverFailure
})

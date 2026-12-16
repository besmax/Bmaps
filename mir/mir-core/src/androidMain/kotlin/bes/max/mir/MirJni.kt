/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

internal object MirJni {
    init { System.loadLibrary("mir") }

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

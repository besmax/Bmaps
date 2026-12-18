/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

internal class AndroidMirBuffer private constructor(private var handle: Long) : AutoCloseable {
    @Synchronized
    fun bytes(): MirResult<ByteArray> = if (handle == 0L) MirResult.Err(MirError.Closed)
        else MirResult.Ok(MirJni.bufferBytes(handle))

    @Synchronized
    override fun close() {
        if (handle != 0L) {
            MirJni.releaseBuffer(handle)
            handle = 0
        }
    }

    companion object {
        fun copy(bytes: ByteArray): MirResult<AndroidMirBuffer> {
            val result = MirResult.Ok(AndroidMirBuffer(0))
            result.value.handle = MirJni.copyBuffer(bytes)
            return if (result.value.handle == 0L) MirResult.Err(MirError.DriverFailure) else result
        }
    }
}

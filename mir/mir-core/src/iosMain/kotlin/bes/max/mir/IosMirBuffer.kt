/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir

import bes.max.mir.cinterop.*
import cnames.structs.mir_buffer
import kotlinx.cinterop.*
import platform.Foundation.NSLock

internal class IosMirBuffer private constructor(private var handle: CPointer<mir_buffer>?) : AutoCloseable {
    private val lock = NSLock()

    fun bytes(): ByteArray = locked {
        val buffer = checkNotNull(handle)
        val size = mir_buffer_size(buffer).toInt()
        if (size == 0) ByteArray(0) else checkNotNull(mir_buffer_data(buffer)).reinterpret<ByteVar>().readBytes(size)
    }

    override fun close() = locked {
        memScoped {
            val owned = alloc<CPointerVar<mir_buffer>>()
            owned.value = handle
            mir_buffer_release(owned.ptr)
            handle = owned.value
        }
    }

    private inline fun <T> locked(action: () -> T): T {
        lock.lock()
        try {
            return action()
        } finally {
            lock.unlock()
        }
    }

    companion object {
        fun copy(bytes: ByteArray): MirResult<IosMirBuffer> = memScoped {
            val out = alloc<CPointerVar<mir_buffer>>()
            out.value = null
            val status = bytes.usePinned { pinned ->
                val data = if (bytes.isEmpty()) null else pinned.addressOf(0).reinterpret<UByteVar>()
                mir_buffer_copy(data, bytes.size.toULong(), out.ptr)
            }
            status.abiResult { IosMirBuffer(checkNotNull(out.value)) }
        }
    }
}

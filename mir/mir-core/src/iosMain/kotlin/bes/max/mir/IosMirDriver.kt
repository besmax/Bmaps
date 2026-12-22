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
import cnames.structs.mir_session
import kotlinx.cinterop.*
import platform.Foundation.NSThread

/** Checks the statically linked C ABI against the interop headers. */
actual fun mirNativeAvailable(): Boolean = mir_abi_version() == MIR_ABI_VERSION

/**
 * Creates a native session owned by the calling thread. Handle [MirResult.Err] if the driver
 * cannot initialize. Confine operations to this thread and release the session with [MirSession.close].
 */
fun createMirSession(): MirResult<MirSession> = when (val driver = IosMirDriver.create()) {
    is MirResult.Ok -> try {
        MirResult.Ok(MirSession(driver.value))
    } catch (failure: Throwable) {
        driver.value.close()
        throw failure
    }
    is MirResult.Err -> driver
}

internal inline fun <T> Int.abiResult(success: () -> T): MirResult<T> = when (toUInt()) {
    MIR_OK -> MirResult.Ok(success())
    MIR_INVALID_ARGUMENT -> MirResult.Err(MirError.InvalidArgument)
    MIR_WRONG_THREAD -> MirResult.Err(MirError.WrongThread)
    MIR_CLOSED -> MirResult.Err(MirError.Closed)
    MIR_ALREADY_ATTACHED -> MirResult.Err(MirError.AlreadyAttached)
    MIR_DETACHED -> MirResult.Err(MirError.Detached)
    MIR_MISSING -> MirResult.Err(MirError.Missing)
    else -> MirResult.Err(MirError.DriverFailure)
}

internal class IosMirDriver private constructor(private var handle: CPointer<mir_session>?) : MirDriver {
    private class Registration(val revision: Long, val source: MirByteSource)

    private val owner = NSThread.currentThread
    private var surface: StableRef<SurfaceToken>? = null
    private var sources = emptyMap<LayerId, Registration>()
    private var revision = 0L

    override fun isOwnerThread(): Boolean = NSThread.currentThread == owner

    private fun unavailable(): MirResult.Err? = when {
        !isOwnerThread() -> MirResult.Err(MirError.WrongThread)
        handle == null -> MirResult.Err(MirError.Closed)
        else -> null
    }

    override fun attach(token: SurfaceToken, width: Int, height: Int): MirResult<Unit> {
        unavailable()?.let { return it }
        val retained = StableRef.create(token)
        val status = mir_session_attach(handle, retained.asCPointer().toLong().toULong(), width, height)
        if (status.toUInt() != MIR_OK) retained.dispose()
        return status.abiResult { surface = retained }
    }

    override fun detach(): MirResult<Unit> = unavailable() ?: mir_session_detach(handle).abiResult { releaseSurface() }

    override fun submit(commands: List<CameraCommand>, timestampNanos: Long): MirResult<CameraSnapshot> =
        unavailable() ?: submitCamera(handle, commands, timestampNanos)

    override fun snapshot(): MirResult<CameraSnapshot> = memScoped {
        unavailable()?.let { return it }
        val out = alloc<mir_camera_snapshot>()
        mir_session_camera_snapshot(handle, out.ptr).abiResult { out.snapshot() }
    }

    override fun setLayer(id: LayerId, source: MirByteSource?): MirResult<Unit> = memScoped {
        unavailable()?.let { return it }
        val bytes = try {
            id.value.encodeToByteArray(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            return MirResult.Err(MirError.InvalidArgument)
        }
        if (bytes.isEmpty()) return MirResult.Err(MirError.InvalidArgument)
        val entry = source?.let { Registration(revision + 1, it) }
        val next = if (entry == null) sources - id else sources + (id to entry)
        val command = alloc<mir_command>()
        command.kind = if (source == null) MIR_REMOVE_LAYER else MIR_SET_LAYER
        command.revision = entry?.revision ?: 0
        command.layer_id_size = bytes.size.toUInt()
        bytes.usePinned { pinned ->
            command.layer_id = pinned.addressOf(0)
            mir_session_submit(handle, command.ptr, 1u).abiResult {
                sources = next
                if (source != null) revision = command.revision
            }
        }
    }

    internal suspend fun readBuffer(id: LayerId, key: String): MirResult<IosMirBuffer> {
        unavailable()?.let { return it }
        val entry = sources[id] ?: return MirResult.Err(MirError.Missing)
        val bytes = entry.source.read(key)
        unavailable()?.let { return it }
        if (sources[id] !== entry) return MirResult.Err(MirError.StaleSource)
        return when (bytes) {
            is MirResult.Ok -> IosMirBuffer.copy(bytes.value)
            is MirResult.Err -> bytes
        }
    }

    override fun close() = memScoped {
        check(isOwnerThread())
        if (handle == null) return@memScoped
        val owned = alloc<CPointerVar<mir_session>>()
        owned.value = handle
        check(mir_session_destroy(owned.ptr).toUInt() == MIR_OK)
        handle = owned.value
        releaseSurface()
        sources = emptyMap()
    }

    private fun releaseSurface() {
        surface?.dispose()
        surface = null
    }

    companion object {
        fun create(): MirResult<IosMirDriver> = memScoped {
            if (mir_abi_version() != MIR_ABI_VERSION) return MirResult.Err(MirError.DriverFailure)
            val out = alloc<CPointerVar<mir_session>>()
            out.value = null
            val result = MirResult.Ok(IosMirDriver(null))
            val status = mir_session_create(MIR_ABI_VERSION, out.ptr)
            if (status.toUInt() != MIR_OK) return status.abiResult { error("Unexpected success") }
            result.value.handle = checkNotNull(out.value)
            result
        }
    }
}

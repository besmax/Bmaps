/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * Creates a native session owned by the calling thread. Handle [MirResult.Err] if the driver
 * cannot initialize. Confine operations to this thread and release the session with [MirSession.close].
 */
fun createMirSession(): MirResult<MirSession> = when (val driver = AndroidMirDriver.create()) {
    is MirResult.Ok -> try {
        MirResult.Ok(MirSession(driver.value))
    } catch (failure: Throwable) {
        driver.value.close()
        throw failure
    }
    is MirResult.Err -> driver
}

internal class AndroidMirDriver private constructor() : MirDriver {
    private data class Layer(val revision: Long, val source: MirByteSource)

    private val owner = Thread.currentThread()
    private var handle = 0L
    private var layers = emptyMap<LayerId, Layer>()
    private var lastRevision = 0L

    override fun isOwnerThread() = owner === Thread.currentThread()

    private fun unavailable(): MirResult.Err? = when {
        !isOwnerThread() -> MirResult.Err(MirError.WrongThread)
        handle == 0L -> MirResult.Err(MirError.Closed)
        else -> null
    }

    override fun attach(token: SurfaceToken, width: Int, height: Int): MirResult<Unit> {
        unavailable()?.let { return it }
        return unitResult(MirJni.attach(handle, token, width, height))
    }

    override fun detach(): MirResult<Unit> {
        unavailable()?.let { return it }
        return unitResult(MirJni.detach(handle))
    }

    override fun snapshot(): MirResult<CameraSnapshot> {
        unavailable()?.let { return it }
        return camera(null, null, 0)
    }

    override fun submit(commands: List<CameraCommand>, timestampNanos: Long): MirResult<CameraSnapshot> {
        unavailable()?.let { return it }
        if (commands.size > Int.MAX_VALUE / 4) return MirResult.Err(MirError.InvalidArgument)
        val kinds = IntArray(commands.size)
        val operands = DoubleArray(commands.size * 4)
        commands.forEachIndexed { index, command ->
            val start = index * 4
            kinds[index] = when (command) {
                is CameraCommand.Set -> {
                    operands[start] = command.camera.centerX
                    operands[start + 1] = command.camera.centerY
                    operands[start + 2] = command.camera.pixelsPerUnit
                    operands[start + 3] = command.camera.clockwiseDegrees
                    1
                }
                is CameraCommand.Pan -> {
                    operands[start] = command.dxPixels
                    operands[start + 1] = command.dyPixels
                    2
                }
                is CameraCommand.Pinch -> {
                    operands[start] = command.anchorX
                    operands[start + 1] = command.anchorY
                    operands[start + 2] = command.multiplier
                    3
                }
                is CameraCommand.Rotate -> {
                    operands[start] = command.anchorX
                    operands[start + 1] = command.anchorY
                    operands[start + 2] = command.clockwiseDegrees
                    4
                }
            }
        }
        return camera(kinds, operands, timestampNanos)
    }

    private fun camera(kinds: IntArray?, operands: DoubleArray?, time: Long): MirResult<CameraSnapshot> {
        val metadata = LongArray(3)
        val fields = DoubleArray(4)
        val status = MirJni.camera(handle, kinds, operands, time, metadata, fields)
        if (status != 0) return statusError(status)
        val camera = Camera(fields[0], fields[1], fields[2], fields[3])
        return MirResult.Ok(CameraSnapshot(metadata[0].toInt(), metadata[1], camera, metadata[2]))
    }

    override fun setLayer(id: LayerId, source: MirByteSource?): MirResult<Unit> {
        unavailable()?.let { return it }
        if (source != null && lastRevision == Long.MAX_VALUE) return MirResult.Err(MirError.DriverFailure)
        val bytes = layerIdBytes(id) ?: return MirResult.Err(MirError.InvalidArgument)
        val revision = if (source == null) 0 else lastRevision + 1
        val next = if (source == null) layers - id else layers + (id to Layer(revision, source))
        val status = MirJni.setLayer(handle, bytes, revision)
        if (status != 0) return statusError(status)
        layers = next
        if (source != null) lastRevision = revision
        return MirResult.Ok(Unit)
    }

    suspend fun readLayer(id: LayerId, key: String): MirResult<AndroidMirBuffer> {
        unavailable()?.let { return it }
        val bytes = layerIdBytes(id) ?: return MirResult.Err(MirError.InvalidArgument)
        val revision = MirJni.revision(handle, bytes)
        if (revision < 0) return statusError((-revision).toInt())
        val layer = layers[id]
        if (layer == null || layer.revision != revision) return MirResult.Err(MirError.StaleSource)
        val read = layer.source.read(key)
        unavailable()?.let { return it }
        if (layers[id] !== layer) return MirResult.Err(MirError.StaleSource)
        return when (read) {
            is MirResult.Err -> read
            is MirResult.Ok -> AndroidMirBuffer.copy(read.value)
        }
    }

    override fun close() {
        check(isOwnerThread())
        if (handle == 0L) return
        check(MirJni.destroy(handle) == 0)
        handle = 0
        layers = emptyMap()
    }

    companion object {
        fun create(): MirResult<AndroidMirDriver> {
            if (!mirNativeAvailable()) return MirResult.Err(MirError.DriverFailure)
            val result = MirResult.Ok(AndroidMirDriver())
            result.value.handle = try {
                MirJni.create()
            } catch (_: LinkageError) {
                return MirResult.Err(MirError.DriverFailure)
            }
            return if (result.value.handle == 0L) MirResult.Err(MirError.DriverFailure) else result
        }
    }
}

private fun unitResult(status: Int) = if (status == 0) MirResult.Ok(Unit) else statusError(status)

private fun layerIdBytes(id: LayerId): ByteArray? = try {
    id.value.encodeToByteArray(throwOnInvalidSequence = true)
} catch (_: CharacterCodingException) {
    null
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir.sample

import bes.max.mir.recovery.RendererAttempt
import bes.max.mir.recovery.RendererLaunch
import bes.max.mir.recovery.RendererPlatform
import bes.max.mir.recovery.RendererRecovery
import bes.max.mir.recovery.RendererStop
import bes.max.mir.recovery.RendererStore
import bes.max.mir.recovery.RendererSurface
import bes.max.mir.recovery.RendererWork
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSDate
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSUUID
import platform.Foundation.timeIntervalSince1970
import platform.posix.ENOENT
import platform.posix.errno
import platform.posix.fclose
import platform.posix.ferror
import platform.posix.fflush
import platform.posix.fileno
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fsync
import platform.posix.fwrite
import platform.posix.rename
import platform.posix.unlink

/** One instance per process. The host serializes coordinator operations on the main thread. */
class IosRendererRecovery(directory: String, arguments: List<String>) {
    val fatalPath = "$directory/mir-renderer-fatal"
    private val policy = openPolicy(directory, arguments)
    private var work: RendererWork? = null
    private var failed = false

    val allowed: Boolean
        get() = policy != null && policy.storageReady && !policy.manualSafe && policy.crashCount == 0 && !failed

    internal val fatalPresented get() = policy?.crash?.presented

    init {
        println("M26 Metal storageReady=${policy?.storageReady == true} manualSafe=${policy?.manualSafe} " +
            "crashCount=${policy?.crashCount} fatalPresented=$fatalPresented")
    }

    private fun openPolicy(directory: String, arguments: List<String>): RendererRecovery? {
        if (!directory.startsWith('/') || '\u0000' in directory) return null
        val fatal = readRecord(fatalPath) ?: return null
        val process = NSProcessInfo.processInfo
        val launch = RendererLaunch(
            NSUUID().UUIDString,
            process.processIdentifier,
            process.processName,
            (NSDate().timeIntervalSince1970 * 1000).toLong(),
        )
        val token = fatal.value?.takeIf { it.length in 1..128 && it.all { c -> c.code in 33..126 } }
        val recovery = RendererRecovery(
            IosRendererStore(directory), RendererPlatform.Ios, launch, token, emptyList(),
        )
        if (!recovery.storageReady) return null
        if (fatal.value != null && unlink(fatalPath) != 0) return null
        when {
            "m26-safe" in arguments -> recovery.setManualSafe(true)
            "m26-reset" in arguments -> recovery.setManualSafe(false)
        }
        return recovery
    }

    fun beginAttempt(): String? {
        if (!allowed) return null
        val recovery = policy ?: return null
        val attempt = recovery.begin() as? RendererAttempt ?: return null
        work = RendererSurface(recovery).attach()
        return attempt.token
    }

    fun presented(): Boolean = work?.presented() == true

    fun finishAttempt(failed: Boolean) {
        work = null
        val recovery = policy ?: return
        val attempt = recovery.active ?: return
        this.failed = failed
        if (!failed || recovery.recover(attempt) == RendererStop.Stale) {
            // A runtime error after presentation ends the owner without retrying initialization.
            recovery.cancel(attempt)
        }
    }
}

private class IosRendererStore(directory: String) : RendererStore {
    private val path = "$directory/mir-renderer-state"

    override fun read(): String? {
        val record = readRecord(path) ?: return ""
        return record.value
    }

    override fun write(state: String): Boolean {
        val pending = "$path.new"
        val file = fopen(pending, "wb") ?: return false
        val bytes = state.encodeToByteArray()
        val written = bytes.usePinned {
            fwrite(it.addressOf(0), 1uL, bytes.size.toULong(), file) == bytes.size.toULong()
        }
        val synced = written && fflush(file) == 0 && fsync(fileno(file)) == 0
        return fclose(file) == 0 && synced && rename(pending, path) == 0
    }

    override fun publishAttempt(token: String) = Unit
}

// A missing file is normal. An unreadable file must block startup before consuming the other record.
private class Record(val value: String?)

private fun readRecord(path: String): Record? {
    val file = fopen(path, "rb") ?: return if (errno == ENOENT) Record(null) else null
    val bytes = ByteArray(4097)
    val size = bytes.usePinned { fread(it.addressOf(0), 1uL, bytes.size.toULong(), file).toInt() }
    val failed = ferror(file) != 0
    if (fclose(file) != 0 || failed) return null
    return Record(if (size == bytes.size) "" else bytes.decodeToString(endIndex = size))
}

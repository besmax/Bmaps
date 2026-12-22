/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.bmaps.core.mapengine.render

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSUUID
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

/** One journal per process, updated on the UIKit thread before arming native graphics. */
internal class MirIosRecovery(directory: String, arguments: List<String> = emptyList()) {
    val fatalPath = "$directory/bmaps-mir-metal.fatal"
    private val statePath = "$directory/bmaps-mir-metal.state"
    private val manualSafePath = "$directory/bmaps-mir-metal.manual-safe"
    private var allowed = restore(arguments)
    private var active = false

    fun beginAttempt(): String? {
        if (!allowed || active) return null
        val token = NSUUID().UUIDString
        allowed = writeRecord(statePath, "$ATTEMPT$token")
        active = allowed
        return token.takeIf { active }
    }

    fun finishAttempt(failed: Boolean) {
        if (!active) return
        val saved = writeRecord(statePath, IDLE)
        allowed = saved && !failed
        active = false
    }

    private fun restore(arguments: List<String>): Boolean {
        val state = readRecord(statePath) ?: return false
        val fatal = readRecord(fatalPath) ?: return false
        val confirmedFatal = state.startsWith(ATTEMPT) && fatal.isNotEmpty() && state == "$ATTEMPT$fatal"
        if (confirmedFatal && !writeRecord(statePath, SAFE)) return false
        if (!removeRecord(fatalPath)) return false

        val manualSafe = when {
            "m26-safe" in arguments -> {
                writeRecord(manualSafePath, SAFE)
                true
            }
            "m26-reset" in arguments -> !removeRecord(manualSafePath)
            else -> readRecord(manualSafePath) != ""
        }
        return state != SAFE && !confirmedFatal && !manualSafe
    }

    private companion object {
        const val ATTEMPT = "attempt "
        const val IDLE = "idle"
        const val SAFE = "safe"
    }
}

private fun readRecord(path: String): String? {
    val file = fopen(path, "rb") ?: return if (errno == ENOENT) "" else null
    val bytes = ByteArray(257)
    val size = bytes.usePinned { fread(it.addressOf(0), 1uL, bytes.size.toULong(), file).toInt() }
    val failed = ferror(file) != 0
    if (fclose(file) != 0 || failed || size == bytes.size) return null
    return bytes.decodeToString(endIndex = size)
}

private fun writeRecord(path: String, record: String): Boolean {
    val pending = "$path.new"
    val file = fopen(pending, "wb") ?: return false
    val bytes = record.encodeToByteArray()
    val written = bytes.usePinned { fwrite(it.addressOf(0), 1uL, bytes.size.toULong(), file) == bytes.size.toULong() }
    val synced = written && fflush(file) == 0 && fsync(fileno(file)) == 0
    return fclose(file) == 0 && synced && rename(pending, path) == 0
}

private fun removeRecord(path: String): Boolean = unlink(path) == 0 || errno == ENOENT

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.render

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Process
import android.os.SystemClock
import bes.max.mir.recovery.RendererExit
import bes.max.mir.recovery.RendererImplementation
import bes.max.mir.recovery.RendererLaunch
import bes.max.mir.recovery.RendererPlatform
import bes.max.mir.recovery.RendererRecovery
import bes.max.mir.recovery.RendererStore
import java.io.File
import java.io.IOException
import java.util.UUID

internal class AndroidMirRecovery(val policy: RendererRecovery, val fatalPath: String)

internal fun openAndroidMirRecovery(context: Context): AndroidMirRecovery? = try {
    val directory = context.noBackupFilesDir
    val fatal = File(directory, "mir-bgfx-fatal")
    val existed = fatal.exists()
    val breadcrumb = if (existed) readFatalToken(fatal) else null
    val manager = context.getSystemService(ActivityManager::class.java)
    val launch = RendererLaunch(
        UUID.randomUUID().toString(),
        Process.myPid(),
        Application.getProcessName(),
        System.currentTimeMillis() - (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()),
    )
    val policy = RendererRecovery(
        AndroidMirStore(directory, manager), RendererPlatform.Android30Plus, launch,
        breadcrumb, manager?.historicalExits(context.packageName).orEmpty(),
        directAvailable = mirAndroidDriver == RendererImplementation.Direct,
    )
    if (policy.storageReady && (!existed || fatal.delete())) AndroidMirRecovery(policy, fatal.absolutePath) else null
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
}

private fun readFatalToken(file: File): String? {
    if (!file.isFile) throw IOException("Invalid Mir fatal breadcrumb")
    if (file.length() !in 1L..128L) return null
    return file.readText(Charsets.US_ASCII).takeIf { token -> token.all { it in '!'..'~' } }
}

private fun ActivityManager.historicalExits(packageName: String): List<RendererExit> = try {
    getHistoricalProcessExitReasons(packageName, 0, 32).map { exit ->
        RendererExit(
            exit.pid, exit.processName, exit.timestamp, exit.processStateSummary?.decodeToString(),
            exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE,
        )
    }
} catch (_: RuntimeException) {
    emptyList()
}

private class AndroidMirStore(directory: File, private val manager: ActivityManager?) : RendererStore {
    private val stateFile = File(directory, "mir-renderer-state")
    private val pendingFile = File(directory, "mir-renderer-state.new")

    override fun read(): String? = try {
        when {
            !stateFile.exists() -> null
            stateFile.length() !in 1L..4096L -> ""
            else -> stateFile.readText()
        }
    } catch (_: IOException) {
        ""
    } catch (_: SecurityException) {
        ""
    }

    override fun write(state: String): Boolean = try {
        pendingFile.outputStream().use { output ->
            output.write(state.encodeToByteArray())
            output.fd.sync()
        }
        pendingFile.renameTo(stateFile)
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    override fun publishAttempt(token: String) {
        try {
            manager?.setProcessStateSummary(token.encodeToByteArray())
        } catch (_: RuntimeException) {
            // Android can throttle process summaries. The fatal breadcrumb is independent.
        }
    }
}

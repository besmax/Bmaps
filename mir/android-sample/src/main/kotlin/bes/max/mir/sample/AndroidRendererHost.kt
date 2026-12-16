/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import java.io.File
import java.io.IOException

/** Shared by both samples on the main thread for the lifetime of this process. */
internal class AndroidRendererHost private constructor(
    val path: String,
    val recovery: RendererRecovery?,
) {
    fun allowBgfx(command: String?, fresh: Boolean): Boolean {
        val policy = recovery ?: return false
        if (!policy.storageReady) return false
        if (fresh) {
            when (command) {
                "safe" -> policy.setManualSafe(true)
                "reset" -> policy.setManualSafe(false)
            }
        }
        return policy.storageReady && !policy.manualSafe
    }

    companion object {
        fun open(directory: File, create: (String?) -> RendererRecovery): AndroidRendererHost {
            val file = File(directory, "mir-bgfx-fatal")
            val policy = try {
                consume(file, create)
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
            return AndroidRendererHost(file.absolutePath, policy)
        }

        private fun consume(file: File, create: (String?) -> RendererRecovery): RendererRecovery? {
            if (!file.exists()) return create(null)
            if (!file.isFile) return null
            val token = file.inputStream().buffered().use { input ->
                val value = StringBuilder()
                var byte = input.read()
                while (byte != -1) {
                    if (byte !in 33..126 || value.length == 128) return@use null
                    value.append(byte.toChar())
                    byte = input.read()
                }
                value.toString()
            }
            val policy = create(token)
            if (!policy.storageReady || !file.delete()) return null
            return policy
        }
    }
}

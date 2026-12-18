/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * Identifies one source registration within a session.
 * @property value Caller-defined identifier. Session layer operations reject blank values.
 */
data class LayerId(val value: String)

/** Read on the owner dispatcher. Sources may switch dispatchers for IO and must cooperate with
 * cancellation. A source must not retire itself or close its session from inside a read.
 */
fun interface MirByteSource {
    /**
     * Reads the bytes identified by the source-specific [key] on behalf of the owning session.
     * Return [MirError.Missing] in [MirResult.Err] for an absent resource. Propagate coroutine
     * cancellation so replacement and session shutdown can wait for the read to finish.
     */
    suspend fun read(key: String): MirResult<ByteArray>
}

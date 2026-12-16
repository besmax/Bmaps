/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

data class LayerId(val value: String)

/** Read on the owner dispatcher. Sources may switch dispatchers for IO and must cooperate with
 * cancellation. A source must not retire itself or close its session from inside a read.
 */
fun interface MirByteSource {
    suspend fun read(key: String): MirResult<ByteArray>
}

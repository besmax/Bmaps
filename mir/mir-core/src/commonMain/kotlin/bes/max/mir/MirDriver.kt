/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * Identifies the platform surface for [MirSession.attach]. The session retains the attachment
 * until successful detach or close. The host manages the underlying surface lifetime.
 */
interface SurfaceToken

/**
 * Calls are synchronous on the owner thread. Failed operations preserve driver state.
 * Submit applies a whole batch in order. Layer replacement publishes a new read capability.
 * Dispatch reads on the owner dispatcher and recheck capability identity before consuming
 * queued results. Close releases any attached surface and all remaining driver resources.
 */
internal interface MirDriver {
    fun isOwnerThread(): Boolean
    fun attach(token: SurfaceToken, width: Int, height: Int): MirResult<Unit>
    fun detach(): MirResult<Unit>
    fun submit(commands: List<CameraCommand>, timestampNanos: Long): MirResult<CameraSnapshot>
    fun snapshot(): MirResult<CameraSnapshot>
    fun setLayer(id: LayerId, source: MirByteSource?): MirResult<Unit>
    fun close()
}

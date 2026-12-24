/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/**
 * Outcome of a Mir operation, carrying either its value or a classified failure.
 * @param T Value type produced on success.
 */
sealed interface MirResult<out T> {
    /**
     * A completed operation.
     * @property value Result supplied by the operation, including Unit for commands.
     */
    data class Ok<T>(val value: T) : MirResult<T>
    /**
     * An operation that could not complete.
     * @property reason Failure category for the caller to handle.
     */
    data class Err(val reason: MirError) : MirResult<Nothing>
}

/**
 * Whether this process can use Mir native algorithms with a compatible bridge.
 * On JVM the scene and camera remain available when this returns false.
 * This check does not acquire a GPU lease or verify driver support.
 */
expect fun mirNativeAvailable(): Boolean

/** Failure reported by session, driver or source operations. */
enum class MirError {
    /** The caller is outside the session’s owner thread. */
    WrongThread,

    /** A conflicting operation, such as retirement of the previous source, is still in progress. */
    Busy,

    /** The owning session or handle is closing or has closed. */
    Closed,

    /** A value or batch violates the operation’s input contract. */
    InvalidArgument,

    /** A surface is already attached to this session. */
    AlreadyAttached,

    /** The operation requires an attached surface. */
    Detached,

    /** The requested layer or resource could not be found. */
    Missing,

    /** This read capability belongs to a replaced or removed source. */
    StaleSource,

    /** Reading the source failed. */
    SourceFailure,

    /** The platform driver could not complete the request. */
    DriverFailure,
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir.cinterop

// Kotlin/Native places forward declarations in cnames.structs and omits the C typedef aliases.
/** Opaque C session type used by the Kotlin/Native interop bindings. Release through the session API. */
typealias mir_session = cnames.structs.mir_session
/** Opaque C byte-buffer type. A borrowed data pointer is valid only while its owning buffer is alive. */
typealias mir_buffer = cnames.structs.mir_buffer

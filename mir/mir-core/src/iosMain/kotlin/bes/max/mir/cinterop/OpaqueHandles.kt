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
typealias mir_session = cnames.structs.mir_session
typealias mir_buffer = cnames.structs.mir_buffer

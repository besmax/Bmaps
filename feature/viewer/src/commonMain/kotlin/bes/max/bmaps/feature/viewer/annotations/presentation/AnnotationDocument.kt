/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

internal sealed interface AnnotationDocument {
    val text: String

    data class Import(override val text: String = "", val invalid: Boolean = false) : AnnotationDocument
    data class Export(override val text: String) : AnnotationDocument
}

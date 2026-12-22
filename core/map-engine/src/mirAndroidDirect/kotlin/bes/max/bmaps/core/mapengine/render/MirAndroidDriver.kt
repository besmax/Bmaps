/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.render

import bes.max.mir.recovery.RendererImplementation

internal val mirAndroidDriver: RendererImplementation? = RendererImplementation.Direct
internal typealias MirAndroidNative = bes.max.mir.graphics.MirDirectAndroidNative

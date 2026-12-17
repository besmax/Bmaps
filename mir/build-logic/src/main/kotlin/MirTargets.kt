/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.gradle.api.Project

internal val Project.mirMobileEnabled: Boolean
    get() = rootProject.findProject(":mir-android-native") != null

internal val Project.mirRendererEnabled: Boolean
    get() = gradle.buildPath == ":mir" || providers.gradleProperty("mir.renderer").orNull == "true"

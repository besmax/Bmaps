/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
    includeBuild("build-logic") {
        name = "mir-build-logic"
    }
}

fun flag(name: String, default: Boolean = false): Boolean {
    val value = providers.gradleProperty(name).orNull ?: return default
    return requireNotNull(value.toBooleanStrictOrNull()) { "$name must be true or false" }
}

val referenceEnabled = gradle.parent == null && flag("mir.dokka")
if (referenceEnabled) rootProject.buildFileName = "dokka.gradle.kts"

val mobileEnabled = flag("mir.mobile", true)
val composeEnabled = flag("mir.compose", true)
val samplesEnabled = flag("mir.samples")
val rendererEnabled = flag("mir.renderer", mobileEnabled)
require(!rendererEnabled || mobileEnabled) { "mir.renderer requires mir.mobile" }
require(!samplesEnabled || mobileEnabled && composeEnabled) { "mir.samples requires mir.mobile and mir.compose" }
require(!referenceEnabled || composeEnabled) { "mir.dokka requires mir.compose" }
require(!flag("mir.direct") || rendererEnabled) { "mir.direct requires mir.renderer" }

dependencyResolutionManagement {
    repositories {
        if (composeEnabled || mobileEnabled) {
            google {
                mavenContent {
                    includeGroupAndSubgroups("androidx")
                    includeGroupAndSubgroups("com.android")
                    includeGroupAndSubgroups("com.google")
                }
            }
        }
        mavenCentral()
    }
}

rootProject.name = "mir"
include(":mir-core", ":mir-test-support")
if (composeEnabled) include(":mir-compose")

if (mobileEnabled) include(":mir-android-native")

if (samplesEnabled) {
    include(":mir-sample", ":android-sample")
}

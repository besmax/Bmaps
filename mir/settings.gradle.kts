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

val referenceEnabled = gradle.buildPath == ":" && providers.gradleProperty("mir.dokka").orNull == "true"
if (referenceEnabled) rootProject.buildFileName = "dokka.gradle.kts"

val composeEnabled = referenceEnabled || listOf("mir.compose", "mir.samples").any { providers.gradleProperty(it).orNull == "true" }
// The included build has path :mir. A standalone invocation always has path :.
val mobileEnabled = gradle.buildPath == ":mir" || providers.gradleProperty("mir.mobile").orNull == "true"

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

if (providers.gradleProperty("mir.samples").orNull == "true") {
    require(mobileEnabled) { "Standalone Mir samples require -Pmir.mobile=true" }
    include(":mir-sample", ":android-sample")
}

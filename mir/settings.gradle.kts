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

val composeEnabled = listOf("mir.compose", "mir.samples").any { providers.gradleProperty(it).orNull == "true" }

dependencyResolutionManagement {
    repositories {
        if (composeEnabled || providers.gradleProperty("mir.mobile").orNull == "true") {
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

if (providers.gradleProperty("mir.mobile").orNull == "true") {
    include(":mir-android-native")
}

if (providers.gradleProperty("mir.samples").orNull == "true") {
    require(providers.gradleProperty("mir.mobile").orNull == "true")
    include(":mir-sample", ":android-sample")
}

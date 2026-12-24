/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

rootProject.name = "Bmaps"

pluginManagement {
    includeBuild("build-logic")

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
}

val mirRepository = providers.gradleProperty("bmaps.mirRepository").orNull?.let { path ->
    val directory = File(path)
    require(directory.isAbsolute && directory.isDirectory) {
        "bmaps.mirRepository must point to an existing absolute local Maven repository."
    }
    require(providers.gradleProperty("mir.direct").orNull != "true" &&
        providers.gradleProperty("mir.driver").orNull != "direct") {
        "Published Mir uses bgfx. Select the composite build to experiment with Direct."
    }
    directory
}

val mirCandidate = providers.gradleProperty("bmaps.mirCandidate").orNull == "true"
require(!mirCandidate || mirRepository != null) { "A local Mir candidate requires bmaps.mirRepository." }

dependencyResolutionManagement {
    repositories {
        mirRepository?.let { directory ->
            exclusiveContent {
                forRepository {
                    maven {
                        name = "MirArtifacts"
                        url = directory.toURI()
                    }
                }
                if (mirCandidate) filter { includeGroup("io.github.besmax.mir") }
                else filter { includeGroup("bes.max.mir") }
            }
        }
        ivy {
            name = "projSource"
            url = uri("https://download.osgeo.org/proj/")
            patternLayout { artifact("[artifact]-[revision].[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.osgeo", "proj") }
        }
        ivy {
            name = "sqliteSource"
            url = uri("https://www.sqlite.org/2025/")
            patternLayout { artifact("[artifact]-[revision].[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.sqlite", "sqlite-amalgamation") }
        }
        ivy {
            name = "libtiffSource"
            url = uri("https://download.osgeo.org/libtiff/")
            patternLayout { artifact("[artifact]-[revision].[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.libtiff", "tiff") }
        }
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral {
            content {
                excludeGroup("bes.max.mir")
                excludeGroup("io.github.besmax.mir")
            }
        }
    }
}

val mirIncludesMobile = providers.gradleProperty("mir.mobile").orNull != "false"
val mirIncludesCompose = providers.gradleProperty("mir.compose").orNull != "false"
if (mirRepository == null) {
    includeBuild("mir") {
        name = "mir"
        dependencySubstitution {
            if (mirIncludesCompose) {
                substitute(module("bes.max.mir:mir-compose")).using(project(":mir-compose"))
            }
            substitute(module("bes.max.mir:mir-core")).using(project(":mir-core"))
            if (mirIncludesMobile) {
                substitute(module("bes.max.mir:mir-android-native")).using(project(":mir-android-native"))
            }
            substitute(module("bes.max.mir:mir-test-support")).using(project(":mir-test-support"))
        }
    }
}

include(":androidApp")
include(":shared")
include(":domain:providers", ":domain:map-builder", ":domain:activity")
include(":feature:shell", ":feature:constructor", ":feature:library", ":feature:viewer")

include(
    ":core:ui",
    ":core:sharing",
    ":core:location",
    ":core:network",
    ":core:database",
    ":core:mbtiles",
    ":core:datastore",
    ":core:storage",
    ":core:tiff-native",
    ":core:proj-native",
    ":core:map-engine",
    ":core:di",
)

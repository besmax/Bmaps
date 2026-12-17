/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType

plugins {
    id("app.android.library")
    id("app.compose.multiplatform")
    id("app.di")
}

check(project.path == ":shared") { "Only :shared may generate the application framework" }

val mirLinkSmoke = providers.gradleProperty("mir.linkSmoke").orNull == "true"
val mirRenderer = providers.gradleProperty("mir.renderer").orNull == "true"
val mirLab = providers.gradleProperty("mir.lab").orNull == "true"
require(!mirLab || mirRenderer) { "mir.lab requires -Pmir.renderer=true" }
val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val mirCore = catalog.findLibrary("mir-core").get()

if (mirLinkSmoke) {
    require(providers.gradleProperty("mir.mobile").orNull == "true" &&
        providers.gradleProperty("mir.samples").orNull == "true") {
        "mir.linkSmoke requires -Pmir.mobile=true and -Pmir.samples=true"
    }
}

kotlin {
    if (mirLinkSmoke) {
        // The default hierarchy attaches iosMain after project configuration.
        sourceSets.maybeCreate("iosMain")
        sourceSets.named("iosMain") {
            dependencies { api(mirCore) }
        }
    }
    targets.withType<KotlinNativeTarget>().configureEach {
        val appBuildTypes = if (mirRenderer && !mirLab) listOf(NativeBuildType.DEBUG) else
            listOf(NativeBuildType.DEBUG, NativeBuildType.RELEASE)
        binaries.framework(buildTypes = appBuildTypes) {
            baseName = "Shared"
            isStatic = true
            if (mirRenderer) {
                val iosMinimum = catalog.findVersion("mir-ios-minVersion").get().requiredVersion
                linkTaskProvider.configure {
                    toolOptions.freeCompilerArgs.add("-Xoverride-konan-properties=minVersion.ios=$iosMinimum")
                }
            }
        }
        if (mirLinkSmoke) {
            binaries.framework("mirLinkSmoke", listOf(NativeBuildType.RELEASE)) {
                baseName = "SharedMirLinkSmoke"
                isStatic = false
                export(mirCore)
                val iosMinimum = catalog.findVersion("mir-ios-minVersion").get().requiredVersion
                linkTaskProvider.configure {
                    toolOptions.freeCompilerArgs.add("-Xoverride-konan-properties=minVersion.ios=$iosMinimum")
                }
                // Pull both entry points from Mir's embedded archives even with dead stripping.
                linkerOpts(
                    "-u", "_mir_probe_start",
                    "-u", "_mir_bgfx_start",
                    "-undefined", "error",
                    "-framework", "OpenGLES",
                    "-framework", "Metal",
                    "-framework", "UIKit",
                    "-framework", "CoreGraphics",
                    "-framework", "QuartzCore",
                    "-framework", "CoreFoundation",
                    "-framework", "Foundation",
                )
            }
        }
    }
}

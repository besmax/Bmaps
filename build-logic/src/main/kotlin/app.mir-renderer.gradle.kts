/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.gradle.api.artifacts.VersionCatalogsExtension
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

plugins {
    id("app.android.library")
}

val mirRenderer = providers.gradleProperty("mir.renderer").orNull == "true"

kotlin {
    if (mirRenderer) {
        require(providers.gradleProperty("mir.mobile").orNull == "true" &&
            providers.gradleProperty("mir.samples").orNull == "true") {
            "mir.renderer requires -Pmir.mobile=true and -Pmir.samples=true"
        }
        val catalog = project.extensions.getByType<VersionCatalogsExtension>().named("libs")
        val recoverySources = project.objects.sourceDirectorySet("mirRecovery", "Mir recovery policy sources").apply {
            srcDir(rootProject.layout.projectDirectory.dir("mir/mir-sample/src/commonMain/kotlin"))
            include("bes/max/mir/sample/RendererRecovery.kt", "bes/max/mir/sample/RendererRecoveryState.kt")
        }

        sourceSets.commonMain {
            kotlin.srcDir("src/mirMain/kotlin")
            kotlin.source(recoverySources)
            dependencies { implementation(catalog.findLibrary("mir-core").get()) }
        }
        sourceSets.configureEach {
            when (name) {
                "androidMain" -> kotlin.srcDir("src/mirAndroid/kotlin")
                "androidHostTest" -> kotlin.srcDir("src/mirAndroidTest/kotlin")
                "iosMain" -> kotlin.srcDir("src/mirIos/kotlin")
                "iosTest" -> kotlin.srcDir("src/mirIosTest/kotlin")
                else -> Unit
            }
        }
        val iosMinimum = catalog.findVersion("mir-ios-minVersion").get().requiredVersion
        targets.withType<KotlinNativeTarget>().configureEach {
            compilerOptions.freeCompilerArgs.add("-Xoverride-konan-properties=minVersion.ios=$iosMinimum")
        }
    } else {
        sourceSets.commonMain {
            kotlin.srcDir("src/legacyMain/kotlin")
        }
    }
}

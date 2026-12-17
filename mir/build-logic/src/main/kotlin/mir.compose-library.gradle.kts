/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    id("mir.local-publishing")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val mobile = providers.gradleProperty("mir.mobile").orNull == "true"
if (mobile) pluginManager.apply("mir.compose-android")

kotlin {
    jvmToolchain(21)
    jvm()
    if (mobile) {
        applyDefaultHierarchyTemplate()
        val floor = catalog.findVersion("ios-minVersion").get().requiredVersion
        listOf(iosArm64(), iosSimulatorArm64()).forEach {
            it.compilerOptions.freeCompilerArgs.add("-Xoverride-konan-properties=minVersion.ios=$floor")
        }
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":mir-core"))
            api(catalog.findLibrary("compose-foundation").get())
        }
        commonTest.dependencies {
            implementation(catalog.findLibrary("kotlin-test").get())
        }
        configureEach {
            if (name == "jvmMain" || name == "iosMain") kotlin.srcDir("src/skiaMain/kotlin")
        }
    }
}

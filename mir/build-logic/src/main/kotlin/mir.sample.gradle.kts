/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val floor = catalog.findVersion("ios-minVersion").get().requiredVersion
kotlin {
    applyDefaultHierarchyTemplate()
    jvmToolchain(21)
    jvm()
    androidLibrary {
        namespace = "bes.max.mir.sample.shared"
        compileSdk { version = release(catalog.findVersion("android-compileSdk").get().requiredVersion.toInt()) { minorApiLevel = 0 } }
        minSdk = catalog.findVersion("android-minSdk").get().requiredVersion.toInt()
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.compilerOptions.freeCompilerArgs.add("-Xoverride-konan-properties=minVersion.ios=$floor")
        it.binaries.framework {
            baseName = "MirProbe"
            isStatic = true
        }
    }
    sourceSets {
        commonMain.dependencies {
            implementation(project(":mir-core"))
            api(catalog.findLibrary("compose-foundation").get())
        }
        commonTest.dependencies { implementation(catalog.findLibrary("kotlin-test").get()) }
    }
}

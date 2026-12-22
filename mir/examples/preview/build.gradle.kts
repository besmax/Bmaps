/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

buildscript {
    dependencies { classpath(libs.android.gradle.plugin) }
}

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    jvmToolchain(21)
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.compilerOptions.freeCompilerArgs.add("-Xoverride-konan-properties=minVersion.ios=16.0")
        target.binaries.executable { entryPoint = "preview.main" }
    }
    sourceSets {
        commonMain.dependencies { implementation(libs.mir.compose) }
        iosMain { kotlin.srcDir("screen") }
    }
}

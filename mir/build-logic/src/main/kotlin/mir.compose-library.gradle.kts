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
val hostOs = providers.systemProperty("os.name").get().let {
    when {
        it.startsWith("Mac") -> "macos"
        it.startsWith("Windows") -> "windows"
        else -> "linux"
    }
}
val hostArch = when (providers.systemProperty("os.arch").get()) {
    "aarch64", "arm64" -> "arm64"
    else -> "x64"
}
val mobile = mirMobileEnabled
val renderer = mirRendererEnabled
if (mobile) pluginManager.apply("mir.compose-android")

kotlin {
    if (providers.gradleProperty("mir.checkAbi").orNull == "true") {
        @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
        abiValidation()
    }
    jvmToolchain(21)
    jvm()
    if (mobile) {
        applyDefaultHierarchyTemplate()
        val floor = catalog.findVersion("ios-minVersion").get().requiredVersion
        listOf(iosArm64(), iosSimulatorArm64()).forEach {
            it.compilerOptions.freeCompilerArgs.add("-Xoverride-konan-properties=minVersion.ios=$floor")
            if (providers.environmentVariable("MIR_REPRODUCIBLE_ROOT").isPresent) {
                it.compilerOptions.freeCompilerArgs.add("-Xklib-relative-path-base=${rootProject.projectDir.canonicalPath}")
            }
        }
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":mir-core"))
            api(catalog.findLibrary("compose-foundation").get())
        }
        jvmTest.dependencies {
            runtimeOnly(catalog.findLibrary("skiko-$hostOs-$hostArch").get())
        }
        commonTest.dependencies {
            implementation(catalog.findLibrary("kotlin-test").get())
        }
        configureEach {
            when (name) {
                "jvmMain" -> kotlin.srcDir("src/noRenderer/kotlin")
                "androidMain" -> kotlin.srcDir(if (renderer) "src/mirAndroid/kotlin" else "src/noRenderer/kotlin")
                "iosMain" -> kotlin.srcDir(if (renderer) "src/mirIos/kotlin" else "src/noRenderer/kotlin")
            }
            if (name == "jvmMain" || name == "iosMain") kotlin.srcDir("src/skiaMain/kotlin")
        }
    }
}

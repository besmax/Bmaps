/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("mir.local-publishing")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

kotlin {
    if (providers.gradleProperty("mir.checkAbi").orNull == "true") {
        @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
        abiValidation()
    }
    jvmToolchain(21)
    jvm()
    sourceSets {
        commonMain.dependencies {
            api(catalog.findLibrary("coroutines-core").get())
        }
        commonTest.dependencies {
            implementation(catalog.findLibrary("kotlin-test").get())
            implementation(catalog.findLibrary("coroutines-test").get())
        }
    }
}

if (mirMobileEnabled) {
    pluginManager.apply("mir.android-kmp")
    pluginManager.apply("mir.ios-library")
}

val jniHostDir = providers.gradleProperty("mir.jniHostDir")
if (jniHostDir.isPresent) {
    kotlin.sourceSets.named("jvmTest") {
        kotlin.srcDirs("src/androidMain/kotlin", "src/androidJniHostTest/kotlin")
    }
    tasks.named<Test>("jvmTest") {
        jvmArgs("-Xcheck:jni", "-Djava.library.path=" + jniHostDir.get())
        inputs.dir(jniHostDir)
    }
}

if (project.name == "mir-core") {
    kotlin.sourceSets.configureEach {
        when (name) {
            "androidMain", "jvmMain" -> kotlin.srcDir("src/jniMain/kotlin")
            "iosTest" -> kotlin.srcDir("src/nativeClusterTest/kotlin")
            "jvmTest" -> if (providers.gradleProperty("mir.jniHostDir").isPresent) {
                kotlin.srcDir("src/nativeClusterTest/kotlin")
            }
            else -> Unit
        }
    }
}

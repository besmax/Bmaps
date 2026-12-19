/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

kotlin {
    androidLibrary {
        namespace = "bes.max.mir.core"
        compileSdk {
            version = release(catalog.findVersion("android-compileSdk").get().requiredVersion.toInt()) {
                minorApiLevel = 0
            }
        }
        minSdk = catalog.findVersion("android-minSdk").get().requiredVersion.toInt()
        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
    }
    sourceSets.named("androidMain") {
        if (mirRendererEnabled) kotlin.srcDir("src/mirAndroid/kotlin")
        if (mirRendererEnabled && providers.gradleProperty("mir.direct").orNull == "true") {
            kotlin.srcDir("src/mirDirectAndroid/kotlin")
        }
        dependencies {
            implementation(project(":mir-android-native"))
        }
    }
}

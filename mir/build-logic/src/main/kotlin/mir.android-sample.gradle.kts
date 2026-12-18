/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
android {
    namespace = "bes.max.mir.sample"
    compileSdk { version = release(catalog.findVersion("android-compileSdk").get().requiredVersion.toInt()) { minorApiLevel = 0 } }
    defaultConfig {
        minSdk = catalog.findVersion("android-minSdk").get().requiredVersion.toInt()
        targetSdk = catalog.findVersion("android-compileSdk").get().requiredVersion.toInt()
    }
    buildFeatures { compose = true }
    if (providers.gradleProperty("mir.direct").orNull == "true") {
        providers.gradleProperty("mir.validationDir").orNull?.let {
            sourceSets.named("debug") { jniLibs.srcDir(it) }
        }
    }
    sourceSets.named("main") { assets.srcDir(rootProject.file("sample-assets")) }
}
dependencies {
    implementation(project(":mir-core"))
    implementation(project(":mir-sample"))
    implementation(catalog.findLibrary("activity-compose").get())
}

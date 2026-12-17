/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

plugins {
    id("com.android.library")
    id("mir.local-publishing")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

val withSamples = providers.gradleProperty("mir.samples").orNull == "true"
val withRenderer = mirRendererEnabled

val direct = providers.gradleProperty("mir.direct").orNull == "true"
require(!direct || withSamples) { "mir.direct requires the sample build" }

android {
    namespace = "bes.max.mir.nativecore"
    compileSdk {
        version = release(catalog.findVersion("android-compileSdk").get().requiredVersion.toInt()) {
            minorApiLevel = 0
        }
    }
    ndkVersion = catalog.findVersion("android-ndk").get().requiredVersion
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
        minSdk = catalog.findVersion("android-minSdk").get().requiredVersion.toInt()
        ndk.abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        externalNativeBuild.cmake {
            arguments += listOf("-DANDROID_STL=c++_static", "-DBUILD_TESTING=OFF")
            arguments += "-DMIR_BGFX_PROBE=" + if (withSamples) "ON" else "OFF"
            arguments += "-DMIR_RENDERER=" + if (withRenderer) "ON" else "OFF"
            targets += "mir_core"
            arguments += "-DMIR_DIRECT_SAMPLE=" + if (direct) "ON" else "OFF"
        }
    }
    if (direct) buildTypes.getByName("debug").externalNativeBuild.cmake.targets += "mir_direct"
    if (withRenderer && direct && providers.gradleProperty("mir.driver").orNull == "direct") {
        buildTypes.getByName("release").externalNativeBuild.cmake.targets += "mir_direct"
    }
    publishing.singleVariant("release")
    externalNativeBuild.cmake {
        path = rootProject.file("CMakeLists.txt")
        version = catalog.findVersion("native-cmake").get().requiredVersion
    }
}

components.configureEach {
    if (name == "release") {
        val releaseComponent = this
        publishing.publications.register<MavenPublication>("release") {
            from(releaseComponent)
        }
    }
}

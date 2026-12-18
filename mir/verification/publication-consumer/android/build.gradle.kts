/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import com.android.build.api.artifact.SingleArtifact
import java.util.zip.ZipFile
import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val mirVersion = libs.versions.mir.get()

android {
    buildFeatures { compose = true }
    namespace = "smoke.android"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) { minorApiLevel = 0 }
    }
    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
    }
}

dependencies {
    implementation("bes.max.mir:mir-compose:$mirVersion")
}

androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
    val apkDirectory = variant.artifacts.get(SingleArtifact.APK)
    val apkLoader = variant.artifacts.getBuiltArtifactsLoader()
    val runtime = variant.runtimeConfiguration

    tasks.register("verifyAndroidPublication") {
        inputs.dir(apkDirectory)
        doLast {
            val modules = runtime.incoming.resolutionResult.allComponents
                .mapNotNull { it.id as? ModuleComponentIdentifier }
                .filter { it.group == "bes.max.mir" }
            val expectedModules = setOf(
                "mir-compose", "mir-compose-android", "mir-core", "mir-core-android", "mir-android-native",
            )
            check(modules.map { it.module }.toSet() == expectedModules) { modules }
            check(modules.all { it.version == mirVersion }) { modules }

            val expected = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
                .map { "lib/$it/libmir.so" }.toSet()
            val apkPath = checkNotNull(apkLoader.load(apkDirectory.get())).elements.single().outputFile
            ZipFile(apkPath).use { apk ->
                val libraries = apk.entries().asSequence().map { it.name }
                    .filter { it.startsWith("lib/") && it.endsWith("/libmir.so") }.toSet()
                check(apk.getEntry("assets/mir/third-party/bgfx/bgfx.txt") != null)
                check(apk.entries().asSequence().none { it.name.endsWith("/libmir_direct.so") })
                check(libraries == expected) { "Expected $expected in the consumer APK, found $libraries" }
            }
        }
    }
}

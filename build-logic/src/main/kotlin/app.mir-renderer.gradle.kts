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

val disabledFeatures = listOf("mir.mobile", "mir.renderer", "mir.compose").filter {
    providers.gradleProperty(it).orNull == "false"
}
if (disabledFeatures.isNotEmpty()) {
    // The standalone JVM fixture check can still resolve its own graph.
    configurations.configureEach {
        incoming.beforeResolve {
            if (dependencies.any { it.group == "bes.max.mir" || it.group == "io.github.besmax.mir" }) {
                error("Bmaps requires mobile Mir with the renderer and Compose. Remove overrides for ${disabledFeatures.joinToString()}.")
            }
        }
    }
}

val androidDriver = when (providers.gradleProperty("mir.driver").orNull) {
    null -> "Auto"
    "bgfx" -> "Bgfx"
    "direct" -> {
        require(providers.gradleProperty("mir.direct").orNull == "true") {
            "-Pmir.driver=direct requires -Pmir.direct=true"
        }
        "Direct"
    }
    else -> error("mir.driver must be direct or bgfx")
}
val catalog = project.extensions.getByType<VersionCatalogsExtension>().named("libs")

kotlin {
    sourceSets.commonMain {
        kotlin.srcDir("src/mirMain/kotlin")
        dependencies {
            if (providers.gradleProperty("bmaps.mirCandidate").orNull == "true") {
                implementation(catalog.findLibrary("preview-mir-core").get())
                implementation(catalog.findLibrary("preview-mir-compose").get())
            } else {
                implementation(catalog.findLibrary("mir-core").get())
                implementation(catalog.findLibrary("mir-compose").get())
            }
        }
    }
    sourceSets.configureEach {
        when (name) {
            "androidMain" -> kotlin.srcDirs("src/mirAndroid/kotlin", "src/mirAndroid$androidDriver/kotlin")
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
}

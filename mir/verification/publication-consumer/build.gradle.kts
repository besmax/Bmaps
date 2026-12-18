/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.gradle.api.artifacts.component.ModuleComponentIdentifier

buildscript {
    if (providers.gradleProperty("mir.mobile").orNull != "false") {
        dependencies { classpath(libs.android.gradle.plugin) }
    }
}

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

val mobile = providers.gradleProperty("mir.mobile").orNull != "false"
val baseVersion = libs.versions.mir.get()
val mirVersion = when {
    mobile -> baseVersion
    baseVersion.endsWith("-SNAPSHOT") -> baseVersion.removeSuffix("-SNAPSHOT") + "-portable-SNAPSHOT"
    else -> "$baseVersion-portable"
}

kotlin {
    jvmToolchain(21)
    jvm()
    if (mobile) {
        val iosMinimum = libs.versions.ios.minVersion.get()
        listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
            target.compilerOptions.freeCompilerArgs.add(
                "-Xoverride-konan-properties=airplaneMode=true;minVersion.ios=$iosMinimum"
            )
            target.binaries.executable {
                entryPoint = "smoke.main"
            }
        }
    }
    sourceSets {
        commonMain.dependencies {
            implementation("bes.max.mir:mir-compose:$mirVersion")
        }
        jvmMain.dependencies {
            implementation("bes.max.mir:mir-test-support:$mirVersion")
        }
    }
}

allprojects {
    configurations.configureEach {
        resolutionStrategy.useGlobalDependencySubstitutionRules = false
    }
}

val jvmMain = kotlin.targets.getByName("jvm").compilations.getByName("main")
val jvmRuntime = configurations.named(jvmMain.runtimeDependencyConfigurationName!!)

tasks.register<JavaExec>("verifyJvmPublication") {
    val runtime = jvmRuntime.get()
    classpath(jvmMain.output.allOutputs, runtime)
    mainClass = "smoke.JvmSmokeKt"
    doFirst {
        val modules = runtime.incoming.resolutionResult.allComponents
            .mapNotNull { it.id as? ModuleComponentIdentifier }
            .filter { it.group == "bes.max.mir" }
        val expected = setOf("mir-compose", "mir-compose-jvm", "mir-core", "mir-core-jvm", "mir-test-support")
        check(modules.map { it.module }.toSet() == expected) { modules }
        check(modules.all { it.version == mirVersion }) { modules }
    }
}

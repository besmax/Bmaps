/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.application) apply false
}

val mobile = providers.gradleProperty("mir.mobile").orNull == "true"
val mirVersion = libs.versions.mir.get()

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
            implementation("bes.max.mir:mir-core:$mirVersion")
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
        check(modules.map { it.module }.toSet() == setOf("mir-core", "mir-core-jvm", "mir-test-support")) { modules }
        check(modules.all { it.version == mirVersion }) { modules }
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

kotlin {
    jvmToolchain(21)
    jvm()
    sourceSets {
        commonMain {
            kotlin.srcDir("../src/commonMain/kotlin")
            dependencies { implementation(libs.mir.core) }
        }
    }
}

val client = kotlin.targets.getByName("jvm").compilations.getByName("main")
tasks.register<JavaExec>("verifyPlane") {
    classpath(client.output.allOutputs, configurations.named(client.runtimeDependencyConfigurationName!!))
    mainClass.set("preview.PlaneKt")
    jvmArgs("-Djava.library.path=" + file("build/no-native").absolutePath)
}

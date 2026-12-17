/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
    id("app.android.library")
    id("app.compose.multiplatform")
    id("app.di")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

val labEnabled = providers.gradleProperty("mir.lab").orNull == "true"
if (project.path == ":feature:viewer") {
    val directory = if (labEnabled) "mirLab" else "noLab"
    kotlin.sourceSets.commonMain { kotlin.srcDir("src/$directory/kotlin") }
    if (labEnabled) {
        kotlin.sourceSets.commonTest { kotlin.srcDir("src/mirLabTest/kotlin") }
        val merged = layout.buildDirectory.dir("generated/mirLab/resources")
        val prepareLab = tasks.register<Sync>("mergeMirLabResources") {
            from("src/commonMain/composeResources", "src/mirLab/composeResources")
            duplicatesStrategy = DuplicatesStrategy.FAIL
            into(merged)
        }
        compose.resources {
            customDirectory("commonMain", prepareLab.map { merged.get() })
        }
    }
}

kotlin {
    sourceSets.commonMain.dependencies {
        implementation(project(":core:di"))
        implementation(libs.findLibrary("metro-viewmodel-compose").get())
        implementation(libs.findLibrary("kotlinx-coroutines-core").get())
        implementation(libs.findLibrary("kotlinx-collections-immutable").get())
    }
    sourceSets.commonTest.dependencies {
        implementation(libs.findLibrary("kotlinx-coroutines-test").get())
    }
}

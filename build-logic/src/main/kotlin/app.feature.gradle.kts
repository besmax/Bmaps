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

if (project.path == ":feature:viewer") {
    val labSetting = gradle.startParameter.projectProperties["mir.lab"]
        ?: providers.environmentVariable("BMAPS_MIR_LAB").orNull
        ?: providers.gradleProperty("mir.lab").orNull
    val labEnabled = labSetting == "true"
    if (!labEnabled) {
        // Compose 1.12 overlays Android assets and leaves files from the preceding lab build.
        val copyTask = "copyAndroidMainComposeResourcesToAndroidAssets"
        val assetDir = projectDir.canonicalFile.resolve("build/generated/assets/$copyTask")
        val viewerDir = assetDir.resolve("composeResources/bmaps.feature.viewer.generated.resources")
        val labFiles = fileTree(viewerDir) {
            include("files/lab/**", "files/terrain/**")
            for (table in listOf("lab", "labart", "labdiag", "labadmission", "labtour", "offline_renderer")) {
                include("values*/$table.commonMain.cvr")
            }
        }
        tasks.matching { it.name == copyTask }.configureEach {
            doFirst {
                check(outputs.files.singleFile.canonicalFile == assetDir && viewerDir.canonicalFile == viewerDir) {
                    "Unexpected viewer Android asset directory"
                }
                for (file in labFiles) {
                    check(file.canonicalFile == file && file.toPath().startsWith(viewerDir.toPath()))
                    check(file.delete()) { "Could not prune generated lab resource: $file" }
                }
            }
        }
    }
    val directory = if (labEnabled) "mirLab" else "noLab"
    kotlin.sourceSets.commonMain { kotlin.srcDir("src/$directory/kotlin") }
    if (labEnabled) {
        kotlin.sourceSets.commonMain { dependencies { implementation(libs.findLibrary(if (providers.gradleProperty("bmaps.mirCandidate").orNull == "true") "preview-mir-core" else "mir-core").get()) } }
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

if (project.path == ":feature:shell" && providers.gradleProperty("bmaps.mirCandidate").orNull == "true") {
    val directory = layout.buildDirectory.dir("generated/mirCandidate/resources")
    val prepare = tasks.register<Sync>("prepareMirCandidateResources") {
        from("src/commonMain/composeResources")
        exclude("files/third-party/bgfx/**", "files/third-party/android-runtime.txt")
        into(directory)
    }
    compose.resources.customDirectory("commonMain", prepare.map { directory.get() })

    // Compose overlays its Android output when switching from the composite profile.
    tasks.matching { it.name == "copyAndroidMainComposeResourcesToAndroidAssets" }.configureEach {
        val assets = layout.buildDirectory.dir("generated/assets/$name")
        val stale = fileTree(assets) {
            include("composeResources/*/files/third-party/bgfx/**",
                "composeResources/*/files/third-party/android-runtime.txt")
        }
        doFirst {
            val root = assets.get().asFile.canonicalFile
            check(outputs.files.singleFile.canonicalFile == root)
            for (file in stale) {
                val relative = file.relativeTo(assets.get().asFile)
                check(file.canonicalFile == root.resolve(relative) && file.delete()) { "Cannot prune $file" }
            }
        }
    }
}

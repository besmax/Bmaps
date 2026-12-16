/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val iosMinimum = catalog.findVersion("ios-minVersion").get().requiredVersion
val mirRoot = rootProject.layout.projectDirectory
val samplesEnabled = providers.gradleProperty("mir.samples").orNull == "true"

extensions.configure<KotlinMultiplatformExtension> {
    mapOf(iosArm64() to "iphoneos", iosSimulatorArm64() to "iphonesimulator").forEach { (target, sdk) ->
        val archiveDirectory = layout.buildDirectory.dir("native/${target.name}/archive")
        val buildArchive = tasks.register<MirIosArchive>("buildMirArchiveFor${target.name.replaceFirstChar(Char::uppercaseChar)}") {
            sourceDirectory.set(mirRoot)
            withSamples.set(samplesEnabled)
            if (samplesEnabled) sources.from(mirRoot.dir("deps"))
            sources.from(mirRoot.file("CMakeLists.txt"), mirRoot.dir("native/include"), mirRoot.dir("native/src"))
            sdkPath.set(providers.exec {
                commandLine("xcrun", "--sdk", sdk, "--show-sdk-path")
            }.standardOutput.asText.map(String::trim))
            this.deploymentTarget.set(iosMinimum)
            cmakeDirectory.set(layout.buildDirectory.dir("native/${target.name}/cmake"))
            this.archiveDirectory.set(archiveDirectory)
        }
        val libraries = if (samplesEnabled) listOf("mir_core", "bgfx", "bimg", "bx") else listOf("mir_core")
        val archives = libraries.map { name -> buildArchive.flatMap { it.archiveDirectory.file("lib$name.a") } }
        target.compilerOptions.freeCompilerArgs.add("-Xoverride-konan-properties=minVersion.ios=$iosMinimum")
        target.compilations.named("main") {
            val interop = cinterops.create("mir") {
                definitionFile.set(layout.projectDirectory.file("src/nativeInterop/cinterop/mir.def"))
                includeDirs(mirRoot.dir("native/include"))
                extraOpts("-libraryPath", archiveDirectory.get().asFile.absolutePath)
                libraries.forEach { extraOpts("-staticLibrary", "lib$it.a") }
            }
            tasks.matching { it.name == interop.interopProcessingTaskName }.configureEach {
                dependsOn(buildArchive)
                inputs.files(archives)
            }
        }
    }
}

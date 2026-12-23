/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType

plugins {
    id("app.android.library")
    id("app.compose.multiplatform")
    id("app.di")
}

check(project.path == ":shared") { "Only :shared may generate the application framework" }

val mirLinkSmoke = providers.gradleProperty("mir.linkSmoke").orNull == "true"
val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val mirCore = catalog.findLibrary(if (providers.gradleProperty("bmaps.mirCandidate").orNull == "true") "preview-mir-core" else "mir-core").get()
val iosMinimum = catalog.findVersion("mir-ios-minVersion").get().requiredVersion

if (mirLinkSmoke) {
    require(providers.gradleProperty("mir.mobile").orNull == "true" &&
        providers.gradleProperty("mir.samples").orNull == "true") {
        "mir.linkSmoke requires -Pmir.mobile=true and -Pmir.samples=true"
    }
}

kotlin {
    if (mirLinkSmoke) {
        // The default hierarchy attaches iosMain after project configuration.
        sourceSets.maybeCreate("iosMain")
        sourceSets.named("iosMain") {
            dependencies { api(mirCore) }
        }
    }
    targets.withType<KotlinNativeTarget>().configureEach {
        binaries.framework {
            baseName = "Shared"
            isStatic = true
            linkTaskProvider.configure {
                toolOptions.freeCompilerArgs.add("-Xoverride-konan-properties=minVersion.ios=$iosMinimum")
            }
        }
        if (mirLinkSmoke) {
            binaries.framework("mirLinkSmoke", listOf(NativeBuildType.RELEASE)) {
                baseName = "SharedMirLinkSmoke"
                isStatic = false
                export(mirCore)
                linkTaskProvider.configure {
                    toolOptions.freeCompilerArgs.add("-Xoverride-konan-properties=minVersion.ios=$iosMinimum")
                }
                // Pull both entry points from Mir's embedded archives even with dead stripping.
                linkerOpts(
                    "-u", "_mir_probe_start",
                    "-u", "_mir_bgfx_start",
                    "-undefined", "error",
                    "-framework", "OpenGLES",
                    "-framework", "Metal",
                    "-framework", "UIKit",
                    "-framework", "CoreGraphics",
                    "-framework", "QuartzCore",
                    "-framework", "CoreFoundation",
                    "-framework", "Foundation",
                )
            }
        }
    }
}

if (providers.gradleProperty("bmaps.mirCandidate").orNull == "true") {
    val core = mirCore.get()
    val script = rootProject.layout.projectDirectory.file("scripts/mir_app_notices.py")
    val sdk = providers.environmentVariable("SDK_NAME").orNull
    val bundle = providers.environmentVariable("TARGET_BUILD_DIR")
        .zip(providers.environmentVariable("UNLOCALIZED_RESOURCES_FOLDER_PATH")) { root, path -> File(root, path) }
    mapOf("IosArm64" to "iphoneos", "IosSimulatorArm64" to "iphonesimulator").forEach { (target, platform) ->
        val module = "${core.name}-${target.lowercase()}"
        val interop = configurations.create("mirNotices$target") {
            isCanBeConsumed = false
            isTransitive = false
            attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage::class.java, "kotlin-api"))
            attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category::class.java, Category.LIBRARY))
        }
        dependencies.add(interop.name, "${core.group}:$module:${core.version}:cinterop-mir@klib")
        val destination = layout.buildDirectory.dir("mirNotices/$target")
        val artifact = interop.elements.map { it.single().asFile }
        val stage = tasks.register<Exec>("stageMirNotices$target") {
            inputs.files(interop)
            inputs.file(script)
            outputs.dir(destination)
            executable("python3")
            argumentProviders.add(CommandLineArgumentProvider {
                listOf("-B", script.asFile.path, "stage", artifact.get().path, destination.get().asFile.path)
            })
        }
        if (sdk?.startsWith(platform) == true && bundle.isPresent) {
            val copy = mapOf("Terms" to module, "Graphics" to "mir/third-party/bgfx").map { (kind, path) ->
                tasks.register<Sync>("embedMir$kind$target") {
                    dependsOn(stage)
                    from(destination.map { it.dir(path) })
                    into(bundle.map { it.resolve(path) })
                }
            }
            tasks.matching { it.name == "embedAndSignAppleFrameworkForXcode" }.configureEach {
                dependsOn(copy)
            }
        }
    }
}

/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

plugins {
    alias(libs.plugins.dokka)
    id("mir.dokka-reference")
}

// Mobile source sets already include all internal JNI and Skia files shared with JVM.
// Keep the common API visible and avoid submitting those files to Dokka twice.
if (providers.gradleProperty("mir.mobile").orNull == "true") {
    subprojects {
        pluginManager.withPlugin("org.jetbrains.dokka") {
            val jvmSources = layout.projectDirectory.dir("src/jvmMain/kotlin")
            extensions.configure<org.jetbrains.dokka.gradle.DokkaExtension> {
                dokkaSourceSets.configureEach {
                    if (name == "jvmMain") {
                        check(jvmSources.asFileTree.isEmpty) { "Document new JVM-only sources before suppressing duplicate shared files" }
                        suppress.set(true)
                    }
                }
            }
        }
    }
}

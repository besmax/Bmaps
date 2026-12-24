/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.gradle.api.publish.maven.tasks.AbstractPublishToMaven
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository

plugins {
    `maven-publish`
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val candidate = providers.gradleProperty("mir.candidate").orNull == "true"
// The project group determines the Kotlin/Native library name and generated JVM signatures.
group = "bes.max.mir"
val releaseGroup = catalog.findLibrary("preview-mir-core").get().get().module.group
val baseVersion = catalog.findVersion("mir").get().requiredVersion
version = when {
    candidate -> catalog.findVersion("mirPreview").get().requiredVersion
    mirMobileEnabled -> baseVersion
    baseVersion.endsWith("-SNAPSHOT") -> baseVersion.removeSuffix("-SNAPSHOT") + "-portable-SNAPSHOT"
    else -> "$baseVersion-portable"
}

val repositoryDirectory = providers.gradleProperty("mir.publicationRepository").orNull?.let { path ->
    require(File(path).isAbsolute) { "mir.publicationRepository must be an absolute local directory" }
    require(gradle.parent == null && rootProject.findProject(":mir-compose") != null &&
        mirRendererEnabled == mirMobileEnabled && providers.gradleProperty("mir.samples").orNull != "true" &&
        providers.gradleProperty("mir.direct").orNull != "true" && providers.gradleProperty("mir.driver").orNull != "direct"
    ) {
        "Mir publication requires standalone Mir with Compose, matching mobile and renderer flags, and no samples or Direct."
    }
    require(!mirMobileEnabled || providers.systemProperty("os.name").get().startsWith("Mac")) {
        "Mobile publication requires macOS for both Apple targets. Use -Pmir.mobile=false for portable artifacts."
    }
    val directory = File(path).canonicalFile
    if (candidate) {
        require(mirMobileEnabled && !version.toString().endsWith("-SNAPSHOT"))
        require(gradle.gradleVersion == "9.3.1" && JavaVersion.current() == JavaVersion.VERSION_21)
        require(!directory.exists() || directory.listFiles()?.isEmpty() == true) {
            "Mir candidate requires an empty staging directory."
        }
    }
    directory
}

if (candidate) {
    require(repositoryDirectory != null)
    tasks.withType<AbstractArchiveTask>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }
    if (project.name == "mir-test-support") {
        tasks.withType<PublishToMavenRepository>().configureEach { enabled = false }
    }
}

tasks.named("publish") {
    onlyIf {
        require(repositoryDirectory != null) { "Set mir.publicationRepository to an absolute local directory." }
        true
    }
}

tasks.withType<AbstractPublishToMaven>().configureEach {
    onlyIf { task ->
        val destination = (task as? PublishToMavenRepository)?.repository
        require(repositoryDirectory != null && destination?.name == "MirLocal" &&
            destination.url.scheme == "file" && File(destination.url).canonicalFile == repositoryDirectory
        ) { "Publish only to the explicit local mir.publicationRepository directory." }
        true
    }
}

if (mirRendererEnabled) {
    val notices = rootProject.file("sample-assets/third-party/bgfx")
    val module = project.name
    tasks.withType<Zip>().configureEach {
        val location = when {
            module == "mir-android-native" && name == "bundleReleaseAar" -> "assets"
            module == "mir-core" && name.contains("cinterop", ignoreCase = true) && name.endsWith("Klib") ->
                "default/resources"
            else -> return@configureEach
        }
        from(notices) { into("$location/mir/third-party/bgfx") }
    }
}

publishing {
    if (repositoryDirectory != null) {
        repositories {
            maven {
                name = "MirLocal"
                url = repositoryDirectory.toURI()
            }
        }
    }

    publications.withType<MavenPublication>().configureEach {
        if (candidate) groupId = releaseGroup
        pom {
            name.set("Mir " + project.name)
            description.set("Kotlin Multiplatform plane rendering with optional cartography")
            url.set("https://github.com/besmax/Bmaps/tree/main/mir")
            scm {
                url.set("https://github.com/besmax/Bmaps")
                connection.set("scm:git:https://github.com/besmax/Bmaps.git")
                developerConnection.set("scm:git:ssh://git@github.com/besmax/Bmaps.git")
            }
            developers {
                developer {
                    id.set("besmax")
                    name.set("Maksim Bespalov")
                    url.set("https://github.com/besmax")
                }
            }
            licenses {
                license {
                    name.set("PolyForm Noncommercial License 1.0.0")
                    url.set("https://polyformproject.org/licenses/noncommercial/1.0.0")
                }
            }
            properties.put("mir.notice.copyright", "Copyright (c) 2026 Maksim Bespalov.")
            properties.put("mir.notice.project", "Bmaps — https://github.com/besmax/Bmaps")
        }
    }
}

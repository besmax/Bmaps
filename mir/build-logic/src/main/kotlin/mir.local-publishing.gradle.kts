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
group = "bes.max.mir"
val baseVersion = catalog.findVersion("mir").get().requiredVersion
version = when {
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
    File(path).canonicalFile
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
        pom {
            url.set("https://github.com/besmax/Bmaps")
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

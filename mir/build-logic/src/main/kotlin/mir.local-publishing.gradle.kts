/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

plugins {
    `maven-publish`
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
group = "bes.max.mir"
version = catalog.findVersion("mir").get().requiredVersion

val publicationRepository = providers.gradleProperty("mir.publicationRepository")
val withGraphics = mirRendererEnabled || providers.gradleProperty("mir.samples").orNull == "true"
tasks.withType<org.gradle.api.publish.maven.tasks.AbstractPublishToMaven>().configureEach {
    doFirst {
        require(!withGraphics) { "Publish from standalone Mir with mir.samples and mir.renderer disabled." }
    }
}

publishing {
    if (publicationRepository.isPresent) {
        require(!withGraphics) { "Publish from standalone Mir with mir.samples and mir.renderer disabled." }
        repositories {
            maven {
                name = "MirLocal"
                url = uri(rootProject.file(publicationRepository.get()))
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

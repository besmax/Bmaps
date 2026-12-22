/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    val repo = File(providers.gradleProperty("mir.repository").get())
                    require(repo.isAbsolute && repo.isDirectory)
                    url = repo.toURI()
                }
            }
            filter { includeGroup("io.github.besmax.mir") }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "preview"
include(":android", ":plane")

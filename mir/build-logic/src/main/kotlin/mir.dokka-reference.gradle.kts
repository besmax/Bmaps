/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

// Dokka is on this standalone root script's classpath only in reference builds.
check(project == rootProject && pluginManager.hasPlugin("org.jetbrains.dokka"))

val apiModules = listOf(":mir-core", ":mir-compose")
for (module in apiModules) {
    val library = project(module)
    library.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        library.pluginManager.apply("org.jetbrains.dokka")
    }
    dependencies { add("dokka", project(module)) }
}

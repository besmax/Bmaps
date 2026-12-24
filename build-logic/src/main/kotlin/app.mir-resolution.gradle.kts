/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val pinned = catalog.findLibrary("${mirPrefix}mir-core").get().get()
val groupId = pinned.group
val pinnedVersion = pinned.version

configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "bes.max.mir" || requested.group == "io.github.besmax.mir") {
            check(requested.group == groupId && requested.version == pinnedVersion &&
                target.group == groupId && target.version == pinnedVersion) {
                "Unexpected Mir dependency $requested -> $target. Expected $groupId at $pinnedVersion."
            }
        }
    }
}

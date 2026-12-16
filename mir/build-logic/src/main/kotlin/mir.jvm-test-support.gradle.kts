/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

plugins {
    `java-library`
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

group = "bes.max.mir"
version = catalog.findVersion("mir").get().requiredVersion

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

dependencies {
    testImplementation(catalog.findLibrary("junit").get())
}

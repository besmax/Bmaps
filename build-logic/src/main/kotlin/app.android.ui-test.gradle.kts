/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
    id("com.android.application")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
val sqliteHost = configurations.create("sqliteHost") {
    isCanBeConsumed = false
    isTransitive = false
}

val sqliteNatives = layout.buildDirectory.dir("sqliteHost")
val extractSqliteHost = tasks.register<Sync>("extractSqliteHost") {
    from(zipTree(sqliteHost.elements.map { it.single().asFile }))
    include("natives/**")
    into(sqliteNatives)
}

tasks.withType<Test>().configureEach {
    dependsOn(extractSqliteHost)
    val os = when {
        System.getProperty("os.name").startsWith("Mac") -> "osx"
        System.getProperty("os.name").startsWith("Windows") -> "windows"
        else -> "linux"
    }
    val arch = if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "arm64" else "x64"
    val directory = sqliteNatives.get().dir("natives/${os}_$arch")
    systemProperty("androidx.sqlite.driver.bundled.path", directory.asFile.absolutePath)
    systemProperty("androidx.sqlite.driver.bundled.name", System.mapLibraryName("sqliteJni"))
}

android {
    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    sourceSets.getByName("test").kotlin.srcDir("src/sharedTest/kotlin")
    sourceSets.getByName("androidTest").kotlin.srcDir("src/sharedTest/kotlin")
}

dependencies {
    add(sqliteHost.name, libs.findLibrary("androidx-sqlite-host").get())
    constraints {
        add("debugImplementation", libs.findLibrary("androidx-concurrent-futures-ktx").get().get()) {
            because("AndroidX Test and the debug app must resolve the same concurrent-futures version")
        }
    }
    add("androidTestImplementation", libs.findLibrary("androidx-compose-ui-test").get())
    add("androidTestImplementation", libs.findLibrary("androidx-testExt-junit").get())
    add("testImplementation", libs.findLibrary("androidx-compose-ui-test").get())
    add("testImplementation", libs.findLibrary("androidx-testExt-junit").get())
    add("testImplementation", libs.findLibrary("robolectric").get())
}

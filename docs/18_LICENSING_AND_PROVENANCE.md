# Licensing and provenance

Adopted 2026-09-29 at the project owner's request. Rightsholder: Maksim Bespalov. Canonical project: https://github.com/besmax/Bmaps. Licensing contact: bespalov.m.9@gmail.com.

## Public and commercial permissions

`LICENSE` contains the unmodified official PolyForm Noncommercial 1.0.0 text. `NOTICE` identifies the rightsholder and canonical URL using the license's `Required Notice:` mechanism. `COMMERCIAL-LICENSE.md` describes how to request individually negotiated additional permissions; it is not itself a commercial license. Permissions already granted by the public license remain available without individual approval, including its organizational exceptions. This is source-available software with noncommercial restrictions, not an OSI open-source license.

The policy applies to original Bmaps material. Upstream licenses and ownership remain intact; see `THIRD-PARTY-NOTICES.md`. Previously granted rights are not retroactively revoked by adding these files. External contributions require an explicit rights agreement before they can be offered under separate commercial terms; see `CONTRIBUTING.md`.

## Provenance notices

Original Kotlin/Kotlin DSL, Java, Swift, C and C++ headers/sources, Python, shell, CMake, and cinterop definition files carry SPDX identification, copyright, canonical project URL, and a license URL. File headers also travel with standalone components copied as files. When extracting a fragment, carry the applicable notice and license URL with it. There is no hidden runtime tracking or deliberately altered algorithm. These notices establish traceable origin; they cannot prevent someone from deleting a comment or override statutory exceptions.

`scripts/license_headers.py` checks tracked and untracked non-ignored original sources and synchronizes the root license documents with the copies packaged by `feature:shell`. Generated build outputs, downloaded native sources, Gradle wrapper scripts, binary fixtures, and externally licensed assets are outside the header writer's scope. [Bmaps CI](23_CI_CD.md#triggers) includes this check in the quality job. Review ownership before using `--write`; the script is not a copyright audit.

Settings includes a selectable About Bmaps/licensing card, including the installed app version code, the owner, canonical URL, public-license URL, and commercial contact, available offline. Full license, notice, and commercial request policy texts are bundled as Compose resources on both platforms. This section identifies Bmaps licensing; it does not claim to be a complete third-party license browser.

Mir graphics notices for bgfx, bx, bimg and related components belong in the shell’s `files/third-party/bgfx` resources in ordinary and lab packages. The [archive verifier](../mir/verification/prepare_bgfx.py) checks upstream notice material against the pinned sources. For standalone Mir consumers the [publication checker](../mir/verification/publication_check.py) checks those files under `assets/mir/third-party/bgfx` in the native Android AAR and `default/resources/mir/third-party/bgfx` in the Apple cinterop KLIBs. Bmaps retains its own user-visible notices. Keep [third-party notices](../THIRD-PARTY-NOTICES.md) with the release. Lab imagery and its credits belong to the optional lab configuration.

## Signed release procedure

`app.android.application` uses the Bmaps catalog NDK for final APK stripping, matching PROJ and libtiff. Mir’s native AAR uses the [Mir catalog](../mir/gradle/libs.versions.toml) NDK. Install both pinned versions. Keep native debug information outside the distributed APK. Stripping preserves the embedded PROJ database.

When packaging a release, inspect the build output for `Unable to strip` warnings and check `lib/*/*.so` for `.debug_*` sections. A universal Android package needs one `libmir.so` for each of `arm64-v8a`, `armeabi-v7a`, `x86` and `x86_64`. Mir owns the raster JNI class `bes.max.mir.graphics.MirBgfxAndroidNative`. Its `start`, `resize`, `upload`, `frame` and `stop` names use the `Java_bes_max_mir_graphics_MirBgfxAndroidNative_` prefix. The optional Direct binding uses `MirDirectAndroidNative` and `libmir_direct.so`. The [debug APK check](9_MAP_ENGINE.md#experimental-mir-renderer) also looks for cluster JNI names when the cluster index is present. Verify the actual optimized release separately.

The same convention plugin enables R8 code optimization and resource shrinking only for release, using `proguard-android-optimize.txt` and `androidApp/proguard-rules.pro`, following [Android's optimization guidance](https://developer.android.com/topic/performance/app-optimization/enable-app-optimization). JNI entry points retain their native modules' consumer rules. The pinned WorkManager dependency supplies worker-name/constructor rules, Room supplies database rules, and Kotlin Serialization supplies serializer rules. Application rules retain source and line information for stack-trace recovery. Archive `androidApp/build/outputs/mapping/release/mapping.txt` with each release's exact APK; mappings from another build cannot reliably decode its stack traces.

The [Android host](../androidApp/build.gradle.kts) currently signs release builds with the debug configuration. Configure production signing before distribution. Keep the signing key and passwords outside version control.

Signing requires the owner's existing GPG or SSH signing key and its corresponding Git/GitHub setup. This change creates no keys, changes no signing configuration, and signs no commits or releases. Once the owner has configured signing, use signed commits (`git commit -S`) and annotated signed release tags (`git tag -s <version> -m <message>`). Verify signatures with `git verify-commit <commit>` and `git verify-tag <version>`.

For each release, retain the tagged source archive, application artifacts, full commit ID, and SHA-256 checksums of those artifacts. Sign the checksum manifest using the owner's configured signing tool and publish the verification information alongside the release. A checksum alone proves neither authorship nor publication date. Tagging a release does not by itself sign APK/IPA files or a checksum manifest. Do not publish a release until its contents and licensing notices have been reviewed.

## Distribution requirements

Maintain the third-party dependency notice inventory alongside the shipped artifacts. [Release infrastructure](5_IMPLEMENTATION_PLAN.md#release-infrastructure) tracks open distribution work.

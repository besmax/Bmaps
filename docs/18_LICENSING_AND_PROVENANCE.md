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

## Mir redistribution review

The [preview contract](../mir/DISTRIBUTION.md#redistributing-binaries) describes the intended delivery. The initial review used packaging code and remaining outputs at `82a083ee` because its temporary repository was gone. On 2026-12-23 the [new signed rehearsal](5_IMPLEMENTATION_PLAN.md#mir-distribution) at `ca8ae8b0` allowed direct inspection of the native binaries and Javadoc archives. Repeat these checks on the exact release candidate before approving its digest.

| Payload | Evidence | Required before external distribution |
| --- | --- | --- |
| Original code | The owner confirmed rights under [PolyForm Noncommercial 1.0.0](../mir/LICENSE). The [POM convention](../mir/build-logic/src/main/kotlin/mir.local-publishing.gradle.kts) declares this license. The [packager](../mir/verification/notices.py) supplies the full terms and both required notice lines. | Preserve the [notice](../mir/NOTICE) and license in redistributed copies. Review the upstream rights separately. Keep [additional commercial permissions](../mir/COMMERCIAL-LICENSE.md) opt-in. |
| Native graphics | `python3 -B mir/verification/prepare_bgfx.py --check` matched four archives and twelve notice files against the [lock](../mir/deps/bgfx.lock.json). bgfx, bx and bimg use two-clause BSD terms. bgfx.cmake uses CC0. Apple Ninja dependencies include Metal C++ headers and ASTC encoder sources under Apache 2.0. | Keep copyright, conditions and disclaimers with binaries. Reconcile the [native inventory](#native-archive-and-link-evidence) with the notice set. Distinguish tool inputs from code included in the libraries. |
| Android runtime | The [native convention](../mir/build-logic/src/main/kotlin/mir.android-native.gradle.kts) selects static libc++. NDK 28.2.13676358 `llvm-readelf -d` on the local release AAR found only system dependencies on all four ABIs. The signed AAR was checked separately below. | Preserve the [runtime notices](../mir/verification/third-party/android-runtime.txt) in the final application. Repeat the object review on toolchain changes. |
| Native sources | The [archive writer](../mir/verification/candidate.py) now excludes native tests including 18 PNGs. The six target caches for `ca8ae8b0` had `MIR_BGFX_PROBE=OFF`. | Keep probe sources and assets out of production binaries. Repeat the shader comparison below when inputs change. |
| API documentation | All eleven Javadoc JARs use the same Dokka HTML tree. The reconstructed core JAR passed the existing notice check despite missing upstream texts. See [documentation assets](#documentation-assets). | Check every reference JAR against the [reviewed inventory](../mir/DISTRIBUTION.md#redistributing-binaries). |
| External dependencies | Coroutines and Compose Foundation resolve through Gradle. Standalone documentation also embeds frontend dependencies. | Audit copied code and assets separately from dependency declarations. Check the final applications for additional runtime components. |

### Native archive and link evidence

For each Android ABI in the `ca8ae8b0` export, obtain the final link command with `ninja -C <build-dir> -t commands mir_core`. Replay it in the same directory with a temporary output path and `-Wl,-Map=<map-path>`. All four unstripped outputs matched the originals byte for byte. After NDK `llvm-strip --strip-unneeded`, each also matched the signed AAR entry `jni/<abi>/libmir.so`.

Count distinct archive member names per library in each map. All four contained 16 bgfx, 4 bimg, 27 bx, 2 shader, 20 static libc++, 15 libc++abi and 5 libunwind members. Clang runtime builtins varied by ABI (12 arm64-v8a, 22 armeabi-v7a, 6 x86 and 2 x86_64). Each map also listed `crtbegin_so.o`. Include that startup object in the NDK rights review. Check header inputs with `ninja -t deps` as well. Android used Khronos headers and ASTC sources.

Extract the five static archives from each signed core `cinterop-mir.klib` and list members with `ar t`, excluding symbol indexes. Both iOS ARM64 and simulator ARM64 shipped 31 Mir, 24 bgfx, 4 bimg, 36 bx and 2 shader objects each. This measures what a consumer receives. The final application linker can discard objects. Neither member counts nor matching bytes establish permission to redistribute.

### Native distribution terms

The reviewed native components allow binary redistribution subject to their own terms. Mir’s license applies to original work. No permission to ship SDKs or compiler tools is assumed.

* For libc++, libc++abi and compiler-rt, the Android notice reproduces r28c `NOTICE.toolchain` lines 2425–2736, 2737–3048 and 2113–2424 respectively. Match the complete license banners and preserve all bytes between them. Form feeds elsewhere in the input make Python’s `splitlines()` unsuitable for numbered LF ranges. It also includes the [libunwind terms](https://github.com/llvm/llvm-project/blob/3b5e7c83a6e226d5bd7ed2e9b67449b64812074c/libunwind/LICENSE.TXT). The [LLVM exception](https://llvm.org/LICENSE.txt) addresses portions embedded by compiling source. Preserve the full terms and legacy notices for statically linked members without depending on that exception.
* The Android startup symbols and ELF note correspond to [Bionic startup code](https://github.com/aosp-mirror/platform_bionic/tree/b86008a9cd14a7748867d2232e6de439e4809c10/libc/arch-common/bionic). Retain the AOSP BSD conditions and disclaimer, Apache 2.0 terms for the atfork wrapper and the Berkeley notice for the ARM64 header. In the reviewed [crtbrand.S](https://github.com/aosp-mirror/platform_bionic/blob/b86008a9cd14a7748867d2232e6de439e4809c10/libc/arch-common/bionic/crtbrand.S), only the AArch64 branch includes an architecture-specific assembly header. All seven Bionic files matched the revision in the r28c toolchain’s `manifest_13624864.xml`. The libunwind license matched the LLVM base in `clang_source_info.md`. These checks establish source attribution without asserting a reproducible build of the precompiled startup objects. Preserve Khronos and ASTC notices on Android as well.
* For Apple, Mir ships static archives and relies on the consumer SDK for system frameworks. Keep the Metal C++ and ASTC Apache texts with the graphics notices. Inspect the final linked application for additional Kotlin/Native and platform dependencies.
* Rebuilding the nine shader containers with [shaderc 1.19.176](../mir/GRAPHICS.md#offline-shaders), the checked-in stage sources, fixture varying definition and locked bgfx shader include reproduced all nine byte for byte. Preserve the bgfx BSD notice for the shared include. The compiler stays on the build host.

### Documentation assets

The initial Javadoc archive omitted MIT permissions for React and PrismJS and the full font terms. The [packager](../mir/verification/notices.py) now checks the embedded frontend separately. The [regression tests](../mir/verification/test_dokka_notices.py) exercise missing and modified texts, changed content and unexpected assets. Run `python3 -B -m unittest test_dokka_notices test_dokka_inventory` from `mir/verification`.

To review a frontend update, match the static resources in generated HTML to the pinned Dokka Base JAR by SHA-256. For 2.3.0 this identified ten fonts, six scripts, five stylesheets and 31 SVGs. Compare the [Dokka license](https://github.com/Kotlin/dokka/blob/v2.3.0/LICENSE.txt) and [notice](https://github.com/Kotlin/dokka/blob/v2.3.0/NOTICE.txt), inspect the frontend imports including Ring UI and check [PrismJS](https://raw.githubusercontent.com/PrismJS/prism/v1.29.0/LICENSE) separately.

The [notice file](../mir/verification/third-party/dokka/NOTICE.txt) groups identical license texts under versioned package URLs. It covers 87 npm packages including a conservative set of transitive dependencies. This count includes packages that may have been eliminated during bundling. Match npm archives to the [frontend lock](https://github.com/Kotlin/dokka/blob/v2.3.0/dokka-subprojects/plugin-base-frontend/package-lock.json) where integrity values are available. The css-loader 7.1.2 entry lacked integrity data. Its text came from that version’s registry archive. The ten font files matched the corresponding Fontsource 5.2.5 distributions. Preserve the font copyright records for Inter 4.001 and JetBrains Mono 2.211 alongside the [OFL](https://openfontlicense.org/open-font-license-official-text/).

## Maven Central decision

As of 2026-12-23 the [Central Publisher Terms](https://central.sonatype.org/publish/producer-terms/) and [repository terms](https://repo1.maven.org/terms.html) distinguish the user license from the hosting grant. Section 4 requires the publisher to hold sufficient rights for the hosting grant, including sublicensing for that purpose. The grant is worldwide, perpetual and irrevocable. The owner must review those terms and third-party rights before accepting them. Published versions should be treated as permanent.

[Sonatype’s clarification](https://central.sonatype.org/news/20260908_publisher_tiers_commercial_use/) and [publishing limits](https://central.sonatype.org/publish/maven-central-publishing-limits/) specify two independent tests from October 1, 2026.

1. Assess whether publishing Mir supports the adoption, integration or operation of a commercial product or service. Mir works without a paid service. The owner distributes it free of charge under PolyForm Noncommercial and handles requests for additional rights directly. A downstream request alone does not establish a commercial purpose for publishing. Sonatype retains discretion over classification. Its rules do not require every publisher to contact support in advance. If classification remains unclear, asking Sonatype is a precaution. Commercial use of Central requires express permission and Publisher Pro regardless of volume.
2. Check monthly organization limits on file count, release size and release count in Usage Center when authorized. Supporting files count. The [local rehearsal](5_IMPLEMENTATION_PLAN.md#mir-distribution) had 390 files. Three identical releases would total 1,170 files against a published 90th percentile of 1,167 at review time. Percentiles are context only. Confirm how one deployment of eleven KMP modules counts and check current organization thresholds.

The owner confirmed GitHub name control. The [namespace rules](https://central.sonatype.org/register/namespace/) support a parent `io.github.besmax` for the corresponding personal GitHub identity and the proposed group `io.github.besmax.mir`. Automatic provisioning does not extend to an organization of the same name. Portal permission remains unverified. A valid POM and passing [artifact checks](https://central.sonatype.org/publish/requirements/) cannot establish approval.

Keep the [fallback channel](../mir/DISTRIBUTION.md#identity-and-permissions) available. Obtain owner approval before contacting Sonatype, accepting terms, spending money, performing account operations or transmitting any candidate, including validation uploads.

## Signed release procedure

`app.android.application` uses the Bmaps catalog NDK for final APK stripping, matching PROJ and libtiff. Mir’s native AAR uses the [Mir catalog](../mir/gradle/libs.versions.toml) NDK. Install both pinned versions. Keep native debug information outside the distributed APK. Stripping preserves the embedded PROJ database.

When packaging a release, inspect the build output for `Unable to strip` warnings and check `lib/*/*.so` for `.debug_*` sections. A universal Android package needs one `libmir.so` for each of `arm64-v8a`, `armeabi-v7a`, `x86` and `x86_64`. Mir owns the raster JNI class `bes.max.mir.graphics.MirBgfxAndroidNative`. Its `start`, `resize`, `upload`, `frame` and `stop` names use the `Java_bes_max_mir_graphics_MirBgfxAndroidNative_` prefix. The optional Direct binding uses `MirDirectAndroidNative` and `libmir_direct.so`. The [debug APK check](9_MAP_ENGINE.md#mir-renderer) also looks for cluster JNI names when the cluster index is present. Verify the actual optimized release separately.

The same convention plugin enables R8 code optimization and resource shrinking only for release, using `proguard-android-optimize.txt` and `androidApp/proguard-rules.pro`, following [Android's optimization guidance](https://developer.android.com/topic/performance/app-optimization/enable-app-optimization). JNI entry points retain their native modules' consumer rules. The pinned WorkManager dependency supplies worker-name/constructor rules, Room supplies database rules, and Kotlin Serialization supplies serializer rules. Application rules retain source and line information for stack-trace recovery. Archive `androidApp/build/outputs/mapping/release/mapping.txt` with each release's exact APK; mappings from another build cannot reliably decode its stack traces.

The [Android host](../androidApp/build.gradle.kts) currently signs release builds with the debug configuration. Configure production signing before distribution. Keep the signing key and passwords outside version control.

Signing requires the owner's existing GPG or SSH signing key and its corresponding Git/GitHub setup. This change creates no keys, changes no signing configuration, and signs no commits or releases. Once the owner has configured signing, use signed commits (`git commit -S`) and annotated signed release tags (`git tag -s <version> -m <message>`). Verify signatures with `git verify-commit <commit>` and `git verify-tag <version>`.

For each release, retain the tagged source archive, application artifacts, full commit ID, and SHA-256 checksums of those artifacts. Sign the checksum manifest using the owner's configured signing tool and publish the verification information alongside the release. A checksum alone proves neither authorship nor publication date. Tagging a release does not by itself sign APK/IPA files or a checksum manifest. Do not publish a release until its contents and licensing notices have been reviewed.

## Distribution requirements

Maintain the third-party dependency notice inventory alongside the shipped artifacts. [Release infrastructure](5_IMPLEMENTATION_PLAN.md#release-infrastructure) tracks open distribution work.

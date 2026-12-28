# Continuous integration

[Bmaps CI](../.github/workflows/ci.yml) runs on standard GitHub-hosted runners. The workflow tests changes to `main` and reports a single aggregate status named **CI Passed**.

## Triggers

| Event | Documentation only | Other changes |
| --- | --- | --- |
| Open, update, reopen or convert to a draft PR targeting `main` | Quality | Quality, host and native |
| Open, update, reopen or mark a PR ready for review targeting `main` | Quality | All six jobs |
| Run workflow manually from Actions | All six jobs | All six jobs |
| Push without a PR | None | None |

[Classify changes](../scripts/ci/scope.py) compares the proposed merge to its first parent, including both paths of a rename. The shorter run covers Markdown under `docs/`, listed project and Mir guides, and showcase images and videos under `docs/media/mir/`. A single unlisted path, including a packaged notice, test fixture or workflow file, keeps the normal checks. An empty diff also keeps them.

A new run cancels older work for the same PR. Manual runs use a separate group per ref. A merge to `main` does not repeat the PR run.

## Test jobs

Quality starts alongside classification. The other five jobs wait for classification and can then run independently. A failed host test leaves device jobs running. All Gradle jobs use JDK 21, the repository wrapper and Gradle caching. The iOS job also caches Kotlin/Native dependencies.

The [Enhanced Caching provider](https://github.com/gradle/actions/blob/v6.5.0/docs/setup-gradle.md#enhanced-caching) separates Gradle User Home entries by job and deduplicates shared content. It uses a [proprietary CI component](https://github.com/gradle/actions/blob/v6.5.0/DISTRIBUTION.md) that is free for public repositories. Fork PRs have read-only Gradle cache access. GitHub scopes PR writes to the merge ref. To warm caches for other PRs, run the existing full workflow manually on trusted `main` after dependency changes. No credentials or signing inputs belong in these caches.

For a cold and warm comparison, run the full workflow twice on the same revision. Compare successful job durations separately from queue time and check the Gradle setup and post steps for cache hits and save conflicts. The distribution summary times the producer, independent consumer and both Bmaps Gradle builds separately. Each run still exports fresh source trees and uses a new local Maven repository.

| Job | Environment | Coverage |
| --- | --- | --- |
| Quality | Ubuntu 24.04 | Python tests, [documentation checks](../CONTRIBUTING.md#documentation-maintenance), source notices and whitespace in the proposed merge |
| Host | Ubuntu 24.04 | `testAndroidHostTest testDebugUnitTest` across modules, including Robolectric with the catalog-matched JVM SQLite native library, then [Android profile switching](../scripts/ci/android_profiles.sh) |
| Native | Ubuntu 24.04 | [DEM fixtures](17_ELEVATION_READER.md#reader-tests-and-measurements) and sparse 512 MiB BigTIFF with Clang in Debug and with AddressSanitizer and UndefinedBehaviorSanitizer |
| Android | Ubuntu 24.04 with KVM | API 35 Google APIs x86_64 emulator, app instrumentation and KMP storage tests |
| iOS | macOS 26 ARM64 | `iosSimulatorArm64Test` across modules, including common tests and native Keychain, DEM, SQLite and repository scenarios |
| Distribution | macOS 26 ARM64 | [Mir isolation and consumption](../scripts/ci/mir_distribution.sh) on full runs |

On pull requests Quality runs the [Kotlin change checks](../CONTRIBUTING.md#kotlin-change-checks) against the first parent of the merge commit. The step reuses the compiler classpath prepared for KDoc. Manual runs exercise the checker tests without assuming a PR base.

Quality checks preview coordinates in both builds and the standalone example. Metadata, notice and deployment tests use no signing keys. The [signed rehearsal](../mir/DISTRIBUTION.md#local-rehearsal) runs separately.

The [distribution job](../scripts/ci/mir_distribution.sh) exports Mir and Bmaps separately from the same commit. It uses the project wrapper and pinned graphics archives. Each phase tests a different [resolution mode](9_MAP_ENGINE.md#bmaps-with-maven-artifacts).

| Phase | Required result |
| --- | --- |
| Local snapshot | Verify [ABI baselines](../mir/GUIDE.md#api-stability), [Android exports](../mir/DISTRIBUTION.md#android-symbol-boundary) and Apple variants in a temporary Maven repository. Remove the Mir checkout before running the standalone JVM client, checking Android and linking both Apple clients. Bmaps must build an ARM64 APK and link its simulator framework. |
| Published default | Check Android and Apple graphs. Clean the app module and require exactly one fresh debug APK across both output locations. Compare its ARM64 library with the resolved AAR byte for byte. Verify notices in the APK and the unsigned Xcode simulator app. |
| Empty local candidate | With Central cached, staging device notices must fail specifically because the local iOS ARM64 module is missing. |

Quality uses JDK 21 and Maven to resolve the Kotlin compiler runtime pinned by the Mir catalog. The Maven repository cache key includes the Mir catalog and [resolver](../scripts/ci/kdoc_maven.py). Transient transfer failures, including HTTP 429, allow two retries after 15 and 30 seconds. A failed resolution or empty classpath fails the job. Quality exports `MIR_KDOC_CLASSPATH` for the KDoc checker tests so they can run without a local Kotlin/Native installation.

The [CI preparation helper](../scripts/ci/prepare_mir.py) reads the [Bmaps](../gradle/libs.versions.toml) and [Mir](../mir/gradle/libs.versions.toml) catalogs. The Gradle jobs install the distinct Android platforms, NDKs and CMake versions, check CMake and Ninja, and add the Android SDK’s Mir-pinned CMake directory to `PATH` for later steps.

Host tests and Android instrumentation use the published default. The Android profile builds in the host job and the iOS simulator tests explicitly select the composite. Host, iOS and distribution jobs download missing source archives at the revisions in the [bgfx lock](../mir/deps/bgfx.lock.json). The helper checks SHA-256 before publishing each download. Mir’s [offline verifier](../mir/verification/prepare_bgfx.py) checks all archives, revision agreement and notices before making the source tree available. Renderer builds without a host shader compiler use the [pinned shader variants](../mir/native/shaders/prebuilt) after CMake checks the inputs and binaries. CI does not build `shaderc`.

Android instrumentation uses the installed SDK tools. The emulator API is independent of the compile SDK. The [UI test convention](../build-logic/src/main/kotlin/app.android.ui-test.gradle.kts) selects Espresso from the version catalog because the older Compose test dependency calls a missing input API on Android 16. The debug app and its test APK resolve matching Error Prone annotations. The raster test samples the map bounds in a composited display screenshot so that the scan includes Mir’s separate Android surface. The [connected test script](../scripts/ci/android.sh) runs `:androidApp:connectedDebugAndroidTest` and `connectedAndroidDeviceTest` for `:core:storage`, `:domain:activity` and `:domain:map-builder`. Include new modules with device tests in that script. The activity job covers the reopen scenario associated with [BM-01](KNOWN_ISSUES.md#bm-01).

Before booting a simulator, the iOS job runs the [Mir configuration check](../scripts/check_mir_lab.gradle) in composite mode with Lab disabled and enabled. It checks Android and iOS debug and release tasks, the map engine’s Mir dependency, viewer source sets and conditional lab resources. These configuration checks do not build release artifacts or measure frame delivery.

The iOS job boots an available iPhone and passes its UDID to the Keychain test convention through `bmaps.test.iosDevice`. Gradle uses one worker and the selected CMake through `bmaps.cmake` for PROJ and libtiff. The simulator tests cover KMP test binaries. The Xcode application and physical-device behavior are separate concerns.

### Android gesture replay

[GestureReplayTest](../androidApp/src/androidTest/kotlin/bes/max/bmaps/GestureReplayTest.kt) runs with the other Android app tests. It opens the offline fixture directly in debug mode. The pointer travels 233 pixels left and 155 down in 23 steps of 20 ms. Release follows the last move by 1 ms or 601 ms. Compose advances four seconds on its test clock. The test samples a central 256 × 256 display crop including the native surface. It requires fixture water, a changed image after motion and four matching captures at least 200 ms apart. This checks settled pixels. It does not measure native frame pacing, intermediate camera positions or input latency.

For a local comparison, use a dedicated unlocked ARM64 emulator at 720 × 1280 and 320 dpi with English UI. Build `:androidApp:assembleDebug :androidApp:assembleDebugAndroidTest` with `-Pandroid.injected.build.abi=arm64-v8a` for each [Mir profile](9_MAP_ENGINE.md#bmaps-with-maven-artifacts). Copy `androidApp-debug.apk` and `androidApp-debug-androidTest.apk` to a separate directory per profile before switching builds.

```sh
python3 -B scripts/ci/gesture_replay.py "$serial" "$compositeDir" "$mavenDir" --reset-app
```

The [comparison helper](../scripts/ci/gesture_replay.py) replaces the installed debug APKs. **The optional `--reset-app` deletes all Bmaps data on that emulator before each run.** Use it only on a disposable test instance. The helper runs both cases twice per profile, rejects different starting pixels and requires one repeatable final digest per case across both profiles. The two endings must differ. The profile comparison is a separate local check.

## Results and rollout

Open **Actions → Bmaps CI** or the PR checks to inspect the job summaries. The [JUnit reader](../scripts/ci/results.py) counts passed, failed and skipped cases for jobs that collect test reports. A report with no executed cases fails. The aggregate requires a valid classification and a successful Quality job. It accepts skipped jobs only as listed in [Triggers](#triggers). Failures and cancellations always block success.

Failure artifacts expire after five days. They include available HTML and XML reports, a bounded iOS simulator error log or the native test log. Android connected test failures preserve an emulator screenshot, recent Logcat output, the separate crash buffer, process events and Bmaps exit reasons. A setup failure can occur before diagnostics exist. Use synthetic data and offline fixtures. Keep provider credentials, signing material and personal recordings out of CI.

The workflow uses `pull_request`, read-only repository access, checkout without persisted credentials and actions pinned by commit SHA. It needs no deployment secrets. The [local verification policy](../AGENTS.md#verification-policy) still applies outside GitHub Actions.

CI reports failures immediately, including [known failures](KNOWN_ISSUES.md). Requiring **CI Passed** for merging is a separate repository setting. Enable it after the jobs are stable. Nightly matrices, signing and publication are outside this workflow.

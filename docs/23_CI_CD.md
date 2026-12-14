# Continuous integration

[Bmaps CI](../.github/workflows/ci.yml) runs on standard GitHub-hosted runners. The workflow tests changes to `main` and reports a single aggregate status named **CI Passed**.

## Triggers

| Event | Checks |
| --- | --- |
| Open, push to, or reopen a draft PR targeting `main` | Quality, host and native |
| Open, push to, or reopen a regular PR targeting `main` | All five jobs |
| Mark a draft ready for review | All five jobs |
| Convert a PR to draft | Quality, host and native |
| Run workflow manually from Actions | All five jobs on the selected ref |
| Push without a PR | None |

A new run cancels older work for the same PR. Manual runs use a separate group per ref. Documentation changes follow the same rules as code changes. A merge to `main` does not repeat the PR run.

## Test jobs

The five jobs can run independently. A failed host test leaves device jobs running. All Gradle jobs use JDK 21, the repository wrapper and Gradle caching. The iOS job also caches Kotlin/Native dependencies.

| Job | Environment | Coverage |
| --- | --- | --- |
| Quality | Ubuntu 24.04 | Python tests, [documentation checks](../CONTRIBUTING.md#documentation-maintenance), source notices and whitespace in the proposed merge |
| Host | Ubuntu 24.04 | `testAndroidHostTest testDebugUnitTest` across modules, including Robolectric with the catalog-matched JVM SQLite native library |
| Native | Ubuntu 24.04 | [DEM fixtures](17_ELEVATION_READER.md#reader-tests-and-measurements) and sparse 512 MiB BigTIFF with Clang in Debug and with AddressSanitizer and UndefinedBehaviorSanitizer |
| Android | Ubuntu 24.04 with KVM | API 35 Google APIs x86_64 emulator, app instrumentation and KMP storage tests |
| iOS | macOS 26 ARM64 | `iosSimulatorArm64Test` across modules, including common tests and native Keychain, DEM, SQLite and repository scenarios |

Android compilation uses the SDK, NDK and CMake versions in the [catalog](../gradle/libs.versions.toml). The emulator API is independent of the compile SDK. The [connected test script](../scripts/ci/android.sh) runs `:androidApp:connectedDebugAndroidTest` and `connectedAndroidDeviceTest` for `:core:storage`, `:domain:activity` and `:domain:map-builder`. Include new modules with device tests in that script. The activity job covers the reopen scenario associated with [BM-01](KNOWN_ISSUES.md#bm-01).

The iOS job boots an available iPhone and passes its UDID to the Keychain test convention through `bmaps.test.iosDevice`. Gradle uses one worker and the runner's CMake through `bmaps.cmake` for PROJ and libtiff. The simulator tests cover KMP test binaries. The Xcode application and physical-device behavior are separate concerns.

## Results and rollout

Open **Actions → Bmaps CI** or the PR checks to inspect the job summaries. The [JUnit reader](../scripts/ci/results.py) counts passed, failed and skipped cases separately for each Gradle job. A job with no executed cases fails. The aggregate requires every applicable job to succeed. Only the two device jobs may be skipped on drafts.

Failure artifacts expire after five days. They include available HTML and XML reports, Android Logcat and an emulator screenshot on connected test failure, a bounded iOS simulator error log, or the native test log. A setup failure can occur before diagnostics exist. Use synthetic data and offline fixtures. Keep provider credentials, signing material and personal recordings out of CI.

The workflow uses `pull_request`, read-only repository access, checkout without persisted credentials and actions pinned by commit SHA. It needs no deployment secrets. The [local verification policy](../AGENTS.md#verification-policy) still applies outside GitHub Actions.

CI reports failures immediately, including [known failures](KNOWN_ISSUES.md). Requiring **CI Passed** for merging is a separate repository setting. Enable it after the jobs are stable. Nightly matrices, signing and publication are outside this workflow.

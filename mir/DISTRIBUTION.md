# Mir distribution

## Release boundary

Build from the independent Mir root. A published dependency never needs Bmaps, a Gradle include, the producer catalog, a provider login, a shader compiler or a CMake invocation. Source contributors use the [build instructions](README.md#standalone-host-check). Applications own the final framework and app bundle.

| Entry | Gradle resolution | Intended use |
| --- | --- | --- |
| mir-core | Root metadata selects JVM, Android, iosArm64 or iosSimulatorArm64. Core exposes coroutines. | Kotlin scenes, geometry and picking without Compose. |
| mir-compose | The matching target selects the same version of core and Compose Foundation. | Canvas and mobile presentation. Provide a Compose runtime for the target. |
| mir-android-native | Android core brings this AAR at runtime. | One bgfx runtime with four Android ABIs. Do not add a second copy manually. |
| Apple interop | Core target metadata selects the matching classified KLIB and its embedded native archives. | Link into the consuming application on Apple Silicon. |

Retain Gradle Module Metadata. Check each variant’s logical file name and repository URL separately. Kotlin and Android can generate different names for the same artifact. A POM-only mirror loses variant selection. Ship mobile variants together from one committed revision on macOS. Keep fixture support, portable-only builds, samples and Direct out of release coordinates. Preserve the existing snapshot group for local engineering. Never substitute snapshots into a release check.

The preview targets JDK 21, Gradle 9.3.1, Kotlin 2.4.10, Compose Multiplatform 1.12.0 and AGP 9.1.0. Android uses compile SDK 37, minimum API 29, Java 11 bytecode and NDK 28.2.13676358. Apple targets iOS 16 ARM64 device and simulator. JVM supports the Kotlin plane. Desktop native deployment and GPU presentation remain outside the preview. Host JNI is a separate development control. Test each supported toolchain before widening the range.

Keep cartographic algorithms behind the plane API. The present native target shares code and GPU resources. The pre-change arm64 Android library measured 3,234,352 bytes uncompressed including cartography. There is no isolated cartography size measurement. A second runtime would complicate ownership. Require a measured benefit before a module split. Bmaps owns transport, package semantics, provider styles and app interaction. Mir owns projection, admission, frame geometry and GPU resources. Migrate one queue at a time after comparative replay.

For alpha01, the standalone Android preview ran on ARM64 API 29 and 35. Bmaps also ran [instrumentation on x86_64 API 35](https://github.com/besmax/Bmaps/actions/runs/51603938519). Both 32-bit ABIs have packaging checks only. Apple checks covered an iOS 26.0 ARM64 simulator and device linking. The iOS 16 deployment target, physical device execution and signed device archives still need runtime or release verification.

## Identity and permissions

The first Maven Central release is `io.github.besmax.mir` at `0.1.0-alpha01`. Kotlin imports remain under `bes.max.mir`. The owner confirmed control of the GitHub name besmax and redistribution rights for original code under PolyForm Noncommercial 1.0.0. The [parent namespace](https://central.sonatype.org/publish/requirements/coordinates/) covers this group. Check third-party terms and Central eligibility separately. Use anonymous Maven Central resolution. If a future release needs a fallback, obtain owner approval for a single owner-controlled anonymous HTTPS Maven endpoint restricted to this group. Never reuse a released version or publish competing copies.

## Interface decisions

Keep existing scene and Canvas entry points for ordered layers and picking. Use a camera and the actual native pixel dimensions for a managed surface. Start a fresh generation for each window. Report accepted viewport snapshots and typed failures without exposing a borrowed frame. Acquiring a native lease and opening a stream are distinct operations. Stop graphics synchronously on surface destruction and drain readers on the confined owner. A custom presenter retains responsibility for its own limits. Low-level bindings and packed protocols are implementation interfaces.

The pre-change ABI dumps and comparison workloads are anchored at Bmaps revision `76fd48b9`. Opus High and Neon High reviewed the architecture and API proposal in order. Both raised disposal and error propagation concerns. A synchronous GPU stop must precede asynchronous reader cleanup. The probe at that revision confirmed tile planning needs JNI even without a GPU presenter. The Kotlin-only entry point remains the scene.

## Compatibility

Treat the 0.x camera, scene and ordered layer operations as the compatibility baseline. Preserve source and binary compatibility in patch releases, including overload resolution, default values and observable ordering. Deprecate a replaced operation with migration guidance for at least one minor line before removing it. Introduce breaking changes only at a new minor version during 0.x. Experimental streaming, composition and backend APIs may evolve at minor boundaries. Raw native bindings and diagnostics are outside the application contract. Keep C++ headers source-only.

Run the [ABI checks](GUIDE.md#api-stability) and compare the previous source and compiled consumers. Review data-class constructors, sealed cases, inline code and rendering semantics separately. Increment the JNI protocol high word for incompatible packed changes and the low word for C ABI changes. Verify missing, older and matching libraries. Apple builds check the C header against the linked version. Kotlin and native modules must always resolve to the same release. To roll back, restore the matching client revision and all Mir pins together, then rebuild and rerun the consumer checks. A client compiled against a newer API can fail at runtime if only the library is downgraded.

## Redistributing binaries

Read [LICENSE](LICENSE), [NOTICE](NOTICE) and [commercial permissions](COMMERCIAL-LICENSE.md) before use. Preserve the required notices and deliver the terms to recipients. For Android include the native AAR assets under `mir-android-native` and `mir/third-party/bgfx` in the app notices screen. Include [android-runtime.txt](verification/third-party/android-runtime.txt) for the static C++ runtime, compiler support and startup code. For an Apple app extract the corresponding `default/resources` trees from the classified core KLIB and copy them into the final app resources. Static linking alone cannot deliver text. JVM and source JARs carry module-specific documents in `META-INF`.

Match the packaged [graphics lock](deps/bgfx.lock.json) to [third-party notices](sample-assets/third-party/bgfx). The native sources JAR omits the test tree and its raster fixtures. Use the full source checkout for tests or probe builds. The native libraries include Mir, bgfx, bx, bimg and compiled shaders. Check the linked objects, bundled codecs and toolchain runtimes for every release. The rehearsal verifies copied texts, archive membership and input identities. It cannot grant permissions or settle Central eligibility.

Each Javadoc JAR includes the offline reference and its [upstream notices](verification/third-party/dokka/NOTICE.txt) in `META-INF/mir/third-party/dokka/NOTICE.txt`. Retain that file if redistributing the reference. The [inventory](verification/third-party/dokka/inventory.json) pins the Dokka version, notice and static resources. Review new assets and upstream terms before updating the digests. Manually compare the Dokka Base JAR with the source digest in the inventory. The verifier allows generated HTML only for the root index, navigation and the two module trees. Search data, the package list and generated source-set metadata also vary with the API.

### Android symbol boundary

The linker [version script](native/android-exports.map) hides C++ implementation symbols and static dependencies in `libmir.so`. The [mobile baseline](verification/android-exports.api) lists all supported C and JNI exports. The [ABI check](verification/android_abi.py) compares the four packaged libraries with this list using the pinned NDK under `ANDROID_HOME` or `ANDROID_SDK_ROOT`. Review new entries explicitly. Updating Kotlin descriptors does not approve native exports. Keep allocations, exceptions and C++ types inside their owning library.

## Local rehearsal

Use macOS, Python 3.11+, GnuPG, the toolchain above and a populated offline dependency cache. From a clean checkout with pinned graphics inputs, run the following with a new absolute scratch directory. The script exports the committed producer, generates Dokka and binaries, checks ABI, adds notices, validates all eleven modules and signs them with a disposable key. Gradle project identity remains `bes.max.mir` to preserve JVM and KLIB signatures. Maven publication identity is independent.

```sh
bash mir/verification/prepare_candidate.sh "$out"
python3 -B "$out/mir/verification/rehearsal.py" "$out/deployment" validate "$fingerprint" "$digest" "$revision"
python3 -B "$out/mir/verification/rehearsal.py" "$out/deployment" promote "$fingerprint" "$digest" "$revision"
```

For two clean exports of one revision with the same toolchain, run `python3 -B verification/rebuild.py "$first/repo" "$second/repo"` from Mir. The rehearsal fixes the compiler clock to the commit timestamp and maps the export root out of source paths. Compare all unsigned artifacts byte for byte, including archive metadata. The checker identifies individual changed AAR and KLIB entries. It excludes checksums and disposable signatures.

Check the printed revision against the reviewed commit. Record the revision, fingerprint and manifest digest outside the deployment and supply them to both later steps. Run the scripts from the same trusted export within 24 hours. An expired test key requires a new rehearsal. The local service uses separate immutable directories for upload, validation and promotion. Resume a failed validation from the upload, or a failed promotion from the validated copy. Never replace an activated version. The final file repository is `$out/deployment/published/maven`. Every signature is for rehearsal only. No account, release key or remote endpoint is configured.

## Central release bundle

Keep signing on a trusted local machine outside Gradle and PR jobs. Use a clean export of the reviewed producer revision. Review and pin the signing tools separately if they postdate the producer. No Central token is needed to prepare the ZIP. Keep the dedicated GnuPG home, passphrase and offline recovery material outside the checkout, build caches and deployment directory.

Use two different export directories under a physical path such as `$HOME/Builds`. On macOS, Clang may use `/tmp` when CMake maps `/private/tmp`, embedding the temporary directory in native files. The release pin rejects these paths. Compare the exports with the [rebuild check](#local-rehearsal).

Run `bash mir/verification/prepare_candidate.sh "$out" --unsigned` to validate all modules and print the SHA-256 pin over the revision, coordinates and sorted file inventory. Record that pin independently. For a producer predating this option, stop its preparation script after the Android ABI check and use the first command below. Rehearse the same inputs separately. Compare the unsigned bytes before approving signing.

From the reviewed tooling checkout, use the full producer commit ID and the full uppercase fingerprint of the exact signing key. Unlock it through the local GnuPG agent. Use a new ZIP path outside the repository.

```sh
python3 -B mir/verification/central_bundle.py "$out/repo" "$revision" pin
python3 -B mir/verification/central_bundle.py "$out/repo" "$revision" sign \
    "$pin" "$signing_home" "$fingerprint" "$zip"
```

The signing step copies the validated inputs into private staging, signs only primary files, checks signatures in an isolated public keyring and reads back every ZIP entry. Keep the exact ZIP and its digest. Re-signing changes the bytes. Independently verify the public key from a supported keyserver before upload. Obtain separate approval before sending a key to any server.

Review the [Central conditions](https://github.com/besmax/Bmaps/blob/main/docs/18_LICENSING_AND_PROVENANCE.md#maven-central-decision) and remaining monthly allowance. Bind approval to the destination, version, revision and signed ZIP SHA-256. Recheck that digest immediately before a single manual-release deployment. Record its ID and inspect validation before promotion. Verify anonymous downloads against the approved archive and public key after propagation. Never retry an ambiguous upload without checking deployment state.

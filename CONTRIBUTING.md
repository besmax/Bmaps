# Contributing to Bmaps

Read [AGENTS.md](AGENTS.md), follow the [Bmaps code style](CODE_STYLE.md) and consult the documentation relevant to your change. Bmaps original code uses [PolyForm Noncommercial 1.0.0](LICENSE); commercial permissions are handled separately as described in [COMMERCIAL-LICENSE.md](COMMERCIAL-LICENSE.md).

Before a nontrivial contribution from another rightsholder is merged, agree in writing with Maksim Bespalov on permission to distribute that contribution under both the public license and separate commercial licenses. A pull request alone is not treated as copyright assignment or blanket permission to relicense. Keep the contributor's applicable copyright notices; do not attribute third-party work to the project owner.

New original source files must retain a short license/provenance header. Run `python3 scripts/license_headers.py` to check headers and packaged notices. The `--write` option adds missing headers to original Bmaps files and synchronizes packaged license documents; review the file ownership first. The checker deliberately rejects an existing foreign license or copyright header instead of replacing it.

Do not insert hidden tracking, intentional defects, or obfuscated watermark strings. Provenance is recorded through explicit notices, version control, and signed release artifacts. See [licensing and provenance](docs/18_LICENSING_AND_PROVENANCE.md).

## Verification responsibilities

Follow the authoritative [verification policy](AGENTS.md#verification-policy): the user owns local project builds and local device/emulator/simulator runs; agents run focused tests without devices, then ask before running the full suite. Compilation needed by a selected test task is allowed. Report actual results separately from authored checks and pending native acceptance. Historical handoffs do not change these responsibilities.

## Documentation maintenance

Use the [task guide](AGENTS.md#project-documentation) to find relevant sections. Update current contracts in place, keep application status in document 5 and activity status in document 22, and link to detailed contracts instead of copying update paragraphs. When a milestone closes, replace intermediate run logs with the decision, tested revision, evidence, limitations and open issues. Link to a reproducible script or a fixed Git revision for older commands and measurements. Keep release digests and unresolved failures traceable. Mark historical findings with their source revision. Put current guidance first. Every Markdown document under `docs/`, including proposals, must have an entry in the AGENTS task guide.

Run the focused documentation checks from the repository root:

```sh
python3 -B -m unittest discover -s scripts -p 'test_check_docs.py'
python3 -B scripts/check_docs.py
python3 -B scripts/license_headers.py
git diff --check
```

`check_docs.py` validates local Markdown links and heading/HTML anchors in root Markdown files and `docs/`, task-guide coverage of `docs/`, and module-registry agreement with literal `include(":module")` declarations in `settings.gradle.kts`. Module entries use standalone ``* **`:module`**`` bullets in document 3; every included project must have its conventional `build.gradle.kts` path. The Xcode-only iOS host and composite `build-logic` build are not Gradle project entries.

The checker supports inline and explicit reference links, ATX/Setext headings, repeated GitHub-style heading anchors and local relative paths, including URL-encoded paths. It skips fenced examples, inline code, HTML comments and external URLs. It does not fetch external links, resolve prose references such as "document 22", evaluate dynamic Gradle settings or verify the semantic correctness of contracts. Keep task-guide entries as actual Markdown links with section anchors where useful. If Gradle project paths become dynamic or use custom directories, update the checker and its focused regression tests with that change.

The [Bmaps CI workflow](.github/workflows/ci.yml) runs these checks, the Python suite under `scripts/` and selected Mir verification tests in its quality job. See [CI triggers and test jobs](docs/23_CI_CD.md) for the draft, ready-for-review and manual run policies.

## Kotlin change checks

From the repository root run `python3 -B scripts/check_kotlin_style.py` before committing. For the branch use `python3 -B scripts/check_kotlin_style.py --base "$(git merge-base HEAD origin/main)"`. The checker reads the working tree including untracked files. Use JDK 21 and the Kotlin/Native distribution pinned in Mir, or provide the same `MIR_KDOC_CLASSPATH` as [Quality](docs/23_CI_CD.md#test-jobs). No Gradle invocation is required.

The [Kotlin syntax checker](scripts/CheckKotlinStyle.java) scans changed production files under `src/<source set>/kotlin/` outside test source sets. It compares findings by file, rule and declaration name with the base revision, ignoring line movement. Renames receive a fresh review. Fix new syntax errors, non-private top-level types outside their named file, class member order, exposed directly constructed or explicitly typed mutable state flows and repository imports in UI packages. Keep related sealed variants nested.

Review new mutable owner and size signals against the [ownership rules](docs/4_STATE_AND_UI.md#ownership-review). The checker flags member and primary constructor `var` properties in ViewModels. When the declared package contains a `presentation` segment it also flags these properties in other types and top-level `var` declarations. Interface properties, abstract declarations and expect properties are excluded from this signal. Review custom setters even if they delegate the write. Record the rationale in the change description. This is a syntax check. It cannot infer aliases, indirect dependencies, initialization safety, thread safety or intent. Check these in review, including existing fields reused for new work.

Run the focused tests when changing the Kotlin checker rules.

```sh
python3 -B -m unittest discover -s scripts -p 'test_kotlin_style.py'
python3 -B -m unittest discover -s scripts -p 'test_presentation_ownership.py'
```

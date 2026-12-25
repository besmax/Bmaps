# Engineering standards audit

## Baseline

Reviewed `bde2a2e0` before the pilot. Of 93 tracked Kotlin files in `feature/*/src/commonMain`, 22 end in `ViewModel.kt`. Four exceed 300 lines. The counts below include file headers and count lines beginning with four spaces and `private var `. These are review signals. A count alone cannot establish unsafe ownership.

| File | Lines | Mutable fields | What to investigate |
| --- | ---: | ---: | --- |
| TrackViewModel | 736 | 15 | Two fields below line 630. Check which route owns selection and late pick results before separating picking. |
| AnnotationEditorViewModel | 866 | 14 | Import, cluster expansion and editing have different cancellation and cleanup boundaries. |
| ViewerViewModel | 560 | 14 | Motion jobs between functions. Preserve property initialization order and renderer lifetime. |
| PreferencesViewModel | 123 | 2 | The latest persisted values are needed for rollback. The UI also decides when controls are available. |

The initial sweep found no direct single-line repository imports ending in `Repository` in feature UI packages. That cannot detect indirect dependencies or decisions hidden in composables. In `SettingsScreen` the screen passes the ViewModel to lower-level controls and repeats the ready predicate. In `LibraryScreen` filtering active transfers ties UI to download states. The latter overlaps PR #17 and is outside this pilot.

## Adoption

Use the [coding conventions](../../CODE_STYLE.md) for decisions and [verification instructions](../../CONTRIBUTING.md#documentation-maintenance) for checks. Measure adoption against the PR base. Avoid unrelated rewrites to satisfy historical findings.

Start with settings. Require existing persistence and cancellation tests, including exit during a write. Exercise a repository change during a failed write. Keep confirmed values distinct from optimistic values and verify independent rollback. Measure local checks with no Kotlin changes and with the pilot changes. Then address another isolated responsibility. Defer route, renderer and editor lifetime changes to separate tested changes with explicit ownership reviews.

## Settings pilot

At `5b244575`, the settings entry point alone resolves the ViewModel. The map controls receive an immutable projection, and a single presentation rule governs command acceptance and button availability. Keep both private fields in the ViewModel. The loading job owns cancellation of observation and is scoped to the ViewModel. The observation collector alone writes the last persisted snapshot. Only failed writes read it for rollback. Neither field is an independent editable selection.

The new delayed-write test passed before and after the refactor. The two availability tests first failed to compile against missing predicates. All 11 shell host tests then passed with `./gradlew --offline --max-workers=3 :feature:shell:testAndroidHostTest`. Static review identified an overly broad map input and missed constructor and file-level flow properties in the checker. A new checker test reproduced the latter, then all five checker tests passed. No device performance or iOS result is inferred.

On this Mac with JDK 21, five fresh Python processes per case ran `python3 -B scripts/check_kotlin_style.py --base REV` in a clean checkout at the pilot commit. Median elapsed time was 82 ms for REV equal to HEAD and 751 ms for HEAD^ (six production files). Includes Git, parser startup and source compilation when needed. These are local samples, not CI budgets.

Production size grew by 149 lines across six files, including file headers and formatting. No mutable field was added. Keep small private helpers with their callers. Use separate files for independently named contracts. Judge future changes by whether testing and reasoning about transitions becomes easier.

## First follow-up

The shell navigation pilot narrows an observed data model to the only value consumed by the shell. A new host test first failed when changing clustering invalidated the shell snapshot. After the change, all 12 shell host tests passed. `./gradlew --offline --max-workers=3 :feature:shell:testAndroidHostTest :shared:testAndroidHostTest` also compiled the Android consumer. The shared module had no host test sources. The previous navigation import is a source alias. Recompile consumers after moving the enum.

## Route selection follow-up

The [route start picker](../22_TRACK_MODE_AND_TELEMETRY.md#810-map-preparation-and-tracking-ui) now owns scan cancellation. TrackViewModel no longer keeps a second start position or a picking job. See [track test coverage](../22_TRACK_MODE_AND_TELEMETRY.md#9-current-state-and-evidence).

For subsequent work select one responsibility at a time from the baseline. Keep renderer shutdown and editor import work separate. Do not equate passing change checks with clearing the historical backlog.

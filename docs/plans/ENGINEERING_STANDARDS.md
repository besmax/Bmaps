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

## Refactoring checkpoints

Keep each change independently testable. Sol High handles the checker and bounded test work. Astra XHigh owns state transitions and resolves review disagreements. Astra High checks session lifetimes and integration. Run focused tests at each step. For critical changes review the relevant code with Opus High, verify findings and retest fixes before independent Neon High review. Allow one further focused review only for substantial risks introduced by the last fixes. Record unresolved product choices before changing behavior.

| Step | Exit condition | Review |
| --- | --- | --- |
| R1 | Integrate the library refresh fix and characterize shell, library, viewer and map-engine host tests | Compare with main |
| R2 | Flag new mutable fields in presentation helpers without repeating baseline findings | Checker tests and Opus |
| R3 | Give route preparation and correction one transition owner and reject stale selections | Track tests and sequential review |
| R4 | Separate editor validation from background read failures and check late export | Annotation tests and sequential review |
| R5 | Validate map edit cancellation and layer refresh against current session data | Viewer tests and sequential review |
| R6 | Close confirmed gaps and rerun affected modules | Review changes since R3–R5 |
| R7 | Check integration, host and mobile regression evidence and outstanding risks before PR | Final Opus then Neon |

### Local verification against main at `910efb61`

R1–R6 through `dedf39ab` cover the checker, Track, annotations and Viewer. Regression tests shipped with their fixes. The three ViewModels now have 267, 252 and 140 lines respectively and no direct private mutable properties. The checker still flags 41 mutable properties in their collaborators for review. Track owns the active recording, route drafts and cancellable work separately. The editor scopes pending operations and queries to their document. Viewer separates camera requests, open package lifetime, saving and renderer resources.

R7 local regression passed with published Mir. Host and iOS simulator reports contain 830 and 856 tests respectively, with no failures or skips. Android ARM64 instrumentation passed 160 tests on API 36, including both gesture replays and raster rendering. CI uses API 35. The 160 Python tests, documentation, notices, Kotlin checks and native DEM checks including sanitizers passed. No physical device acceptance or remote CI result is implied.

Opus High reviewed integration before Neon High. Tests reproduced the submission races reported by Neon. A focused Opus review confirmed the fixes. The remaining [map copy limitation](../22_TRACK_MODE_AND_TELEMETRY.md#810-map-preparation-and-tracking-ui) affects unassigned routes during an interrupted import. Map objects only offers routes already owned by the map. No automatic deletion is planned.

### Catalog and map save dialog

The follow-up rebased onto `9d34d034` covers [library queries and download rows](../13_LIBRARY_AND_OFFLINE_VIEWER.md) and [map settings and capacity checks](../12_DOWNLOAD_PIPELINE.md#background-size-estimates). Opus High and Neon High reviewed each area sequentially. A focused Opus pass checked pagination retry and storage errors. The final change moves cancellation of an outstanding capacity read to the submission check, after credential validation.

Local regression through `21c49c49` passed 848 host and 874 iOS simulator tests without skips, plus all five application instrumentation tests on Android API 36. A prior iOS run timed out during a machine pause. Two gesture checks initially timed out with Android System UI blocking the screen. Both passed on the same APK after dismissing the system dialog and again on the final APK. The separate Android storage, activity and map builder device suites were not rerun for this change.

### Area selection and online sources

[Selection and source menus](../4_STATE_AND_UI.md#6-resources-and-map-selection) were checked together through `0e617b37`. A test reproduced the blocked retry after provider cancellation reported by Opus High. Neon High reviewed the fixes and identified a pre-existing loss of initial zoom on a repeated location request. A focused Opus review confirmed the [location fix](../20_CURRENT_LOCATION.md).

Local regression passed 857 host and 883 iOS simulator tests without skips and all five application instrumentation tests on Android API 36.1. In a manual emulator check, switching to ArcGIS, selecting an area, adding OSM and dismissing settings preserved the selection rectangle. No download was submitted.

### Package cancellation

The [transfer](../19_PACKAGE_TRANSFER.md) and [verification](../13_LIBRARY_AND_OFFLINE_VIEWER.md) tests reproduced duplicate document disposal, a stuck busy state and late verification updates. Sequential Opus High and Neon High reviews led to additional checks for partial export cleanup and cancellation during import. All 17 library host tests and 15 library iOS simulator tests passed, including five new scenarios on both targets.

### Map objects

[Map object sessions](../15_ANNOTATIONS_AND_GEOJSON.md#unified-object-import-and-map-owned-routes) separate catalog reads, route actions and imports. Opus High and Neon High reviewed the changes sequentially. A focused Opus review covered partial imports. Tests reproduced the deferred retry and catalog refresh gaps found during final review. All 218 Viewer host tests and 218 Viewer iOS simulator tests passed, including 15 new scenarios.

### Activity review and map position

Sequential Opus High and Neon High reviews covered [recording review](../22_TRACK_MODE_AND_TELEMETRY.md#811-activity-browsing-review-and-sharing) and [map position](../17_ELEVATION_READER.md) lifetimes. Tests cover late selections, queued shares after deletion and rapid camera changes during package cleanup. Five additional tests cover the presentation model used by the coordinate overlay and manual entry dialog.

Combined local regression for map objects, recording review and map position passed on top of `ee4b43a7`. Reports contain 893 host tests, 922 iOS simulator tests and 160 Android ARM64 emulator tests on API 36 with no skips. All 160 Python tests and both native DEM configurations passed, including the 512 MiB fixture and sanitizer checks.

### Activity history and track colors

Opus High followed by Neon High reviewed [history requests and track colors](../22_TRACK_MODE_AND_TELEMETRY.md#811-activity-browsing-review-and-sharing) separately. New tests reproduced stale errors, incorrect page retries, skipped refresh on resume and measurement offsets for a subset of fixes. Local regression on top of `79669ffd` passed 910 host, 939 iOS simulator and 160 Android ARM64 emulator tests on API 36 without skips.

## Closing review (R8–R13)

R8 examined `31dc8d23` across the four feature modules. The baseline host suites passed. In common UI sources, 37 explicit ViewModel parameter declarations included two shell entry points, three parameters of a viewer lifecycle coordinator, 31 viewer display parameters and one constructor notice parameter. The scan counts declarations, not unique types. The 22 ViewModel files contained 22 direct private mutable fields. Across feature common sources the same four-space `private var` scan found 83 fields, including working buffers and cancellation handles.

| Priority | Evidence and scope | Checkpoint |
|---|---|---|
| High | Viewer children receive editor and map owners. Renderer identity, photo target validation and event collection must survive callback extraction. | R9. Test tap precedence and control eligibility, preserve effect keys and live checks. |
| High | Camera rejection handling uses the sign of a shared request counter. File sharing sets busy before a cancellable launch. Progress observation and cancellation errors may outlive their package. | R11. Reproduce late results and queued cancellation before changing ownership. |
| Medium | Constructor location notices choose permission and retry actions inside Compose. | R10. Check all statuses and inspect library and shell boundaries. |
| Integration | Recheck the combined changes and compare rule coverage with the baseline. | R12. Sequential Opus High and Neon High reviews and local regression. R13. Assess rules without changing global defaults. |

Opus High and Neon High independently reviewed selected sources in sequence. Both public open methods already guard repeated package IDs. The relief dialog clears its own ViewModel store on disposal. A second package handle for sampling is intentional and closed by its consumer. These checks rule out the proposed blanket guards and ownership changes.

### Integration (R9–R12)

Viewer display components receive actions from the screen. Presentation resolves [tap priority and camera feedback](../4_STATE_AND_UI.md) and [location actions](../20_CURRENT_LOCATION.md). New tests reproduced a lost callout lookup after reselection, stuck export progress after cancellation, unrelated camera rejection feedback and late relief errors.

Opus High reviewed the combined changes. A failing storage test confirmed that oversized GeoJSON opened the store. After the fix, Neon High reviewed the updated diff. A second test reproduced stale cancellation feedback on reopening layers. The fix preserves the live subscription and avoids retry on dismissal. Completed exports remain under the shared cache policy, including when cancellation occurs after the file is committed.

Local regression at `6da83083` passed 923 host, 952 iOS ARM64 simulator and 160 Android API 36 ARM64 emulator tests with no skips. Thirteen common tests were added. Existing tests were unchanged. The integration checks also passed 160 script tests, 14 viewer Python tests and the native DEM checks with sanitizers and a 512 MiB fixture.

### What the rules caught (R13)

Between `31dc8d23` and `6da83083`, explicit ViewModel parameters in feature common UI fell from 37 to 5. Two remain at shell entry points and three coordinate viewer effects. This scan excludes extension receivers, local lookups and captured references. Both revisions declare 24 ViewModel classes. Feature common Kotlin files grew from 188 to 206 as responsibilities moved out. ViewerScreen grew from 497 to 560 lines and still wires broad state. Prefer narrowing one child's inputs when that area changes.

The private mutable field count stayed at 83. The checker caught misplaced declarations and prompted review of four fields. The relief observer belongs to one package and job, the loaded guard to one dialog store, and the request sequence and pending center session to one camera owner. A newer request invalidates pending feedback. Only targeted tests exposed the cancellation and identity bugs.

Keep declaration checks on changed files. Review each new mutable field for lifetime and late results, and prioritize independent review for changes in ownership. A field quota would miss the demonstrated fixes. These observations cover one codebase and do not establish that stricter global rules would improve results.

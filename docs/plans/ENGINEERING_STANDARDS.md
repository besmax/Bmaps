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

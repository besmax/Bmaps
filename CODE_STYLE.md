# Bmaps code style

## 1. Packages and files

Group code by capability within its owning module. In features, group by role inside each capability, as in `viewer.activity.ui` and `viewer.activity.presentation`. Follow the [module registry](docs/3_MODULES.md#feature-package-organization) for package names and ownership.

Give each independent Kotlin type its own file named for the type. This includes ViewModels, states, events, actions, enums and implementations. Keep sealed variants nested. Small private helpers and private composables may stay with their sole caller.

Order class members as properties, initializer blocks and secondary constructors, overrides, public, internal, protected and private functions, nested types and finally the companion. Keep related read-only views beside their backing fields. Kotlin executes property initializers and init blocks in source order. Preserve behavior when moving them.

Review a class beyond 300 lines or a function beyond 50 for multiple responsibilities. Extract by ownership, lifetime or independent behavior. Avoid mechanical splitting.

## 2. Comments

Write a comment only when it explains a non-obvious decision, constraint or invariant. Prefer clearer names and simpler control flow when the code can explain itself. Remove comments that repeat the implementation or describe an obsolete change.

Preserve required [license and provenance notices](CONTRIBUTING.md).

## 3. Language

Write code comments, KDoc, project documentation and commit messages in English. This includes both the commit subject and body. Keep user-facing text in localized resources.

## 4. Functions

Give each function one clear responsibility. Split long functions at meaningful steps so the caller can read the operation in order. For example, a map import can delegate manifest parsing, asset copying and package finalization to named helpers. Keep transaction boundaries, resource ownership and cancellation visible.

For Compose screens, follow the [composable decomposition rules](docs/4_STATE_AND_UI.md#composable-decomposition).

## 5. Dependency injection

Prefer classes with Metro constructor injection over Kotlin `object` declarations for services, repositories and other components with dependencies or mutable state. Declare dependencies in the constructor and let Metro manage the instance lifetime. Use a scoped binding when consumers need to share an instance.

See [DurableDownloadExecutor](domain/map-builder/src/commonMain/kotlin/bes/max/bmaps/domain/mapbuilder/download/DurableDownloadExecutor.kt) for an example. A `data object` remains appropriate for a sealed variant with no payload.

## 6. Function results

When callers need to distinguish expected outcomes, prefer a domain-specific `sealed interface` over `kotlin.Result`. Reuse an existing contract when it fits, such as [PackageResult](domain/map-builder/src/commonMain/kotlin/bes/max/bmaps/domain/mapbuilder/model/Failures.kt) or [ActivityResult](domain/activity/src/commonMain/kotlin/bes/max/bmaps/domain/activity/model/ActivityResult.kt).

Give failures typed reasons and handle variants with an exhaustive `when`. Propagate `CancellationException` so coroutine cancellation retains its meaning. Return a plain value when there are no distinct outcomes to model.

# Tutorial 6: Build, Versioning, and Publishing

The redesigned Ekam 1.0 implementation is merged into `main` through [PR #58](https://github.com/nagasubscribe-collab/Ekam/pull/58). It is not yet a stable published artifact. Previously published prototype coordinates are superseded and must not be treated as the redesigned 1.0.0 API.

## 1. Build the merged 1.0 source

```bash
git clone https://github.com/nagasubscribe-collab/Ekam.git
cd Ekam
git checkout main
./gradlew :ekam-core:test
```

For Android and consumer validation, use the tasks defined by the repository's current CI workflow. Do not publish a local build as a stable 1.0.0 artifact.

## 2. Understand the project modules

The repository separates concerns so applications can depend only on the capabilities they use:

- `:ekam-core`: platform-neutral store contracts and runtime.
- `:ekam-platform`: platform ports and default Android-facing adapters.
- `:ekam-android`: Android lifecycle, ViewModel, and SavedState integration.
- `:ekam-testing`: deterministic test harness and test dispatchers.
- `:ekam-hilt`: Hilt bindings and observer/runtime composition.
- Tooling modules: inspector protocol and developer tooling integrations.

Check `settings.gradle.kts` and each module's build file for the current module graph; do not copy coordinates from the superseded prototype release into a new 1.0 consumer.

## 3. Versioning and release gates

Before creating the stable 1.0.0 release, complete and verify the remaining release gates listed in the [production acceptance matrix](../architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md). The implementation PR is already merged; these are release-readiness checks, not merge prerequisites. The release candidate must have:

1. A reviewed public API and binary surface.
2. All consumer samples migrated to the canonical `EkamStore<S, I, E>` DSL.
3. Documentation and snippets verified against the candidate source.
4. Full CI green on the exact candidate SHA.
5. Dependency, publication metadata, signing, and source/Javadoc artifact checks.
6. A separate consumer smoke test resolving the staged artifacts.
7. Explicit project-owner approval.

The release workflow must not be treated as a substitute for these checks. Do not create a stable tag or publish 1.0.0 until the remaining release gates are complete and the project owner explicitly approves publication.

## 4. Gradle convention plugins

The `build-logic/convention` included build provides the optional `ekam.kotlin.library`, `ekam.android.library`, `ekam.android.compose`, `ekam.android.feature`, `ekam.android.application`, and `ekam.maven.publish` plugins. Source contributors receive these through the repository's `includeBuild("build-logic")` configuration.

The release workflow publishes both the plugin implementation and Gradle plugin marker artifacts to GitHub Packages using the same version as the runtime libraries. External builds can resolve the plugins through the Ekam GitHub Packages Maven repository; configure package credentials through environment variables or CI secrets, never in source control. The independent consumer smoke test verifies plugin-marker resolution from Maven Local.

## 5. Verify publication metadata

Before release, inspect the generated POM/module metadata and confirm:

- Correct group, artifact, and version coordinates.
- Correct API/runtime dependency scopes.
- No accidental Android dependency in the core artifact.
- Sources and documentation artifacts are attached.
- Signing and repository credentials are configured through CI secrets.
- A clean consumer build can resolve the staged version.

The previously published 1.0.0 package artifacts are superseded prototypes. Inventory their versions and download counts before release and record an explicit owner decision about cleanup. Deletion is a separate maintenance action and must never be automatic or be implied by publishing the redesigned release.

See the [production acceptance matrix](../architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md) for the authoritative status.

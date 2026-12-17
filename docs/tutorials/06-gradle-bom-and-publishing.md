# Tutorial 6: Build, Versioning, and Publishing

Ekam 2.0 is developed on the `feat/ekam-2.0` branch and is not yet a stable published artifact. The existing GitHub Packages coordinates refer to Ekam 1.0.0 and do not provide the 2.0 API.

## 1. Build the 2.0 source

```bash
git clone https://github.com/nagasubscribe-collab/Ekam.git
cd Ekam
git checkout feat/ekam-2.0
./gradlew :ekam-core:test
```

For Android and consumer validation, use the tasks defined by the repository's current CI workflow. Do not publish a local build as a stable 2.0 artifact.

## 2. Understand the project modules

The repository separates concerns so applications can depend only on the capabilities they use:

- `:ekam-core`: platform-neutral store contracts and runtime.
- `:ekam-platform`: platform ports and default Android-facing adapters.
- `:ekam-android`: Android lifecycle, ViewModel, and SavedState integration.
- `:ekam-testing`: deterministic test harness and test dispatchers.
- `:ekam-hilt`: Hilt bindings and observer/runtime composition.
- Tooling modules: inspector protocol and developer tooling integrations.

Check `settings.gradle.kts` and each module's build file for the current module graph; do not copy coordinates from the old 1.0 release into a 2.0 consumer.

## 3. Versioning and release gates

A 2.0 release candidate must have:

1. A reviewed public API and binary surface.
2. All consumer samples migrated to the canonical `EkamStore<S, I, E>` DSL.
3. Documentation and snippets verified against the candidate source.
4. Full CI green on the exact candidate SHA.
5. Dependency, publication metadata, signing, and source/Javadoc artifact checks.
6. A separate consumer smoke test resolving the staged artifacts.
7. Explicit project-owner approval.

The release workflow must not be treated as a substitute for these checks. Do not create a stable tag or publish 2.0 until the acceptance matrix is complete.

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

The current 1.0.0 publication remains separate from this redesign. Keep the 2.0 candidate unpublished until the release gate is approved.

See the [production acceptance matrix](../architecture/EKAM_2_0_ACCEPTANCE_MATRIX.md) for the authoritative status.

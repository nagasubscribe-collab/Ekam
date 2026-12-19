<div align="center">
  <img src="docs/assets/ekam-logo.svg" alt="Ekam MVI Logo" width="120" height="120" />
  <h1>Ekam MVI 1.0</h1>
  <p><strong>One State. One Truth. Zero Boilerplate.</strong></p>
  <p>A Kotlin MVI runtime for predictable state transitions, structured asynchronous work, and explicit feature composition.</p>
  <p>
    <a href="https://nagasubscribe-collab.github.io/Ekam/"><img src="https://img.shields.io/badge/Docs-GitHub%20Pages-4F46E5?style=for-the-badge&logo=githubpages&logoColor=white" alt="Documentation" /></a>
    <a href="https://github.com/nagasubscribe-collab/Ekam/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/nagasubscribe-collab/Ekam/ci.yml?branch=main&style=for-the-badge&label=CI" alt="CI status" /></a>
    <img src="https://img.shields.io/badge/Release-1.0.0%20not%20yet%20published-D97706?style=for-the-badge" alt="Stable release not yet published" />
    <img src="https://img.shields.io/badge/Kotlin-Coroutines%20%26%20Flows-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin Coroutines and Flows" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
    <img src="https://img.shields.io/badge/Android-API%2024%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android API 24+" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-blue?style=for-the-badge" alt="Apache 2.0 License" /></a>
  </p>
  <p>
    <a href="#core-principles">Principles</a> &bull;
    <a href="#quick-example">Quick Start</a> &bull;
    <a href="#learn-the-api">Documentation</a> &bull;
    <a href="#build-from-source">Build</a> &bull;
    <a href="#project-status">Status</a>
  </p>
</div>

---

Ekam 1.0 uses one progressive store API: simple features start with a small typed DSL, and advanced features use the same model with task scheduling, persistence, observability, and child-store composition.

> **Release status:** The redesigned Ekam 1.0 implementation has been merged into [`main`](https://github.com/nagasubscribe-collab/Ekam/commit/4e974ca61722dd9f82c5480f61c4e31a6c6313a4) via [PR #58](https://github.com/nagasubscribe-collab/Ekam/pull/58). The stable 1.0.0 release has **not** been published. Previously published 1.0.0 artifacts are superseded prototype packages and are not the redesigned release. Publication to GitHub Packages will occur only after the remaining release gates pass and explicit release approval is given. See the [1.0 release notes](docs/releases/1.0.0.md) and [production acceptance matrix](docs/architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md).

## Core principles

- **One public store model:** `EkamStore<S, I, E>`; no public command generic.
- **One progressive DSL:** `ekamStore { on<Intent> { ... } }`.
- **Synchronous transitions:** handlers update immutable state in a serialized actor; I/O and suspension run in tasks.
- **Typed async work:** `runAsync` returns results through typed intents.
- **Explicit concurrency:** `Concurrent`, `Latest`, `Drop`, and FIFO `Sequential` policies.
- **Injectable runtime:** immutable `EkamRuntime` and `EkamStoreConfig`, no mutable process-global configuration.
- **Explicit composition:** child stores declare state/effect mappings and ownership.
- **Platform boundaries:** Android, DI, persistence adapters, and tooling stay outside the pure Kotlin core.

## Quick example

```kotlin
data class CounterState(val count: Int = 0) : EkamState

sealed interface CounterIntent : EkamIntent {
  data object Increment : CounterIntent
  data object Reset : CounterIntent
}

val counterStore = ekamStore<CounterState, CounterIntent>(
  name = "CounterStore",
  initialState = CounterState(),
  scope = viewModelScope,
) {
  on<CounterIntent.Increment> {
    reduce { copy(count = count + 1) }
  }
  on<CounterIntent.Reset> {
    reduce { copy(count = 0) }
  }
}
```

## Learn the API

- [Ekam 1.0 getting started](docs/ekam-1.0.md)
- [Core concepts](docs/core-concepts.md)
- [Public API reference](docs/api-reference.md)
- [Tutorials](docs/tutorials/01-first-feature.md)
- [Hilt integration](docs/integrations/hilt.md)
- [Runtime and tooling architecture](docs/tooling/DEVELOPER_TOOLING_ARCHITECTURE.md)
- [Architecture decisions](docs/adr/)
- [Production acceptance matrix](docs/architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md)
- [AI engineering skills](docs/ai/EKAM_1_0_AI_SKILLS.md)

## Build from source

Build the merged first-release implementation from the default branch:

```bash
git clone https://github.com/nagasubscribe-collab/Ekam.git
cd Ekam
git checkout main
./gradlew :ekam-core:test
```

Run the Android, showcase, and sample checks using the task groups defined by the repository CI workflow. A successful core test alone is not a production-readiness signal; consult the acceptance matrix and the latest full CI run.

## Project status

The first-production-release redesign was merged through [PR #58](https://github.com/nagasubscribe-collab/Ekam/pull/58) into `main` (merge commit [`4e974ca`](https://github.com/nagasubscribe-collab/Ekam/commit/4e974ca61722dd9f82c5480f61c4e31a6c6313a4)). The PR's required CI and associated security, dependency, consumer, and platform checks passed on its final head before merge. This confirms implementation/merge status, not release publication: release validation, signing/credentials, final release approval, and tagged publication remain separate steps.

## License

See [LICENSE](LICENSE).

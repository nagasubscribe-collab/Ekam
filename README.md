<div align="center">
  <img src="docs/assets/ekam-logo.svg" alt="Ekam MVI Logo" width="120" height="120" />
  <h1>Ekam MVI 1.0</h1>
  <p><strong>One State. One Truth. Less Boilerplate.</strong></p>
  <p>A Kotlin MVI runtime for predictable state transitions, structured asynchronous work, and explicit feature composition.</p>
  <p>
    <a href="https://nagasubscribe-collab.github.io/Ekam/#/"><img src="https://img.shields.io/badge/Docs-GitHub%20Pages-4F46E5?style=for-the-badge&logo=githubpages&logoColor=white" alt="Documentation" /></a>
    <a href="https://github.com/nagasubscribe-collab/Ekam/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/nagasubscribe-collab/Ekam/ci.yml?branch=main&style=for-the-badge&label=CI" alt="CI status" /></a>
    <img src="https://img.shields.io/badge/Release-1.0.0%20not%20yet%20published-D97706?style=for-the-badge" alt="Stable release not yet published" />
    <img src="https://img.shields.io/badge/Kotlin-Coroutines%20%26%20Flows-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin Coroutines and Flows" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
    <img src="https://img.shields.io/badge/Android-API%2024%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android API 24+" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-blue?style=for-the-badge" alt="Apache 2.0 License" /></a>
  </p>
</div>

---

*Ekam* (Sanskrit: **एकम्** — *"The One / Singular Truth"*) was built because most Kotlin and Android MVI libraries give you a `StateFlow` wrapper and leave you to reinvent task cancellation, state persistence, observability, child-store ownership, and test harnesses.

**Ekam MVI 1.0** pairs a pure-Kotlin MVI runtime with optional Android integration, platform adapters, testing utilities, and developer tooling—using one progressive store API that scales from a small typed DSL to full production orchestration, designed to stay predictable for both **human teams** and **AI coding assistants**.

> **Release status:** Ekam 1.0 is merged into `main`. Stable 1.0.0 has **not** been published. Previously published 1.0.0 prototype artifacts are superseded. See the [1.0 release notes](https://nagasubscribe-collab.github.io/Ekam/#/releases/1.0.0) for publication status.

**[Explore the Ekam documentation](https://nagasubscribe-collab.github.io/Ekam/#/)** — practical guides, tutorials, API reference, architecture, and Ekam Studio.

## Core principles

- **One public store model:** `EkamStore<S, I, E>`; no public command generic.
- **One progressive DSL:** `ekamStore { on<Intent> { ... } }`.
- **Synchronous transitions:** handlers update immutable state in a serialized actor; I/O and suspension run in tasks.
- **Typed async work:** `runAsync` returns results through typed intents.
- **Explicit concurrency:** `Concurrent`, `Latest`, `Drop`, and FIFO `Sequential` policies.
- **Injectable runtime:** immutable `EkamRuntime` and `EkamStoreConfig`, no mutable process-global configuration.
- **Explicit composition:** child stores declare state/effect mappings and ownership.
- **Platform boundaries:** Android, DI, persistence adapters, and tooling stay outside the pure Kotlin core.

## Architecture

### Module boundaries

![Ekam 1.0 Module Architecture](docs/assets/ekam-module-architecture.svg)

`:ekam-core` depends only on `kotlinx-coroutines-core`—Android, Compose, Hilt, Lint, and developer tooling sit in outer integration modules, and `:ekam-ai-api` remains standalone. `:ekam-bom` and `:ekam-catalog` align versions without adding runtime layers. See [Architecture Overview](https://nagasubscribe-collab.github.io/Ekam/#/architecture/overview) for full module details.

### Store runtime execution

![EkamStore Runtime Execution and Data Flow](docs/assets/ekam-store-runtime.svg)

Intents enter a bounded channel (`dispatch()` returns `false` when full or closed; `send()` suspends until the transition commits and throws if closed). A single serialized actor runs synchronous `reduce` handlers, publishes immutable `StateFlow<S>` snapshots and single-consumer effects, schedules keyed `runAsync` work (`Latest`, `Drop`, `Sequential`, `Concurrent`) whose results re-enter as typed intents, conflates `StatePersistence` writes on IO, and dispatches `StoreObserver` traces on a bounded async queue. See [Lifecycle and Concurrency](https://nagasubscribe-collab.github.io/Ekam/#/architecture/lifecycle-and-concurrency) for full semantics.

### Dependency Atlas & 3D Architecture Diagnosis

**[Open interactive Architecture Diagnosis workbench](https://nagasubscribe-collab.github.io/Ekam/architecture/diagnosis.html)** (local file: [`docs/architecture/diagnosis.html`](docs/architecture/diagnosis.html)) — inspect component findings, search modules and files, explore the radial dependency map, and rotate the 3D dependency layers offline.

![Ekam Radial Dependency Atlas](docs/assets/ekam-dependency-atlas.png)

![Ekam 3D Dependency Layers](docs/assets/ekam-dependency-3d.png)

Generated via Archify's `kotlin-source@1` analyzer across 86 production Kotlin files (22 modules, 269 file dependencies, 767 functions; 0 error-level findings, 6 warnings, 23 info signals; test/generated files excluded, `StoreTestHarness.kt` skipped on parse). `:ekam-core` forms the Layer 0 trunk with 15+ dependent modules branching cleanly upward through `:ekam-platform`, `:ekam-tooling`, `:ekam-android`, feature modules, and `:app`.

## Where Ekam reduces boilerplate

Ekam meaningfully reduces repetitive framework implementation:

- Manual reducer and effect-handler wiring.
- Manual management of asynchronous task lifecycles.
- Reimplementation of cancellation and concurrency policies.
- Manual coordination of serialized state transitions.
- Boilerplate for child-store lifecycle and ownership.
- Repeated runtime and observer infrastructure.

Ekam does not remove feature-specific work. Developers still define state and intent types, write business rules, design repository boundaries, build the UI, and compose application dependencies. The goal is less infrastructure code—not zero application code.

## Quick example

~~~kotlin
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
~~~

## Learn the API

- [Ekam 1.0 Getting Started](https://nagasubscribe-collab.github.io/Ekam/#/ekam-1.0)
- [Core Concepts](https://nagasubscribe-collab.github.io/Ekam/#/core-concepts)
- [Production Android Structure](https://nagasubscribe-collab.github.io/Ekam/#/guides/production-android-structure)
- [Architecture Overview](https://nagasubscribe-collab.github.io/Ekam/#/architecture/overview)
- [Lifecycle and Concurrency](https://nagasubscribe-collab.github.io/Ekam/#/architecture/lifecycle-and-concurrency)
- [Testing Cookbook](https://nagasubscribe-collab.github.io/Ekam/#/testing/cookbook)
- [Troubleshooting](https://nagasubscribe-collab.github.io/Ekam/#/troubleshooting)
- [Public API Reference](https://nagasubscribe-collab.github.io/Ekam/#/api-reference)
- [Tutorials](https://nagasubscribe-collab.github.io/Ekam/#/tutorials/01-first-feature)
- [Dependency Injection](https://nagasubscribe-collab.github.io/Ekam/#/tutorials/07-dependency-injection)
- [Runtime and Tooling Architecture](https://nagasubscribe-collab.github.io/Ekam/#/tooling/DEVELOPER_TOOLING_ARCHITECTURE)

## Build from source

~~~bash
git clone https://github.com/nagasubscribe-collab/Ekam.git
cd Ekam
git checkout main
./gradlew :ekam-core:test
~~~

Run the Android, Showcase, Todo sample, performance, and architecture checks defined by the repository CI workflow before treating a candidate as validated. A successful core test alone is not a production-readiness signal.

## Project status

The redesigned first-release implementation is merged into `main`. CI and the production acceptance matrix provide the current implementation evidence. Stable package publication remains a separate step requiring release validation and explicit approval.

## License

See [LICENSE](LICENSE).

# Ekam MVI 1.0

**A Kotlin MVI runtime for predictable state transitions, structured asynchronous work, and explicit feature composition.**

Ekam 1.0 uses one progressive store API: simple features start with a small typed DSL, and advanced features use the same model with task scheduling, persistence, observability, and child-store composition.

> **Release status:** Ekam 1.0 is under active development on [PR #58](https://github.com/nagasubscribe-collab/Ekam/pull/58). It is not a stable published release. The previously published 1.0.0 artifacts are superseded prototype packages. The redesigned 1.0.0 packages will be published only after the release gates pass. See the [1.0 release notes draft](docs/releases/1.0.0.md) and [acceptance matrix](docs/architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md).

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

Use the first-release branch while it is in development:

```bash
git clone https://github.com/nagasubscribe-collab/Ekam.git
cd Ekam
git checkout feat/ekam-2.0
./gradlew :ekam-core:test
```

Run the Android, showcase, and sample checks using the task groups defined by the repository CI workflow. A successful core test alone is not a production-readiness signal; consult the acceptance matrix and the latest full CI run.

## Project status

The first-production-release redesign is developed and validated through [PR #58](https://github.com/nagasubscribe-collab/Ekam/pull/58). The PR is ready for engineering review. Implementation, consumer migration, executable documentation examples, ABI checks, stress/performance tests, dependency verification, and exact-head CI have passed. Review and release approval remain separate decisions. No stable release is implied by this branch.

## License

See [LICENSE](LICENSE).

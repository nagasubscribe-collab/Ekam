# Ekam MVI 1.0 — Architecture and Framework Specification

This document describes the first production 1.0 architecture. The old prototype command/reducer/four-generic store model is superseded and is not the 1.0 consumer API.

## 1. Design principles

Ekam provides a single progressive store-authoring model built around immutable state, typed intents, synchronous transition handlers, one-shot effects, and explicitly managed asynchronous tasks. The API should remain simple for common features while exposing lifecycle, concurrency, persistence, composition, and tooling contracts for advanced use cases.

## 2. Public authoring model

The canonical public type is `EkamStore<State, Intent, Effect>`. A store without effects can use the effect-free two-generic factory. There is no public command generic.

```kotlin
data class CounterState(val count: Int = 0) : EkamState

sealed interface CounterIntent : EkamIntent {
  data object Increment : CounterIntent
}

val store = ekamStore<CounterState, CounterIntent>(
  name = "CounterStore",
  initialState = CounterState(),
  scope = viewModelScope,
) {
  on<CounterIntent.Increment> {
    reduce { copy(count = count + 1) }
  }
}
```

An intent handler is synchronous. It computes one logical transition; state changes are committed through `reduce`. I/O, suspension, dispatchers, clocks, and coroutine launches do not belong in reducer execution. Asynchronous work is declared with typed `runAsync(key, policy) { ... }` tasks and reports results by sending typed intents back through the store.

## 3. Runtime semantics

- **Serialization:** one actor processes accepted intents and commits transitions in order.
- **Acknowledgement:** `dispatch(intent)` reports queue acceptance. `send(intent)` waits for the synchronous transition commit or throws on failure, cancellation, or closure; neither waits for effects or tasks.
- **Handler matching:** exact runtime intent-class registration takes precedence. Otherwise, a unique most-specific assignable handler is selected. Incomparable matching supertypes fail with an ambiguity diagnostic; registration order is not a tie-breaker.
- **Atomic transition:** one handler may perform one logical reduce. A second reduce in the same handler fails before state/effect/task commit.
- **Concurrency:** `Latest`, `Drop`, `Sequential`, and `Concurrent` policies govern tasks by key. Retry is configured separately and cancellation propagates.
- **Effects:** bounded single-consumer delivery; multiple collectors compete rather than receive broadcasts. Overflow is counted and observable.
- **Observers:** diagnostics are delivered through a bounded ordered background queue so slow observers do not block state transitions. Queue saturation drops diagnostic notifications and increments observable drop accounting. Lifecycle registration callbacks are synchronous and should remain fast.
- **Persistence and close:** persistence is platform-neutral in core; close drains committed work and isolates callback failures without swallowing cancellation from ordinary suspending work.

See ADR-014 for ratified public API and runtime semantics.

## 4. Module boundaries

| Module | Responsibility |
|---|---|
| `:ekam-core` | Store API, immutable state transitions, typed tasks, effects, observers, child composition, platform-neutral persistence |
| `:ekam-tooling` | Opt-in inspector registry, strict-mode validation, trace snapshots, time travel, tooling protocol |
| `:ekam-platform` | Platform ports, runtime construction and platform-to-core configuration |
| `:ekam-android` | Android lifecycle, Compose integration, SavedStateHandle persistence, Android Lint publication |
| `:ekam-hilt` | Hilt bindings and multibindings for observers and network interceptors |
| `:ekam-testing` | Test dispatchers, store test support, and platform fakes |
| `:ekam-ai-api`, `:ekam-flow-model` | Optional AI-facing contracts and flow/model integrations |

Core has no dependency on Android, Compose, Hilt, or tooling. Applications opt into the modules they use.

## 5. Child-store composition

Child composition is a first-class 1.0 contract. A parent explicitly declares how child state is projected, how parent intents are routed, how child effects are mapped, whether the child is owned or borrowed, and how cancellation, failure isolation, detach, and close behave. Competing ownership and parent-close races are covered by deterministic tests.

## 6. Persistence and tooling

Core exposes `StatePersistence<State>` without depending on Android. SavedStateHandle overloads live in `:ekam-android`. Inspector and time travel are opt-in through `:ekam-tooling`; time-travel scrubbing updates the tooling projection and never rewinds the live store state.

## 7. Distribution and release

Public artifacts use the `com.ekam.mvi` group and are aligned by the Ekam BOM and version catalog. The first stable production release is intended to be version `1.0.0`. The redesigned implementation is already merged into `main` through PR #58 (merge commit [`4e974ca`](https://github.com/nagasubscribe-collab/Ekam/commit/4e974ca61722dd9f82c5480f61c4e31a6c6313a4)). Stable publication and tagging remain pending: complete the release gates, verify the exact release candidate, and obtain explicit project-owner approval. The superseded prototype packages are not the redesigned release; their deletion is a separate package-maintenance decision.

## 8. Source of truth

Accepted ADRs, compiled public declarations, executable tests, and independent consumer builds are authoritative in that order. The [production acceptance matrix](architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md) tracks evidence and remaining release gates.

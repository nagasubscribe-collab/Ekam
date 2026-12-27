# Ekam MVI 1.0 — Architecture and Framework Specification

This document describes the Ekam 1.0 **Unified 6-Verb MVI DSL** architecture. Superseded prototype APIs (four-generic stores, marker interfaces, `SimpleEkamStore`, `EffectHandler`, `EkamViewModel`) are removed.

## 1. Design principles

Ekam provides ONE unified store-authoring model built around immutable plain-Kotlin state, typed sealed actions and events, pure synchronous `@EkamDsl` transitions, bounded ephemeral UI events, keyed asynchronous `task(...)` work, and continuous `observe(...)` streams—designed for a 10-minute developer onboarding curve and zero-assumption LLM code generation.

## 2. Public authoring model

The canonical public contract is `EkamStore<State : Any, Action : Any, Event : Any>` created with `createStore(...)`. Event-free stores use `createStateStore<State, Action>(...)`, returning `StateStore<State, Action>` (`EkamStore<State, Action, Nothing>`). There is no public command generic and no marker interfaces.

```kotlin
data class CounterState(val count: Int = 0)

sealed interface CounterAction {
  data object Increment : CounterAction
}

val store = createStateStore<CounterState, CounterAction>(
  name = "CounterStore",
  initialState = CounterState(),
  scope = scope,
) {
  on<CounterAction.Increment> {
    update { copy(count = count + 1) }
  }
}
```

The six `@EkamDsl` verbs:
- `on<ConcreteAction> { action -> ... }` — exact concrete action handler (synchronous; abstract/interface and duplicate registrations fail fast at build time naming the store).
- `onStart { ... }` — runs once on store start after synchronous state restoration.
- `observe(flow, name, mode, retry, onError) { value -> ... }` — continuous `Flow` collection (`AlwaysActive` / `WhileSubscribed`, `ObserveRetryPolicy`) routed through the single-writer actor.
- `update { copy(...) }` — pure, synchronous state mutation guarded by `@EkamDsl` against accidental `task`/`emitEvent` calls.
- `task(key, mode, debounce, retry, onError) { ... }` — keyed async work (`TaskMode.Latest`, `Sequential`, `Drop`, `Concurrent`) with virtual-time `debounce`, `TaskRetryPolicy`, and actor-routed `TaskScope.update`/`emitEvent`/`onError`.
- `emitEvent(event)` — bounded single-consumer ephemeral UI cue (snackbars, navigation, haptics only).

## 3. Runtime semantics

- **Single-writer FIFO actor:** One serialized actor processes `onStart`, `on<Action>`, `observe` emissions/errors, and async `TaskScope.update`/`emitEvent`/`onError` messages in order.
- **Acknowledgement:** `dispatch(action): Boolean` reports bounded queue acceptance only. `send(action)` suspends until the synchronous transition commits or throws on failure, cancellation, or closure; neither waits for async tasks or UI event collection.
- **Exact-class handler matching:** `on<SubAction>` registers exact concrete classes; abstract/interface and duplicate registrations fail fast at build time with `IllegalArgumentException` naming the store. Missing handlers follow `EkamStoreConfig.failOnUnhandledAction`.
- **Concurrency & race protection:**
  - `TaskMode.Latest` cancels older same-key work and checks `taskJob.isActive` under `stateLock` before committing `TaskScope.update`, `TaskScope.emitEvent`, or `onError`. Admission release happens inside `stateLock` after the liveness check so superseded tasks cannot ghost-write and failing tasks' `onError` can schedule recovery tasks under the same key.
  - `TaskMode.Drop` tracks active admission by `key -> taskId` and releases inside `stateLock` right before `onError` so a failing task's `finally` never releases a recovery task's lock.
  - `TaskMode.Sequential` synchronizes lane lookup, liveness verification, lazy worker creation, `invokeOnCompletion` cleanup, and `trySend` under one lock.
  - `CancellationException` always propagates—never swallowed, retried, or passed to `onError`.
- **Stream separation:** `EkamStore.events: Flow<E>` is the bounded single-consumer UI event stream; `EkamStore.diagnostics: Flow<StoreEvent>` is a separate bounded single-consumer runtime diagnostic stream.
- **Observers:** `StoreObserver` transition/task/observe/persistence callbacks run on a bounded asynchronous queue (slow observers never block the actor; saturation increments `droppedObserverNotificationCount`). Lifecycle callbacks (`onStoreCreated`, `onStoreClosed`) are synchronous and exception-isolated.
- **Persistence & shutdown:** Core persistence (`StatePersistence<S>` / `StateSaver<S>`) restores synchronously before `onStart` and writes asynchronously on `runtime.dispatchers.io` via a conflated queue. `close()` / `closeAndJoin()` drains persistence and observer queues before invoking `onStoreClosed` and `onClose`.

See [ADR-013](../feature/adrs/ADR-013-child-store-composition.md) and [ADR-014](../feature/adrs/ADR-014-ekam-1.0-architecture-ratification.md) for ratified contracts.

## 4. Module boundaries

| Module | Responsibility |
|---|---|
| `:ekam-core` | Pure-JVM Unified 6-Verb DSL, single-writer actor, keyed task scheduler, `observe`, `StoreObserver`, platform-neutral `StatePersistence` |
| `:ekam-tooling` | Opt-in inspector registry, strict-mode validation, trace snapshots, read-only time travel, ADR-012 wire protocol |
| `:ekam-platform` | Optional Android platform service ports, default adapters, `ComposeEkamNavigator`, `LocalEkamPlatform`, and `EkamPlatform.toEkamRuntime()` |
| `:ekam-android` | Lightweight Android/Compose host (`CollectEvents`, `collectState()`, `SavedStateHandle.persist(...)`, `RenderLoadable`, published Lint rule) — independent of `:ekam-platform` |
| `:ekam-hilt` | Optional Hilt bindings for `EkamPlatform`, `EkamRuntime`, ports, and `StoreObserver`/`EkamNetworkInterceptor` multibindings |
| `:ekam-testing` | `StoreTestHarness` (`store.test(this)`), `TestClock`, `TestEkamDispatchers`, platform fakes, `EkamComposeRobot` |
| `:ekam-ai-api`, `:ekam-flow-model` | Optional standalone AI contracts/prompts and runtime flow graph model |

`:ekam-core` has zero dependency on Android, Compose, Hilt, or tooling; `:ekam-android` depends only on `:ekam-core` and AndroidX Lifecycle/Compose (never `:ekam-platform`).

## 5. Android hosting & child-store composition

- **Android hosting:** Standardize on **Standalone Store + Thin ViewModel** (no `EkamViewModel` base class) + `CollectEvents(viewModel.events)` in Compose routes.
- **Child-store composition (ADR-013):** Compose child stores natively using `observe(child.state)`, `observe(child.events)`, and `onClose = { child.close() }` (owned) or omitting `child.close()` (borrowed).

## 6. Distribution and release

Public artifacts use the `com.ekam.mvi` group aligned by `:ekam-bom` and `:ekam-catalog`. Stable `1.0.0` tagging and GitHub Packages publication remain pending explicit project-owner approval after all release gates pass.

## 7. Source of truth

Accepted ADRs, compiled public declarations, executable tests, and independent consumer builds are authoritative in that order. See the [production acceptance matrix](architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md).

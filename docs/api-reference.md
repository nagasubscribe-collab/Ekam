# Ekam 1.0 public API reference

This page is the navigation index for Ekam 1.0's Unified 6-Verb MVI DSL. The canonical authoring guide is [Ekam 1.0](ekam-1.0.md); machine-checked JVM ABI snapshots live under each module's `api/` directory.

## Core store API (`:ekam-core`)

- `EkamStore<S : Any, A : Any, E : Any>` — canonical store exposing `state: StateFlow<S>`, `events: Flow<E>`, `diagnostics: Flow<StoreEvent>`, `dispatch(action: A): Boolean`, `send(action: A)`, `close()`, and `closeAndJoin()`.
- `StateStore<S : Any, A : Any>` — `typealias` for `EkamStore<S, A, Nothing>`.
- `createStore<S, A, E>(...)` and `createStateStore<S, A>(...)` — unambiguous store factory functions.
- `@EkamDsl` — compile-time DSL marker applied to `StoreBuilder`, `HandlerScope`, `TaskScope`, and the `update` receiver (`(@EkamDsl S).() -> S`).
- The 6 verbs:
  - `StoreBuilder.on<ActionSubtype>` — exact concrete class handler (abstract/interface types and duplicate registrations fail fast with `IllegalArgumentException` naming the store).
  - `StoreBuilder.onStart` — one-time startup handler (runs after synchronous restore).
  - `StoreBuilder.observe(flow, name, mode, retry, onError)` — continuous flow collection (`ObserveMode.AlwaysActive`, `ObserveMode.WhileSubscribed(stopTimeout)`, optional `ObserveRetryPolicy`, actor-routed `onError`).
  - `HandlerScope.update` / `TaskScope.update` — pure synchronous state transition routed through the single-writer actor.
  - `HandlerScope.task(key, mode, debounce, retry, onError)` — keyed async task (`TaskMode.Latest`, `Sequential`, `Drop`, `Concurrent`; `TaskRetryPolicy`; always rethrows `CancellationException`).
  - `HandlerScope.emitEvent` / `TaskScope.emitEvent` — bounded single-consumer ephemeral UI event.
- `StatePersistence<S>` & `StateSaver<S>` — platform-neutral restore/persist contracts.
- `EkamRuntime` & `EkamStoreConfig` — immutable, injectable execution and queue-capacity configuration.
- `StoreObserver` — bounded async diagnostic fan-out + synchronous lifecycle callbacks.

## Android & Compose API (`:ekam-android`)

Lightweight Android/Compose host depending only on `:ekam-core` (no dependency on `:ekam-platform`):

- `CollectEvents(events, minActiveState = Lifecycle.State.STARTED, onEvent)` — lifecycle-aware one-shot event collector on `Dispatchers.Main.immediate`.
- `EkamStore.CollectEvents(...)` and `EkamStore.collectState()` — store convenience extensions.
- `SavedStateHandle.persist(saver, prefix, maxBytes, dispatcher)` & `SavedStateHandleBridge` — R8-safe process-death persistence.
- `RenderLoadable(...)`.

## Optional Platform Ports (`:ekam-platform`)

- 15 pluggable platform service ports, `EkamPlatform.build(...)`, `EkamPlatform.toEkamRuntime()`, `ComposeEkamNavigator`, and `LocalEkamPlatform`.

## Ekam 1.0 modules

| Artifact | Public responsibility |
|---|---|
| `ekam-core` | Pure-JVM store contract, 6-verb `@EkamDsl`, single-writer actor, task scheduler, persistence port, observability |
| `ekam-android` | Lightweight Android/Compose host (`CollectEvents`, `collectState`, `RenderLoadable`, `SavedStateHandle.persist`, embedded Lint rule) — independent of `ekam-platform` |
| `ekam-platform` | Optional 15 pluggable platform ports, `ComposeEkamNavigator`, `LocalEkamPlatform`, and runtime conversion helpers |
| `ekam-hilt` | Hilt runtime, observer, and network-interceptor multibindings |
| `ekam-testing` | `StoreTestHarness` (`store.test(this)`), `TestEkamDispatchers`, `TestClock`, fakes, BDD Compose Robot |
| `ekam-ai-api` | Standalone provider-neutral AI contracts and version-gated prompt catalog |
| `ekam-flow-model` | Flow graph model and evidence types |
| `ekam-tooling` | Opt-in inspector, strict-mode validation, time-travel projection, and tooling wire protocol |
| `ekam-lint` | Android Lint detector (`EkamStoreCreatedInComposable`) |

## Binary API compatibility snapshots

CI runs `checkKotlinAbi` against these checked-in snapshots:

- [Core ABI snapshot](../ekam-core/api/ekam-core.api)
- [Tooling ABI snapshot](../ekam-tooling/api/ekam-tooling.api)
- [AI API snapshot](../ekam-ai-api/api/ekam-ai-api.api)
- [Flow Model ABI snapshot](../ekam-flow-model/api/ekam-flow-model.api)

## Consumer compile examples

`verification/docs-snippets` compiles the event-free quick start, stateful/eventful `task` with `debounce`, persistence, `observe` + `onClose` child composition, and optional tooling setup on every CI run.

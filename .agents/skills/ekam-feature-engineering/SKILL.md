---
name: ekam-feature-engineering
description: Design, implement, test, and review Ekam MVI features using the current main-branch Unified 6-Verb MVI DSL and accepted architecture.
---

# Ekam feature engineering

Use for feature modules, store contracts, handlers, one-shot events, async tasks, observed flows, child stores, persistence, platform adapters, and Compose integration.

## Establish source truth
1. Read `AGENTS.md`, this skill, accepted ADRs, module build files, and actual source declarations.
2. Record the checked-out commit SHA. Current main implements Ekam MVI 1.0 (Unified 6-Verb DSL).
3. Resolve public signatures from source and executable tests. Treat examples and generated AI context as secondary.
4. Identify the correct module: core, platform/Android adapter, consumer, tooling, or standalone AI API.
5. Surface conflicts; never invent a compromise or missing signature.

## Module boundaries
- `:ekam-core`: pure Kotlin/JVM store contract (`EkamStore<S, A, E>`, `StateStore<S, A>`), 6-verb `@EkamDsl` builder, serialized actor runtime, keyed task scheduler (`TaskMode`, debounce, `TaskRetryPolicy`), `observe(...)`, `StoreObserver`, and platform-neutral `StatePersistence<S>`.
- `:ekam-platform`: Android platform services/default adapters and runtime conversion helpers.
- `:ekam-android`: Compose `CollectEvents` / `collectState` / `RenderLoadable`, `SavedStateHandle.persist(...)`, navigation adapter.
- `:ekam-hilt`: optional Hilt bindings and multibindings.
- `:ekam-testing`: `StoreTestHarness` (`store.test(this)`), `TestEkamDispatchers`, `TestClock`, fakes, UI test helpers.
- `:ekam-tooling` / `:ekam-flow-model`: optional inspector/protocol/time-travel projection and graph model.
- `:studio:desktop`: optional desktop inspector.
- `:ekam-ai-api`: standalone provider-neutral AI contracts/prompt catalog; no store-runtime dependency or provider SDK.
- `:ekam-lint`, `:ekam-bom`, `:ekam-catalog`: lint and distribution metadata.

Core must remain independent of Android, Compose, Hilt, Studio, tooling, vendor SDKs, and LLM providers.

## Application architecture placement
- Domain/use cases own authoritative business rules, calculations, eligibility, and workflows that must remain consistent across entry points.
- Repositories/data implementations own network/database access, persistence, caching, SDK integration, and external-model mapping.
- Feature stores handle actions, tracked async orchestration, loading/error state, and mapping outcomes to immutable state/events.
- UI owns rendering and presentation-only interaction (`Route` collects state + `CollectEvents`, stateless `Screen` receives `(state, onAction)`). Simple local guards (e.g., blank search query) may remain in the store.
- Extract domain behavior when meaningful, reusable, independently testable, or correctness-critical; do not wrap every repository call in a use-case class.

## Canonical 6-Verb Store Model (`@EkamDsl`)
- Use `EkamStore<S, A, E>` via `createStore { ... }` or `StateStore<S, A>` via `createStateStore { ... }`.
- Do not reintroduce marker interfaces (`EkamState`/`EkamIntent`/`EkamEffect`), the four-generic store, public `EkamCommand`, `Reducer`, `EffectHandler`, `SimpleEkamStore`, or `EkamViewModel`.
- Keep state immutable. Actions are user/domain inputs; events (`emitEvent`) are ephemeral one-shot UI cues only (dialogs/banners/errors belong in state).
- Handlers (`on<ActionSubtype>`, `onStart`, `observe`) are synchronous and pure; `update { copy(...) }` is guarded by `@EkamDsl`.
- Put suspension/I/O in `task(key, mode, debounce, retry, onError) { ... }`. Inside `TaskScope`, `update { ... }` and `emitEvent(...)` route back through the single-writer actor.
- Choose stable task keys and explicit `TaskMode` (`Latest`, `Sequential`, `Drop`, `Concurrent`) by business semantics.
- Retry only safe-to-repeat operations (`TaskRetryPolicy` and `ObserveRetryPolicy` are separate). Always propagate `CancellationException`.
- Compose child stores natively via `observe(child.state)`, `observe(child.events)`, and `onClose = { child.close() }`.
- Standardize Android hosting on Standalone Store factory (`@Inject`) + Thin `@HiltViewModel` (~15 lines owning `viewModelScope` and calling `store.close()` in `onCleared()`).
- Use immutable/injected `EkamRuntime` / `EkamStoreConfig`; no mandatory mutable global configuration.

## Runtime contracts
- `dispatch(action)` reports bounded queue acceptance (`Boolean`); `send(action)` suspends until synchronous handler commit/failure. Neither waits for async tasks.
- `StoreObserver` transition/task/persistence notifications use ordered bounded asynchronous fan-out; saturation can drop diagnostics and is accounted for. Lifecycle callbacks are synchronous and exception-isolated.
- `EkamStore.events` (UI events) and `EkamStore.diagnostics` (runtime `StoreEvent`s) are bounded single-consumer streams, not broadcast.
- Core persistence uses `StatePersistence<S>`; Android `SavedStateHandle.persist(...)` belongs strictly in `:ekam-android`. Restore precedes exposure; writes are asynchronous/conflated.

## Implementation and verification
1. Add a deterministic test proving behavior and API via `StoreTestHarness` (`store.test(this)`).
2. Test `@EkamDsl` fences, duplicate `on<Action>`, ordering, cancellation, debounce, `onError` + `CancellationException` propagation, retry bounds, queue saturation, persistence, and shutdown as relevant.
3. Update consumer samples (Showcase, Todo, Weather) and compiled docs snippets.
4. Run focused module tests, then the full JVM/Android/Showcase/Samples/Lint/Detekt/ABI matrix.
5. Verify CI on the exact head SHA. Queued workflows and older green runs are not proof.

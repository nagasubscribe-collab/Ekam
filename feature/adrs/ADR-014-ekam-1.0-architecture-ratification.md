# ADR-014: Ekam 1.0 public architecture ratification (Unified 6-Verb MVI DSL)

- **Status:** Accepted for Ekam 1.0 implementation (ratified for Unified 6-Verb MVI DSL)
- **Date:** 2026-12-16 (revised 2026-12-25)
- **Decision owner:** Project owner
- **Scope:** Public authoring model, `@EkamDsl` guardrails, runtime configuration, event/diagnostic contracts, retry, persistence, and Android hosting boundaries

## Context

Ekam 1.0 has no external users yet and follows a clean-break policy (no 1.0 compatibility layer, deprecated aliases, or migration guide). After ratifying D2–D9 on 2026-12-16, we streamlined the authoring surface further into the **Unified 6-Verb MVI DSL** to achieve a 10-minute developer onboarding curve and zero-assumption LLM code generation—eliminating marker interfaces (`EkamState`, `EkamIntent`, `EkamEffect`), the two-tier `SimpleEkamStore` / `EffectHandler` split, boilerplate result intents, and `EkamViewModel` inheritance.

This ADR is the authoritative source of truth for the Ekam 1.0 public architecture.

## Decisions

The following decisions are ratified:

1. **D2 — One Unified 6-Verb MVI DSL (`@EkamDsl`).**
   Every store is built with `createStore<S, A, E>(...)` (or event-free `createStateStore<S, A>(...)` returning `StateStore<S, A>` = `EkamStore<S, A, Nothing>`). No marker interfaces, no `SimpleEkamStore`, no `EffectHandler`, and no `NoCommand`/`NoEffect` types.
   The six verbs cover the entire authoring surface:
   - `on<ActionSubtype> { action -> ... }` (`StoreBuilder`) — exact concrete class matching; abstract/interface types and duplicate registrations fail fast at build time with the store name in the error message.
   - `onStart { ... }` (`StoreBuilder`) — runs once on store start (after synchronous state restoration) on the actor; kick off initial `task(...)` work here.
   - `observe(flow, name, mode, retry, onError) { value -> ... }` (`StoreBuilder`) — collects continuous `Flow<T>` tied to store scope (`ObserveMode.AlwaysActive` and `ObserveMode.WhileSubscribed`), routing emissions and `onError` callbacks through the single-writer actor.
   - `update { copy(...) }` (`HandlerScope` / `TaskScope`) — pure, synchronous state mutation guarded by `@EkamDsl` so callers cannot call `task(...)`, `emitEvent(...)`, or suspend implicitly inside `update`.
   - `task(key, mode, debounce, retry, onError) { ... }` (`HandlerScope`) — keyed async work (`TaskMode.Latest`, `Sequential`, `Drop`, `Concurrent`) with optional virtual-time `debounce`, `TaskRetryPolicy`, and actor-serialized `onError`. `TaskScope.update` and `TaskScope.emitEvent` route back through the single-writer actor via internal synthetic messages; `CancellationException` is always rethrown before retry or `onError`.
   - `emitEvent(event)` (`HandlerScope` / `TaskScope`) — bounded single-consumer ephemeral UI cue (snackbars, navigation, haptics only; dialogs, banners, and persistent errors belong in state).
2. **D3 — No public command generic.** The store contract is `EkamStore<S : Any, A : Any, E : Any>` with no `C` generic. Typed internal task descriptors, scheduler identity, concurrency modes, and diagnostics remain inside the engine.
3. **D4 — Single-writer FIFO actor with pure synchronous transitions.** `update { ... }` is always synchronous and pure on the store actor. Multiple `update` calls within a synchronous handler compose into one committed transition; async `TaskScope.update`, `TaskScope.emitEvent`, and `task(..., onError = ...)` messages route back through the bounded actor queue and verify task liveness (`taskJob.isActive`) under `stateLock` before committing, preventing stale or cancelled ghost writes.
4. **D5 — Extensible public `StoreEvent`.** The public runtime diagnostic event root (`StoreEvent`) is an open interface, not a sealed hierarchy, so new diagnostic events can be added without breaking downstream consumers.
5. **D6 — Runtime/wire separation & stream separation.**
   - `EkamStore.events: Flow<E>` is the bounded single-consumer ephemeral UI event stream.
   - `EkamStore.diagnostics: Flow<StoreEvent>` is the bounded single-consumer runtime diagnostic stream, distinct from the ADR-012 serialized tooling wire protocol (`:ekam-tooling`).
6. **D7 — Immutable injectable runtime configuration.** Use immutable, injectable `EkamRuntime` and `EkamStoreConfig`. No mandatory mutable process-global configuration API.
7. **D8 — Separate retry policies.** `TaskRetryPolicy` (for one-shot `task(...)` work) and `ObserveRetryPolicy` (for continuous `observe(...)` streams) remain separate policies because their lifecycles and failure semantics differ.
8. **D9 — Platform-neutral persistence & Android hosting.**
   - Core (`:ekam-core`) stays pure JVM / Android-free and exposes platform-neutral `StatePersistence<S>` / `StateSaver<S>`.
   - `:ekam-android` owns `SavedStateHandle.persist(...)` and `CollectEvents(events) { ... }` (`repeatOnLifecycle(Lifecycle.State.STARTED)`).
   - Android hosting standardizes on **Standalone Store + Thin ViewModel** (no `EkamViewModel` base class): a pure-JVM `@Inject`-able store factory with `fun create(scope: CoroutineScope)` hosted by a ~15-line `ViewModel` that owns `viewModelScope`, exposes `state` & `events`, forwards `onAction`, and calls `store.close()` in `onCleared()`.

## Observability surface distinction

Ekam intentionally exposes three distinct observation contracts:

1. **`StoreObserver`:** runtime-wide, ordered, bounded asynchronous fan-out to each registered observer for cross-cutting analytics, crash breadcrumbs, and tooling adapters. Lifecycle callbacks (`onStoreCreated`, `onStoreClosed`) are synchronous and exception-isolated; transition/task/observe/persistence callbacks run on the bounded asynchronous observer queue and increment `droppedObserverNotificationCount` on saturation.
2. **`EkamStore.diagnostics: Flow<StoreEvent>`:** a per-store bounded single-consumer runtime diagnostic flow.
3. **`EkamStore.events: Flow<E>`:** a per-store bounded single-consumer UI event flow (separate from diagnostics and tooling wire envelopes).
4. **Tooling protocol (`:ekam-tooling`):** versioned serialized wire envelopes produced by an adapter from `StoreObserver` / `StoreEvent` (ADR-012).

## Ratified runtime semantics

1. **Exact-class handler matching:** `on<SubAction>` registers an exact concrete `Class<out A>`. Abstract classes and interfaces are rejected at build time with `IllegalArgumentException` naming the store and type. Duplicate registration of the same concrete class fails fast at build time with `IllegalArgumentException` naming the store. Missing handlers follow `EkamStoreConfig.failOnUnhandledAction`.
2. **Action acknowledgement:** `dispatch(action): Boolean` is a non-blocking queue-acceptance sink (`false` when full or closed; emits `ActionDroppedEvent` on saturation). `send(action)` suspends until the action has been processed and its synchronous transition committed on the actor, or throws on failure/cancellation/closure. Neither waits for async `task(...)` work launched by the handler.
3. **Task admission & ghost-write protection:**
   - `TaskMode.Latest` cancels any active task with the same key and verifies `taskJob.isActive` inside `stateLock` before committing `TaskScope.update`, `TaskScope.emitEvent`, or `onError`. Admission release occurs inside `stateLock` only after the liveness check passes, so a superseded task can never ghost-write via `onError` and a failing task's `onError` can legitimately schedule a recovery task under the same key.
   - `TaskMode.Drop` tracks active admission by `key -> taskId` (`putIfAbsent` / conditional `remove(key, taskId)`). Admission is released atomically inside `stateLock` right before executing `onError`, allowing `onError` to schedule a recovery task under the same key without the failing task's `finally` block releasing the new task's lock.
   - `TaskMode.Sequential` synchronizes per-key lane lookup, liveness verification, lazy worker creation, `invokeOnCompletion` cleanup, and `trySend` under a single lock so a completing worker can never strand a newly enqueued task on a closed channel.
   - `CancellationException` is always rethrown from `debounce`, task bodies, retries, and `observe` streams—never swallowed, retried, or passed to `onError`.
4. **Observed stream error delivery:** `observe(..., onError = ...)` suspends on `queue.send(...)` + acknowledgement so error recovery is never silently dropped under actor queue backpressure while respecting cancellation and store closure.
5. **Startup & shutdown ordering:** `persistence.restore(initialState)` runs synchronously before `createStore` returns; `onStart` runs on the actor before subsequent dispatched actions; `observe(...)` streams launch after startup enqueue. On `close()` / `closeAndJoin()`, actor/event/sequential channels close, then persistence and observer queues drain before `onStoreClosed` and `onClose` execute.
6. **Child composition:** Native composition via `observe(child.state)`, `observe(child.events)`, and `onClose = { child.close() }` (ADR-013).
7. **Time travel:** Capture, replay, and restoration live strictly in `:ekam-tooling`, never in `:ekam-core`.

## Consequences

- One 6-verb authoring model serves simple screens and complex workflows alike.
- `@EkamDsl` catches accidental side effects inside `update { ... }` at compile time.
- Standalone stores are 100% pure JVM and testable with `StoreTestHarness` (`store.test(this)`) under `runTest` virtual time.
- Stable package publication remains a separate project-owner release decision after all release gates pass.

## Alternatives considered

- Retain Tier-1 (`SimpleEkamStore`) vs Tier-2 (`EkamStore` + `EffectHandler`) split: rejected due to migration cliff and duplicated concepts.
- Keep public `C` command generic and marker interfaces (`EkamState`, `EkamIntent`, `EkamEffect`): rejected as unnecessary boilerplate that hurts onboarding and LLM code generation.
- Provide an `EkamViewModel` base class: rejected in favor of pure-JVM Standalone Stores + thin 15-line ViewModels.
- Permit suspending or impure `update { ... }` blocks: rejected to preserve deterministic single-writer actor transitions.

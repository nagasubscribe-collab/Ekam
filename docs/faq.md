# Ekam MVI 1.0 — Frequently Asked Questions

This FAQ describes the Ekam 1.0 **Unified 6-Verb MVI DSL** on `main`. Previously published prototype artifacts and their `SimpleEkamStore` / `EffectHandler` / marker-interface APIs are superseded and removed.

## Fundamentals

### What is an Ekam store?

An `EkamStore<State, Action, Event>` owns immutable state (`StateFlow<State>`), accepts typed actions (`dispatch`/`send`), executes synchronous handlers on a single-writer FIFO actor, emits bounded ephemeral UI events (`Flow<Event>`), manages keyed asynchronous `task(...)` work, and collects continuous `observe(...)` streams. Create one with `createStore<S, A, E>(...)` or event-free `createStateStore<S, A>(...)` (returning `StateStore<S, A>`).

### How is a store different from a ViewModel?

A store is a pure-JVM, Android-free state machine (`class SearchStore @Inject constructor(...)` with `fun create(scope: CoroutineScope)`). A `ViewModel` is a thin ~15-line Android lifecycle shell that passes `viewModelScope`, wires `SavedStateHandle.persist(...)`, forwards `onAction`, and calls `store.close()` in `onCleared()`. There is no `EkamViewModel` base class.

### Do I need a store for every UI detail?

No. Use Compose `remember` for purely visual local state (text-field focus, expanded animation). Use an Ekam store when state or behavior needs typed transitions, async concurrency policies, persistence, reusable composition, or deterministic unit tests.

### Do I need Hilt?

No. `:ekam-core` has zero DI dependency—manual construction and Koin work out of the box. The optional `:ekam-hilt` module provides singleton `EkamPlatform`, `EkamRuntime`, platform port bindings, and `StoreObserver`/`EkamNetworkInterceptor` multibindings for Hilt apps.

## The 6-Verb DSL (`@EkamDsl`)

### What are the 6 verbs?

1. `on<ActionSubtype> { action -> ... }` — exact concrete action handler (synchronous).
2. `onStart { ... }` — runs once on store start (after synchronous state restoration).
3. `observe(flow, name, mode, retry, onError) { value -> ... }` — continuous `Flow` collection tied to store scope.
4. `update { copy(...) }` — pure, synchronous state mutation guarded by `@EkamDsl`.
5. `task(key, mode, debounce, retry, onError) { ... }` — keyed async work (`TaskMode.Latest`, `Sequential`, `Drop`, `Concurrent`) whose `TaskScope.update` and `TaskScope.emitEvent` route back through the actor.
6. `emitEvent(event)` — bounded single-consumer ephemeral UI cue.

### What belongs in state versus `emitEvent`?

Put durable UI information in state (loading, selected filters, form errors, dialogs, banners, loaded data). Use `emitEvent(...)` strictly for transient one-shot cues such as snackbars, navigation triggers, or haptics. Collect `viewModel.events` once per route with `CollectEvents(viewModel.events)` from `:ekam-android`.

### Can an `on<Action>` handler or `update { ... }` block perform I/O or suspend?

No. `on<Action>` handlers are synchronous and `update { ... }` is pure and guarded by `@EkamDsl` (calling `task(...)` or `emitEvent(...)` implicitly inside `update` fails to compile). Put all I/O, suspension, `debounce`, and retries inside `task(...)`.

### Which `TaskMode` should I choose?

- `TaskMode.Latest`: newer same-key work cancels older work and prevents superseded ghost writes (search, refresh).
- `TaskMode.Drop`: ignore duplicate work while the key is active (checkout submit, pagination trigger).
- `TaskMode.Sequential`: queue same-key work in FIFO order on a synchronized lane (ordered writes).
- `TaskMode.Concurrent`: allow same-key work to run in parallel (independent reads/uploads).

### What does `send()` wait for vs `dispatch()`?

`dispatch(action)` returns a `Boolean` immediately indicating queue acceptance only (never waits for execution). `send(action)` suspends until the action's synchronous transition commits on the actor (or throws on closure/cancellation/handler failure). Neither waits for asynchronous `task(...)` work or UI event collection.

### How do retries and cancellation work?

`TaskRetryPolicy` (for `task`) and `ObserveRetryPolicy` (for `observe`) are opt-in, bounded, and separate. `CancellationException` always propagates—it is never swallowed, retried, or passed to `onError`.

## Lifecycle, persistence, and composition

### How do I persist state across process death?

Implement platform-neutral `StateSaver<State>` in `:ekam-core`, then bridge it in your thin `ViewModel` via `savedStateHandle.persist(saver, prefix = ...)` from `:ekam-android`. Restore runs synchronously before `onStart`; writes run asynchronously on `runtime.dispatchers.io` via a conflated queue.

### How do child stores work?

Compose child stores natively using `observe(child.state)`, `observe(child.events)`, and `onClose = { child.close() }` for owned children (omit `child.close()` for borrowed/shared children), per ADR-013.

### Does time travel change live application state?

No. Inspector and time-travel features are opt-in via `:ekam-tooling`. Scrubbing updates only the inspector's historical projection—never live `EkamStore.state`.

## Platform, testing, and distribution

### Does `:ekam-core` depend on Android, Compose, Hilt, or tooling?

No. `:ekam-core` is pure JVM and depends only on Kotlin coroutines.

### How should I test a feature?

Test your standalone store directly on the JVM with `StoreTestHarness` (`store.test(this)`), `TestClock`, and `TestEkamDispatchers(StandardTestDispatcher(testScheduler))`. Cover state updates, `TaskMode`, virtual-time `debounce`, retries, cancellation, `observe`, events, persistence, and shutdown. Add Robolectric/Compose UI tests only for Android/UI integration.

### Where should I start?

Start with [Ekam 1.0 Getting Started](ekam-1.0.md), [Core Concepts](core-concepts.md), and [Tutorial 1](tutorials/01-first-feature.md). For AI coding agents, see `AGENTS.md` and the [LLM Feature Playbook](llm/FEATURE_PLAYBOOK.md).

### Is 1.0.0 released?

Stable 1.0.0 package publication is pending explicit project-owner approval after all release gates complete. Use the checked-out source revision for development and validation.

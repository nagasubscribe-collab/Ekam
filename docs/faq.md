# Ekam MVI 1.0 — Frequently Asked Questions

This FAQ describes the first production Ekam 1.0 API, now available on `main`. Previously published prototype artifacts and their command/reducer API are superseded; do not copy those examples into 1.0 applications.

## Fundamentals

### What is an Ekam store?

An `EkamStore<State, Intent, Effect>` owns immutable state, accepts typed intents, processes synchronous handlers serially, emits one-shot effects, and manages asynchronous tasks. The canonical authoring API is `ekamStore { on<Intent> { ... } }`. Stores without effects can use the effect-free two-generic factory.

### How is a store different from a ViewModel?

A ViewModel is an Android lifecycle owner that can create and close a store. The core store itself is platform-neutral. Android lifecycle and SavedStateHandle integration live in `:ekam-android`.

### Do I need a store for every UI detail?

No. Use Compose `remember` for ephemeral view-local state. Use an Ekam store when state or behavior needs a typed transition boundary, asynchronous work, concurrency policy, persistence, reusable composition, or deterministic tests.

### Do I need Hilt?

No. Core and platform APIs can be wired manually. The optional `:ekam-hilt` module provides Android DI integration and multibindings for observers and network interceptors.

## State, handlers, effects, and tasks

### What belongs in state versus an effect?

Put durable UI information in state (loading, selected filters, form errors, loaded data). Use effects for transient actions such as navigation, snackbars, or haptics. Effects use a bounded single-consumer stream: multiple collectors compete for events, so install one lifecycle-aware collector.

### Can a handler perform I/O or suspend?

No. An `on<Intent>` handler is synchronous. Use `runAsync(key, policy) { ... }` for repository calls and other suspending work, then send a typed result intent back through the store.

### Which concurrency policy should I choose?

- `Latest`: newer work with the same key cancels older work (search/type-ahead).
- `Drop`: ignore duplicate work while the key is active (submit/load-more).
- `Sequential`: queue same-key work in FIFO order (ordered writes).
- `Concurrent`: allow same-key work to run in parallel (independent requests).

Choose stable keys that represent the operation's concurrency domain.

### What does `send()` wait for?

`send(intent)` waits until the synchronous state transition commits or reports failure, cancellation, or store closure. It does not wait for asynchronous tasks or effect delivery. `dispatch(intent)` reports queue acceptance only. These semantics are ratified in ADR-014.

### How does retry work?

Configure retry for a task only when repeating the operation is safe. Task retry and event-source retry are separate policies. Cancellation must propagate; it is not a recoverable failure.

## Lifecycle, persistence, and composition

### How do I persist state?

Core defines the platform-neutral `StatePersistence<State>` contract. Android SavedStateHandle integration is provided by `:ekam-android`. Persist compact, durable user input and restore it before normal work begins; do not treat saved state as a database for large result sets.

### Do my state or domain models need `@Serializable` or `@Parcelize`?

No. Ekam's `StateSaver<State>` persists compact primitive key-value maps into `SavedStateHandle` (ADR-004), so `EkamState` and `domain` models stay pure Kotlin and R8-safe without `@Serializable` or `@Parcelize`. If you use `kotlinx.serialization`, Moshi, or another JSON library for REST APIs, annotate only **`data`-layer DTOs** and map them into pure `domain` models (see `samples/weather-app` for a 4-layer `domain` / `data` / `presentation` / `ui` example).

### How do child stores work?

Child-store composition explicitly defines state projection, intent routing, effect mapping, ownership, cancellation, failure isolation, and close semantics. Choose owned or borrowed lifecycle behavior deliberately and test attach/detach and parent-close races.

### Does time travel change live application state?

No. Inspector and time-travel features are opt-in through `:ekam-tooling`. Scrubbing changes the tooling projection; it does not rewind the live `EkamStore.state`.

## Platform, testing, and distribution

### Does core depend on Android, Compose, Hilt, or tooling?

No. `:ekam-core` is platform-neutral. Android, platform services, Hilt, and optional tooling are separate modules. Keep vendor SDKs behind platform ports or dedicated adapters.

### How should I test a feature?

Use deterministic coroutine test dispatchers and test the store's state transitions, effects, task policies, cancellation, retry, queue behavior, persistence, and lifecycle. Add Compose/UI tests for user journeys where needed. Run the independent JVM and Android consumer smoke projects before release.

### Where should I start?

Start with the [Ekam 1.0 Getting Started guide](ekam-1.0.md), then read [Core Concepts](core-concepts.md) and [Tutorial 1](tutorials/01-first-feature.md). The [Feature Playbook](llm/FEATURE_PLAYBOOK.md) is the canonical blueprint for AI coding tools.

### Is 1.0.0 released?

The implementation has been merged after its required exact-candidate checks passed. The stable 1.0.0 release is still pending: complete the remaining release gates and obtain explicit project-owner approval before creating a release tag or publishing packages. Do not infer release readiness from historical prototype packages.

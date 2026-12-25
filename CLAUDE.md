# CLAUDE.md — Ekam MVI 1.0 Workspace Guide

Current `main` implements Ekam MVI **1.0** using the **Unified 6-Verb MVI DSL** for `com.ekam.mvi`. Stable publication remains a separate owner-approved release decision. Previously published prototype artifacts/examples are superseded; resolve APIs from the checked-out source.

## Mandatory rules

Follow [`AGENTS.md`](AGENTS.md) and read the relevant skill under `.agents/skills/`.

1. **Canonical store:** use `EkamStore<S, A, E>` via `createStore { ... }` (or `StateStore<S, A>` via `createStateStore { ... }` when no one-shot events are needed). Do not add the old four-generic store, marker interfaces (`EkamState`/`EkamIntent`/`EkamEffect`), public `EkamCommand`, `Reducer`, `EffectHandler`, `SimpleEkamStore`, `EkamViewModel`, or compatibility shims.
2. **6-verb `@EkamDsl`:** author stores exclusively with `on<Action>`, `onStart`, `observe`, `update`, `task`, and `emitEvent`.
3. **Pure synchronous `update { ... }`:** `@EkamDsl` forbids suspending or calling `task`/`emitEvent` inside `update`. Never perform I/O, launch coroutines, or read wall-clock time directly inside `on<Action>` or `update`.
4. **Actor-routed async work:** use `task(key, mode, debounce, retry, onError) { ... }` (`Latest`, `Sequential`, `Drop`, `Concurrent`). Inside `TaskScope`, `update { ... }` and `emitEvent(...)` route back through the single-writer actor; `CancellationException` always rethrows before retry or `onError`.
5. **Native composition & persistence:** compose child stores with `observe(child.state)`, `observe(child.events)`, and `onClose = { child.close() }`. Pass platform-neutral `StatePersistence<S>` (or `savedStateHandle.persist(saver)` from `:ekam-android`).
6. **Android hosting:** standardize on Standalone Store factory + Thin ViewModel (owning `viewModelScope`, exposing `state`/`events`/`onAction`, closing store in `onCleared()`) + `CollectEvents(viewModel.events)`.
7. **Immutable state:** use immutable data classes/read-only snapshots. Verify declarations before using helpers such as `Loadable<T>` and `PagedState<T>`.

## Application architecture placement

- **Domain/use cases:** authoritative business policies, calculations, eligibility, and workflows that must remain correct across screens or entry points.
- **Repositories/data:** network, database, persistence, caching, SDK integration, and external-model mapping.
- **Ekam feature stores:** handle actions, coordinate tracked tasks/observations, and map outcomes into feature state/events; do not make stores the default home for reusable business policy.
- **UI:** rendering, formatting, focus, animation, and screen-local interaction.
- A simple screen-local guard (for example, rejecting a blank search field) may stay in a store. Extract meaningful business rules when reusable, independently testable, or correctness-critical; do not create a use case for every trivial operation.

## Mandatory rules (continued)

8. **Platform ports:** feature modules must not import vendor SDKs; consume platform contracts and keep vendor adapters in the host application.
9. **Observability:** `StoreObserver` notifications are bounded asynchronous fan-out; `EkamStore.events` (UI events) and `EkamStore.diagnostics` (runtime `StoreEvent`s) are bounded single-consumer streams. Lifecycle callbacks are synchronous. Tooling wire protocol is separate.
10. **AI safety:** `:ekam-ai-api` is provider-neutral. It enforces explicit external source/trace consent, bounds context, and returns proposal artifacts. It does not redact secrets, collect context, provide SDK adapters, run compiler/tests, or write files. Host owns these operations and requires review plus validation.

## Essential commands

```bash
./gradlew :ekam-core:test :ekam-flow-model:test :ekam-ai-api:test :ekam-tooling:test :ekam-lint:test :studio:desktop:test
./gradlew :ekam-platform:testDebugUnitTest :ekam-hilt:testDebugUnitTest :ekam-android:testDebugUnitTest :ekam-testing:testDebugUnitTest :app:testDebugUnitTest
./gradlew -p samples/todo-app :app:testDebugUnitTest :app:assembleDebug
./gradlew -p samples/weather-app :app:testDebugUnitTest :app:assembleDebug
```

Check current task names/build files if they differ. Do not report commands as run unless actually executed.

## Deep references
- [`AGENTS.md`](AGENTS.md) — engineering invariants, 6-verb quick reference, and verification
- [Feature engineering skill](.agents/skills/ekam-feature-engineering/SKILL.md)
- [Runtime debugging skill](.agents/skills/ekam-runtime-debugging/SKILL.md)
- [Architecture review skill](.agents/skills/ekam-architecture-review/SKILL.md)
- [Feature playbook](docs/llm/FEATURE_PLAYBOOK.md)
- [Anti-patterns](docs/llm/ANTI_PATTERNS.md)
- [AI knowledge index](docs/ai/KNOWLEDGE_BASE.md)
- [ADR-014](feature/adrs/ADR-014-ekam-1.0-architecture-ratification.md)
- [Testing cookbook](docs/testing/cookbook.md)

# CLAUDE.md — Ekam MVI 1.0 Workspace Guide

This repository contains Ekam MVI **1.0**, the first production architecture for `com.ekam.mvi`, merged into `main` through PR #58. The stable 1.0.0 release is not yet published. Previously published prototype artifacts and examples are superseded and are not the current API.

## Mandatory rules

Follow [`AGENTS.md`](AGENTS.md) on every edit. Key invariants:

1. **One canonical store API:** use `EkamStore<S, I, E>` / `StateStore<S, I, E>` and `ekamStore { ... }`. Do not add the old four-generic store, public `EkamCommand`, `Reducer`, or `EffectHandler` APIs.
2. **Pure synchronous handlers:** `on<Intent> { ... }` executes synchronously. Make at most one `reduce { ... }` call per intent handler; compose all state changes in that transform. Never perform I/O, suspend, launch coroutines, or read wall-clock time in a handler.
3. **Typed asynchronous tasks:** use `runAsync(key, policy, retryPolicy, onFailure) { ... }` for I/O and suspension. Send typed result intents with `send(...)`. Choose `Latest`, `Sequential`, `Drop`, or `Concurrent` according to business semantics.
4. **Progressive configuration DSL:** register streams with `source(...)`, platform-neutral persistence with `persist(port)`, child composition with `child(...)`, and synchronous startup hooks with `onStart { ... }`.
5. **Immutable state:** use immutable data classes and read-only collection snapshots. `Loadable<T>` and `PagedState<T>` are the standard loading/pagination primitives.
6. **Platform ports only:** feature modules must not import vendor SDKs (Firebase, LaunchDarkly, Sentry, or OkHttp). Consume `:ekam-platform` ports; keep vendor adapters in the host application.
7. **Observability boundaries:** `StoreObserver` is asynchronous multi-observer diagnostics; `EkamStore.events` is a bounded single-consumer stream. The tooling wire protocol is a separate contract.

## Essential commands

```bash
# Core and JVM tests
./gradlew :ekam-core:test :ekam-flow-model:test :ekam-ai-api:test :ekam-tooling:test

# Android integrations and Showcase tests
./gradlew :ekam-platform:testDebugUnitTest :ekam-hilt:testDebugUnitTest :ekam-android:testDebugUnitTest :app:testDebugUnitTest

# Assemble the Showcase APK
./gradlew :app:assembleDebug

# Standalone Todo sample
./gradlew -p samples/todo-app :app:testDebugUnitTest :app:assembleDebug
```

## Deep references

- [`AGENTS.md`](AGENTS.md) — engineering invariants and verification rules
- [`docs/llm/FEATURE_PLAYBOOK.md`](docs/llm/FEATURE_PLAYBOOK.md) — canonical feature template
- [`docs/llm/ANTI_PATTERNS.md`](docs/llm/ANTI_PATTERNS.md) — current API anti-patterns
- [`docs/ai/KNOWLEDGE_BASE.md`](docs/ai/KNOWLEDGE_BASE.md) — AI retrieval index and source-of-truth map
- [`feature/adrs/ADR-014-ekam-1.0-architecture-ratification.md`](feature/adrs/ADR-014-ekam-1.0-architecture-ratification.md) — ratified public architecture and lifecycle semantics
- [`docs/tutorials/04-testing-pyramid.md`](docs/tutorials/04-testing-pyramid.md) — deterministic store and Android tests
- [`docs/tutorials/05-customizing-platform-ports.md`](docs/tutorials/05-customizing-platform-ports.md) — platform adapters and runtime observers

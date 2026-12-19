# CLAUDE.md — Ekam MVI 1.0 Workspace Guide

Current `main` implements Ekam MVI **1.0** for `com.ekam.mvi`. Stable publication remains a separate owner-approved release decision. Previously published prototype artifacts/examples are superseded; resolve APIs from the checked-out source.

## Mandatory rules

Follow [`AGENTS.md`](AGENTS.md) and read the relevant skill under `.agents/skills/`.

1. **Canonical store:** use `EkamStore<S, I, E>` / `StateStore<S, I, E>` and `ekamStore { on<Intent> { ... } }`. Do not add the old four-generic store, public `EkamCommand`, `Reducer`, `EffectHandler`, or compatibility shims.
2. **Pure synchronous handlers:** compose state changes into one logical `reduce { ... }` transition. Never perform I/O, suspend, launch coroutines, or read wall-clock time in a handler.
3. **Tracked async work:** use `runAsync(key, policy, retryPolicy, onFailure) { ... }`; send typed result intents with `send(...)`. Choose `Latest`, `Sequential`, `Drop`, or `Concurrent` by business semantics and stable key.
4. **Progressive DSL:** use `source(...)`, platform-neutral `persist(port)`, `child(...)`, and synchronous `onStart { ... }`; verify exact overloads/lifecycle in source.
5. **Immutable state:** use immutable data classes/read-only snapshots. Verify declarations before using helpers such as `Loadable<T>` and `PagedState<T>`.
6. **Business logic placement:** - **Domain/use cases own business meaning:** authoritative policies, calculations, eligibility, and workflows that must remain correct across screens or entry points.
   - **Repositories/data own data access:** network, database, persistence, caching, SDK integration, and external-model mapping.
   - **Ekam feature stores own orchestration:** handle intents, coordinate tracked work, and map outcomes into feature state/effects; do not make stores the default home for reusable business policy.
   - **UI owns presentation:** rendering, formatting, focus, animation, and screen-local interaction.
   - A simple screen-local guard (for example, rejecting a blank search field) may stay in a store. Extract meaningful business rules when they are reusable, independently testable, or correctness-critical; do not create a use case for every trivial operation.
6. **Platform ports:** feature modules must not import vendor SDKs; consume platform contracts and keep vendor adapters in the host application.
7. **Observability:** `StoreObserver` notifications are bounded asynchronous fan-out; `EkamStore.events` is bounded single-consumer. Lifecycle callbacks are synchronous. Tooling wire protocol is separate.
8. **AI safety:** `:ekam-ai-api` is provider-neutral. It enforces explicit external source/trace consent, bounds context, and returns proposal artifacts. It does not redact secrets, collect context, provide SDK adapters, run compiler/tests, or write files. Host owns these operations and requires review plus validation.

## Essential commands

```bash
./gradlew :ekam-core:test :ekam-flow-model:test :ekam-ai-api:test :ekam-tooling:test
./gradlew :ekam-platform:testDebugUnitTest :ekam-hilt:testDebugUnitTest :ekam-android:testDebugUnitTest :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew -p samples/todo-app :app:testDebugUnitTest :app:assembleDebug
```

Check current task names/build files if they differ. Do not report commands as run unless actually executed.

## Deep references
- [`AGENTS.md`](AGENTS.md) — engineering invariants and verification
- [Feature engineering skill](.agents/skills/ekam-feature-engineering/SKILL.md)
- [Runtime debugging skill](.agents/skills/ekam-runtime-debugging/SKILL.md)
- [Architecture review skill](.agents/skills/ekam-architecture-review/SKILL.md)
- [Feature playbook](docs/llm/FEATURE_PLAYBOOK.md)
- [Anti-patterns](docs/llm/ANTI_PATTERNS.md)
- [AI knowledge index](docs/ai/KNOWLEDGE_BASE.md)
- [ADR-014](feature/adrs/ADR-014-ekam-1.0-architecture-ratification.md)
- [Testing cookbook](docs/testing/cookbook.md)

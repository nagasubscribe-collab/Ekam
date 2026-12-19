---
name: ekam-feature-engineering
description: Design, implement, test, and review Ekam MVI features using the current main-branch API and accepted architecture.
---

# Ekam feature engineering

Use for feature modules, store contracts, reducers, effects, async tasks, event sources, child stores, persistence, platform adapters, and Compose integration.

## Establish source truth
1. Read `AGENTS.md`, this skill, accepted ADRs, module build files, and actual source declarations.
2. Record the checked-out commit SHA. Current main implements Ekam MVI 1.0; a branch or prompt naming another version does not prove that API exists.
3. Resolve public signatures from source and executable tests. Treat examples and generated AI context as secondary.
4. Identify the correct module: core, platform/Android adapter, consumer, tooling, or standalone AI API.
5. Surface conflicts; never invent a compromise or missing signature.

## Module boundaries
- `:ekam-core`: Kotlin/JVM store contract/DSL, serialized runtime, tasks, sources, observers, child composition, platform-neutral persistence.
- `:ekam-platform`: Android platform services/default adapters and runtime conversion helpers.
- `:ekam-android`: ViewModel/lifecycle/Compose helpers, SavedStateHandle persistence bridge, navigation adapter.
- `:ekam-hilt`: optional Hilt bindings and multibindings.
- `:ekam-testing`: test harness, dispatchers/clock, fakes, UI test helpers.
- `:ekam-tooling` / `:ekam-flow-model`: optional inspector/protocol/time-travel projection and graph model.
- `:studio:desktop`: optional desktop inspector.
- `:ekam-ai-api`: standalone provider-neutral AI contracts/prompt catalog; no store-runtime dependency or provider SDK.
- `:ekam-lint`, `:ekam-bom`, `:ekam-catalog`: lint and distribution metadata.

Verify `settings.gradle.kts` and build files before relying on this inventory. Core must remain independent of Android, Compose, Hilt, Studio, tooling, vendor SDKs, and LLM providers.

## Application architecture placement
- Domain/use cases own authoritative business rules, calculations, eligibility, and workflows that must remain consistent across entry points.
- Repositories/data implementations own network/database access, persistence, caching, SDK integration, and external-model mapping.
- Feature stores handle intents, tracked async orchestration, loading/error state, and mapping outcomes to immutable state/effects.
- UI owns rendering and presentation-only interaction. Simple local guards (for example, an empty search query) may remain in the store.
- Extract domain behavior when meaningful, reusable, independently testable, or correctness-critical; do not wrap every repository call in a use-case class.

## Canonical store model
- Use `EkamStore<S, I, E>` / `StateStore<S, I, E>` and `ekamStore { on<Intent> { ... } }`.
- Do not reintroduce the superseded four-generic store, public `EkamCommand`, `Reducer`, or `EffectHandler`; do not add compatibility shims.
- Keep state immutable. Intents represent actions/results; effects represent transient one-shot UI actions.
- Handlers are synchronous and pure. Compose state changes into one logical `reduce { ... }` transition.
- Put suspension/I/O in tracked `runAsync(key, policy, retryPolicy, onFailure) { ... }` tasks; return through typed result intents with `send(...)`.
- Choose stable task keys and explicit `Latest`, `Sequential`, `Drop`, or `Concurrent` policies by business semantics.
- Retry only safe-to-repeat operations. Task retry and event-source retry are separate.
- Use `source(...)`, `persist(...)`, `child(...)`, and `onStart { ... }` only with signatures verified in source.
- Use immutable/injected `EkamRuntime` / `EkamStoreConfig`; no mandatory mutable global configuration.

## Runtime contracts
- `dispatch(intent)` reports bounded queue acceptance; `send(intent)` waits for synchronous transition commit/failure. Neither waits for effects or async tasks.
- `StoreObserver` transition/task/persistence notifications use ordered bounded asynchronous fan-out; saturation can drop diagnostics and is accounted for. Lifecycle callbacks are synchronous and exception-isolated.
- `EkamStore.events` is bounded and single-consumer, not broadcast.
- Runtime event objects and serialized tooling protocol envelopes are separate.
- Core persistence uses `StatePersistence<S>`; Android SavedStateHandle support belongs in `:ekam-android`. Restore precedes exposure; writes are asynchronous/conflated.
- Child connections define state/effect mapping and `OWNED` / `BORROWED` ownership. Parent shutdown closes owned children and detaches borrowed children.

## Implementation and verification
1. Add a deterministic test proving behavior and API.
2. Test generic inference, visibility, overload/JVM erasure, and DSL ergonomics.
3. Test ordering, atomicity, cancellation, exception isolation, retry bounds, queue saturation, ownership, persistence, and shutdown as relevant.
4. Add a consumer example; do not rely on test-only prototypes.
5. Run focused module tests, then relevant JVM/Android/Showcase/Todo/Studio/architecture/performance checks.
6. Compile documentation examples or cover them with executable tests.
7. Verify CI on the exact head SHA. Queued workflows and older green runs are not proof.

## AI-assisted changes
Treat model output as untrusted proposal data. Redact secrets/sensitive fields before constructing context; explicit consent is separately required for external source and raw/redacted trace uploads. `:ekam-ai-api` bounds context and enforces consent, but does not redact, collect project context, supply providers, or write files. Review artifacts and validate with host compiler/tests before application.

## Completion report
State exact revision, files changed, API/ADR impact, commands actually run, results, CI URL/head SHA, and remaining limitations. Never claim compilation or tests passed without observed evidence.

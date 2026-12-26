# Ekam 1.0 architecture overview

Ekam separates the serialized state runtime from Android integration, dependency injection, test utilities, and optional developer tooling. The module graph is intentionally layered: `:ekam-core` has no Android, Compose, Hilt, desktop, or tooling dependency.

## Module responsibilities

| Module | Actual role | Dependency notes |
|---|---|---|
| `:ekam-core` | Pure-JVM Unified 6-Verb MVI DSL (`@EkamDsl`), single-writer FIFO actor, keyed `task(...)` scheduler (`TaskMode`, `debounce`, `TaskRetryPolicy`), `observe(...)` (`ObserveMode`, `ObserveRetryPolicy`), `StoreObserver`, platform-neutral `StatePersistence` | Foundation module; depends on Kotlin coroutines only. |
| `:ekam-platform` | Optional Android-backed platform service ports/default adapters, `ComposeEkamNavigator`, `LocalEkamPlatform`, and runtime conversion helpers | Android library; exposes `:ekam-core`. |
| `:ekam-android` | Lightweight Android/Compose MVI host (`CollectEvents`, `collectState()`, `SavedStateHandle.persist(...)`, `RenderLoadable`) | Android library; exposes `:ekam-core` only (independent of `:ekam-platform`). Publishes the custom Lint artifact. |
| `:ekam-hilt` | Hilt bindings for `EkamPlatform`, `EkamRuntime`, platform ports, and `StoreObserver`/`EkamNetworkInterceptor` multibindings | Optional Android library; depends on platform. |
| `:ekam-testing` | `StoreTestHarness` (`store.test(this)`), `TestClock`, `TestEkamDispatchers`, platform fakes, `EkamComposeRobot` | Test support module; exposes core, platform, and Android test APIs. |
| `:ekam-tooling` | Opt-in inspector observer/registry, ADR-012 wire protocol, strict-mode validation, read-only time-travel projection | Kotlin/JVM module; depends on core. |
| `:ekam-flow-model` | Flow/graph model used by developer tooling | Depends on core and tooling; never a dependency of core. |
| `:studio:desktop` | Standalone Compose Desktop inspector | Depends on tooling; not pulled into Android consumers. |
| `:ekam-ai-api` | Provider-neutral AI-facing API/contracts and prompt catalog | Standalone Kotlin/JVM module; no runtime coupling. |
| `:ekam-lint` | Custom Android Lint detector (`EkamStoreCreatedInComposable` for `createStore`/`createStateStore`) | Packaged into `:ekam-android` via `lintPublish`. |
| `:ekam-bom`, `:ekam-catalog` | Dependency alignment and version-catalog publication metadata | Distribution metadata, not runtime layers. |

The repository also includes feature modules, the Showcase app, the standalone Todo sample (`samples/todo-app`), and the standalone Weather sample (`samples/weather-app`).

## Actual module dependency boundaries

Solid arrows indicate project dependencies; dotted arrows indicate test-only or packaging/host relationships.

~~~mermaid
flowchart TB
  subgraph Consumers["Application and feature consumers"]
    App["app / Showcase"]
    RoastOps["feature:roastops"]
    InspectorFeature["feature:inspector"]
    OtherFeatures["feature:lab / feature:adrs"]
    Samples["samples/todo-app & samples/weather-app"]
  end

  subgraph AndroidLayer["Android integration"]
    Android[":ekam-android"]
    Platform[":ekam-platform"]
    Hilt[":ekam-hilt"]
    Testing[":ekam-testing"]
    Lint[":ekam-lint"]
  end

  subgraph KotlinLayer["Kotlin/JVM runtime"]
    Core[":ekam-core"]
    Tooling[":ekam-tooling"]
    Flow[":ekam-flow-model"]
    AI[":ekam-ai-api"]
  end

  Studio[":studio:desktop"]
  Metadata[":ekam-bom / :ekam-catalog"]

  App --> RoastOps
  App --> InspectorFeature
  App --> OtherFeatures
  App --> Core
  App --> Android
  App --> Platform
  App -. opt-in .-> Tooling
  RoastOps --> Core
  InspectorFeature --> Core
  InspectorFeature --> Flow
  InspectorFeature --> Tooling
  Samples --> Android
  Platform --> Core
  Android --> Core
  Hilt --> Platform
  Testing -. test support .-> Android
  Testing -. test support .-> Platform
  Testing -. test support .-> Core
  Tooling --> Core
  Flow --> Tooling
  Flow --> Core
  Studio --> Tooling
  Android -. lintPublish .-> Lint
  App -. dependency alignment .-> Metadata
~~~

**Important:** `:ekam-core` never depends on `:ekam-platform`, `:ekam-android`, `:ekam-hilt`, `:ekam-testing`, `:ekam-tooling`, Studio, or vendor SDKs. Tooling plugs in exclusively via `StoreObserver`.

## Runtime path

1. A UI or feature calls `store.dispatch(action)` (non-blocking sink returning `Boolean`) or `store.send(action)` (suspending until synchronous commit).
2. The single-writer FIFO actor runs the exact concrete `on<Action>` handler (verified at build time against duplicates and abstract/interface types).
3. Inside `HandlerScope` (`@EkamDsl`), the handler mutates immutable state via pure synchronous `update { copy(...) }`, optionally emits ephemeral cues via `emitEvent(...)`, and optionally schedules keyed async work via `task(key, mode, debounce, retry, onError) { ... }`.
4. Continuous streams registered with `observe(flow, name, mode, retry, onError)` also route emissions and errors through the single-writer actor.
5. Inside `task(...)`, `TaskScope.update` and `TaskScope.emitEvent` send internal messages back through the actor, verifying task liveness under `stateLock` before committing so cancelled/superseded tasks can never ghost-write.
6. UI collects `state: StateFlow<S>` with `collectAsStateWithLifecycle()` and collects `events: Flow<E>` once with `CollectEvents(viewModel.events)`.
7. Optional `StoreObserver`s receive ordered notifications on a bounded asynchronous queue; `store.diagnostics: Flow<StoreEvent>` exposes per-store runtime diagnostics separately from `store.events`.

## Correctness and ownership boundaries

- **Core owns runtime correctness:** actor serialization, `@EkamDsl` guardrails, keyed task concurrency, cancellation propagation, bounded queues, and platform-neutral persistence.
- **Domain/use cases own business meaning:** authoritative policies, calculations, eligibility, and workflows that must remain consistent across screens.
- **Standalone feature stores own orchestration:** handle actions, coordinate `task`/`observe` work, and map outcomes into immutable state and ephemeral events.
- **Repositories own data access:** HTTP, databases, caching, vendor SDKs, and DTO mapping.
- **Thin Android `ViewModel`s own platform lifecycle:** construct the standalone store on `viewModelScope`, wire `SavedStateHandle.persist(...)`, expose `state`/`events`, forward `onAction`, and call `store.close()` in `onCleared()`.
- **Tooling is opt-in and observational:** time-travel scrubbing updates only the inspector's historical projection, never live `store.state`.

## Learn next

- [Ekam 1.0 Getting Started](../ekam-1.0.md)
- [Production Android application structure](../guides/production-android-structure.md)
- [Lifecycle and concurrency](lifecycle-and-concurrency.md)
- [Testing cookbook](../testing/cookbook.md)
- [Troubleshooting](../troubleshooting.md)

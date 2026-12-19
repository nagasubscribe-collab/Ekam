# Ekam 1.0 architecture overview

Ekam separates the serialized state runtime from Android integration, dependency injection, test utilities, and optional developer tooling. The module graph is intentionally layered: the core has no Android, Compose, Hilt, desktop, or tooling dependency.

## Module responsibilities

| Module | Actual role | Dependency notes |
|---|---|---|
| `:ekam-core` | Kotlin/JVM store contract and DSL, serialized transitions, task policies, event sources, observers, child composition, platform-neutral persistence | Foundation module; depends on Kotlin coroutines only. |
| `:ekam-platform` | Android-backed platform service contracts/default adapters, runtime conversion helpers | Android library; exposes `:ekam-core`. Not a pure Kotlin module. |
| `:ekam-android` | ViewModel/lifecycle/Compose helpers, SavedStateHandle persistence bridge, navigation adapter | Android library; exposes core and platform. Publishes the custom Lint artifact. |
| `:ekam-hilt` | Hilt bindings and multibindings for platform/runtime observers/interceptors | Optional Android library; depends on platform. |
| `:ekam-testing` | Test harness, virtual clock/dispatchers, platform fakes, Compose test helpers | Test support module; exposes core, platform, and Android test APIs. |
| `:ekam-tooling` | Opt-in inspector observer/registry, protocol, strict-mode validation, time-travel projection | Kotlin/JVM module; depends on core. |
| `:ekam-flow-model` | Flow/graph model used by developer tooling | Depends on core and tooling; it is not a dependency of core. |
| `:studio:desktop` | Standalone Compose Desktop inspector | Depends on tooling; not pulled into ordinary Android consumers. |
| `:ekam-ai-api` | Provider-neutral AI-facing API/contracts | Standalone Kotlin/JVM module; no dependency on the store runtime. |
| `:ekam-lint` | Custom Android Lint detector | Packaged into the Android AAR through `lintPublish`; not an application runtime dependency. |
| `:ekam-bom`, `:ekam-catalog` | Dependency alignment and version-catalog publication metadata | Distribution metadata, not runtime layers. |

The application repository also contains feature modules, the Showcase app, and the standalone Todo consumer sample. These are consumers and examples, not dependencies required by Ekam core.

## Actual module dependency boundaries

The diagram below reflects the project dependencies declared in the Gradle module build files. Solid arrows mean a project dependency; dotted arrows indicate test-only or packaging/host relationships.

~~~mermaid
flowchart TB
  subgraph Consumers["Application and feature consumers"]
    App["app / Showcase"]
    RoastOps["feature:roastops"]
    InspectorFeature["feature:inspector"]
    OtherFeatures["feature:lab / feature:adrs"]
    Todo["Standalone Todo sample"]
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
  Todo --> Android
  Platform --> Core
  Android --> Platform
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

**Important:** `:ekam-core` does not depend on `:ekam-platform`, `:ekam-android`, `:ekam-hilt`, `:ekam-testing`, `:ekam-tooling`, Studio, or vendor SDKs. Tooling is installed through the core observer extension point; this preserves the optional boundary. The diagram intentionally shows the direction from an integration to the lower-level contract it consumes.

Gradle files and the CI architecture-boundary checks are the authority if this diagram and a future source change ever disagree.

## Runtime path

1. A UI or feature dispatches a typed intent to its store.
2. The core accepts it into a bounded intent queue. The serialized actor executes one matching handler at a time.
3. The handler commits immutable state through `reduce { ... }`, may enqueue a one-shot effect, and may schedule tracked work with `runAsync`.
4. A task executes suspendable work outside the transition handler and returns through a typed intent using `send(...)`.
5. The actor processes the result as another serialized transition.
6. State collectors observe the latest state. One lifecycle-aware collector handles the single-consumer effects stream.
7. Optional observers receive ordered notifications through a bounded background queue. Optional tooling projects approved diagnostics/snapshots for developer inspection.

## Correctness and ownership boundaries

- **Core owns runtime correctness:** serialization, state transitions, task tracking, cancellation, bounded queue semantics, child ownership, and persistence contracts.
- **The domain owns business meaning:** business policies, calculations, validation that must be consistent across entry points, and application workflows. These are ordinary application code, not Ekam runtime responsibilities.
- **Feature stores own orchestration:** translate intents into domain/repository calls, coordinate tracked work, and map outcomes into immutable UI state and transient effects. They should not become the authoritative home for cross-feature business rules.
- **Repositories own data access:** remote/local data sources, persistence, vendor SDK adapters, credentials, and mapping between external models and domain models.
- **Android integration owns platform lifecycle:** ViewModel, Compose collection, SavedStateHandle, and Android navigation adapters stay outside core.
- **DI is optional:** Hilt is an integration module; manual construction and other DI containers are valid.
- **Testing is a consumer:** test fixtures depend on the public modules they exercise; production core does not depend on test support.
- **Tooling is opt-in:** standard application runtime does not require Studio or the tooling protocol.
- **Time travel is observational:** scrubbing changes the inspector's historical projection, never the live store state or side effects.

## Learn next

- [Ekam 1.0 Getting Started](../ekam-1.0.md)
- [Production Android application structure](../guides/production-android-structure.md)
- [Lifecycle and concurrency](lifecycle-and-concurrency.md)
- [Testing cookbook](../testing/cookbook.md)
- [Troubleshooting](../troubleshooting.md)

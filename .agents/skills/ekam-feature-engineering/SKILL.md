---
name: ekam-feature-engineering
description: Design, implement, test, and review Ekam MVI features using the exact framework version and its accepted architecture.
---

# Ekam feature engineering

Use this skill whenever creating or changing an Ekam feature, store, reducer, task, effect, persistence adapter, or Compose integration.

## 1. Establish the truth before editing

1. Read the repository's root `AGENTS.md`, relevant ADRs, module build files, and actual source declarations.
2. Determine the Ekam version from the checked-out branch, published dependency, and source. Do not assume that a branch named 2.0 already contains a complete 2.0 runtime.
3. Treat accepted ADRs and compiled public declarations as authoritative. Treat README examples, prototypes, comments, and generated AI summaries as secondary until compiled against the target revision.
4. If the requested design conflicts with an accepted ADR, stop and report the conflict. Do not silently invent a compromise.

## 2. Keep the design small

- Start with the smallest useful public API and the simplest working feature.
- Add extension points only where there is a real use case or an explicit architecture requirement.
- Prefer typed contracts and composition over reflection, global mutable state, service locators, and stringly typed routing.
- Keep framework core platform-neutral. Put Android, Compose, DI, persistence, and tooling integrations in their adapter modules.
- Do not add public generic parameters, overloads, aliases, or configuration knobs without demonstrating why they are needed.
- Preserve a single progressive authoring model: simple stores should remain simple; advanced capabilities should extend the same model.

## 3. Preserve core invariants

For the ratified Ekam 1.0 direction:

- Reducers are synchronous and pure.
- One matched intent handler produces one logical state transition.
- I/O, suspension, dispatchers, clocks, and coroutine launches stay outside reducer execution.
- Public store contracts do not expose an implementation-only command generic.
- Runtime events are extensible and are not the serialized tooling protocol.
- Runtime configuration is immutable and injectable; avoid mandatory process-global mutable configuration.
- Task retry and event-source retry are distinct policies.
- Core persistence contracts are platform-neutral; Android SavedStateHandle integration belongs in the Android adapter.
- Child-store composition must define state projection, intent routing, effect mapping, ownership, cancellation, failure isolation, and close behavior explicitly.

These are architecture constraints, not permission to guess missing signatures. Use only implemented and compile-tested APIs.

## 4. Implementation and test loop

1. Write or update the smallest executable test that proves the intended API and behavior.
2. Test compile-time properties: generic inference, overload/JVM erasure, visibility, and DSL receiver ergonomics.
3. Wire `:ekam-platform` ports through `EkamPlatform.build(context)` + `platform.toEkamRuntime()`, and wrap ports in a pure-Kotlin holder (e.g., `WeatherPlatformPorts` in `samples/weather-app`) so stores and Layer 1 tests never require an Android `Context`. When a `ViewModel` composes `child(...)` stores (such as `createAppUpdateChildStore`), own the store in a `ViewModel` via `createFeatureStore(parentScope = viewModelScope, persistence = savedStateHandle.persist(...))` and call `store.close()` in `onCleared()` instead of referencing `viewModelScope` inside `EkamViewModel`'s `super(...)` lambda.
4. Test runtime behavior using `:ekam-testing` Layer 1 utilities (`store.test(this)` / `StoreTestScope`, `TestEkamDispatchers`, `TestClock`, `FakeEkamPlatform.create(...)`, `FakeConnectivity`, `FakePerformanceTracer`, `FakeWorkScheduler`, `RecordingNavigator`): never hand-roll duplicate platform fakes when `FakeEkamPlatform.create(...)` already provides all 15 deterministic ports with zero Android `Context`. Cover ordering, atomicity, cancellation, exceptions, retry bounds, lifecycle, ownership, observer isolation, persistence round-trips, and data/repository boundaries against fake ports. When testing `WhileSubscribed` `EventSource`s (`override val mode: SubscriptionMode`), attach a collector (`backgroundScope.launch(dispatcher) { store.state.collect() }`) so the source activates.
5. For features with Compose UI, add Layer 2 Robolectric BDD robot tests using `:ekam-testing`'s `EkamComposeRobot` (`given` / `whenUser` / `thenVerify`) and semantic `Modifier.testTag(...)` selectors (tag `LazyColumn` containers and use `performScrollToNode(hasTestTag(...))` before `tapTag(...)` for below-the-fold items; see `samples/weather-app/.../WeatherScreenRobotTest.kt` and `app/.../RoastOpsRobotTest.kt`).
6. Add a realistic consumer example; avoid tests that merely assert a mock call occurred.
7. Run the narrow module test, then the full relevant Gradle/Android/sample checks.
8. Inspect actual CI status and logs. Never report a build as green based on a submitted workflow or an older SHA.

## 5. Completion report

Report:
- exact framework revision and files changed;
- public API changes and ADR implications;
- tests and commands actually run;
- CI run and exact head SHA;
- known limitations, unverified behavior, and follow-up work.

Never claim generated code is production-ready merely because it looks plausible.

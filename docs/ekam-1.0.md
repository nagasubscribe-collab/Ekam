# Ekam 1.0 — Getting Started

Ekam 1.0 uses one progressive authoring model. The superseded prototype `EkamCommand`, `Reducer`, `EffectHandler`, and four-parameter store APIs are not shipped; there are no compatibility shims or migration path. A store owns immutable state, accepts typed intents, emits one-shot effects, and schedules asynchronous work through internal task descriptors. The public store has three type parameters: state, intent, and effect. There is no public command generic.

> **Implementation status:** This API is available on `main`. **Release status:** Stable 1.0.0 has not been published. Previously published 1.0.0 prototype packages are superseded and do not contain this API. Build from `main` while release validation and explicit publication approval remain pending. See the [production acceptance matrix](architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md) and [unreleased release notes](releases/1.0.0.md).

## 1. Define state, intents, and effects

```kotlin
data class CounterState(val count: Int = 0) : EkamState

sealed interface CounterIntent : EkamIntent {
  data object Increment : CounterIntent
  data object Refresh : CounterIntent
  data class Refreshed(val value: Int) : CounterIntent
}

sealed interface CounterEffect : EkamEffect {
  data object ReachedLimit : CounterEffect
}
```

Keep state immutable. Intents represent user actions and internal results. Effects represent transient UI events such as navigation, snackbars, or haptics; durable UI information belongs in state. The effect queue is bounded and single-consumer; overflow drops the new effect and increments `droppedEffectCount`.

## 2. Create a store with the progressive DSL

```kotlin
val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
  name = "CounterStore",
  initialState = CounterState(),
  scope = viewModelScope,
) {
  on<CounterIntent.Increment> {
    reduce { copy(count = count + 1) }
    if (state.count == 10) effect(CounterEffect.ReachedLimit)
  }

  on<CounterIntent.Refresh> {
    runAsync(key = "counter-refresh", policy = ConcurrencyPolicy.Latest) {
      val value = repository.loadCount()
      send(CounterIntent.Refreshed(value))
    }
  }

  on<CounterIntent.Refreshed> { result ->
    reduce { copy(count = result.value) }
  }
}
```

Each matching handler runs synchronously on the store's serialized intent actor. `reduce` composes state changes into one transition. `effect` queues a one-shot UI effect. `runAsync` schedules suspend work after the state transition commits; the task can only return typed intents through `send`.

Do not perform I/O, suspend, launch coroutines, or access platform services inside a reducer handler.

## What Ekam abstracts—and what remains application code

Ekam is designed to reduce repeated framework plumbing, not to eliminate feature implementation. It provides reusable mechanisms for:

- Typed reducer/handler registration through the store DSL rather than manually wiring reducer and effect-handler objects.
- Tracking asynchronous tasks as part of the store lifecycle.
- Applying keyed cancellation and concurrency policies (`Latest`, `Sequential`, `Drop`, and `Concurrent`).
- Serializing state transitions through one actor.
- Managing child-store attachment, ownership, and shutdown.
- Sharing runtime configuration and observer infrastructure across stores.

Application code still defines immutable state and intent types, implements feature-specific business rules, chooses repository/data boundaries, builds the UI, and wires dependencies. These responsibilities are intentional: Ekam should remove repetitive infrastructure work without hiding the architecture of the application.

## 3. Dispatch and observe

- `dispatch(intent)` is non-suspending and returns `true` when the intent entered the bounded queue. It returns `false` when the store is closed or the queue is full; overload is also reported as an `IntentDroppedEvent`.
- `send(intent)` suspends until the synchronous transition has committed. It fails if the store is closed or the bounded queue cannot accept the intent.
- `state` is a `StateFlow<S>`.
- `effects` is a bounded, single-consumer flow. Multiple collectors compete for effects; install one lifecycle-aware UI collector.
- `events` is a single-consumer runtime diagnostic flow, distinct from the tooling wire protocol. Cross-cutting observer callbacks are delivered in order on a bounded background queue, not on the transition actor. Overflow increments `droppedObserverNotificationCount` and emits `ObserverNotificationDroppedEvent`.

## 4. Async task policies

`runAsync` supports four policies per key:

| Policy | Behavior | Typical use |
|---|---|---|
| `Concurrent` | Run independent tasks concurrently | Independent analytics or uploads |
| `Latest` | Cancel older work for the same key | Search, refresh, live validation |
| `Drop` | Drop a new task while same-key work is active | Prevent duplicate taps |
| `Sequential` | Queue same-key work in FIFO order | Ordered repository mutations |

Optional `RetryPolicy` controls bounded retries. Cancellation is never a retry. Ensure retryable work is idempotent; the runtime does not replay a task when its external work completed but routing the result intent failed.

## 5. Inject runtime policy and observers

```kotlin
val config = EkamStoreConfig(
  failOnUnhandledIntent = false,
  effectBufferCapacity = 64,
  intentBufferCapacity = 256,
  taskBufferCapacity = 128,
  observerBufferCapacity = 256,
)

val runtime = Ekam.configure {
  dispatchers = platform.dispatchers
  clock = platform.clock
  defaultStoreConfig = config
  addObservers(applicationObservers)
}
```

Runtime and store configuration are immutable snapshots. Hilt integration can provide the application runtime with platform dispatchers, clock, and observer multibindings. Avoid relying on process-global mutable defaults.

## 6. Inspector and time travel

Install the optional tooling runtime by importing `com.ekam.mvi.inspector.installTooling` and calling `val toolingRuntime = Ekam.configure { installTooling() }`. Add platform dispatchers, clock and observers in the same builder block when needed, then pass the resulting runtime to stores that should be inspectable. The inspector runtime registers an `InspectableStoreHandle` and records bounded state snapshots. Use `EkamInspectorRegistry.stores.value[name]?.timeTravelTo(index)` and `resumeLive()` to change the tooling projection. The live `EkamStore.state` is never rewound, and reducers or side effects are never replayed when scrubbing.

Import inspector APIs from `com.ekam.mvi.inspector`. They are experimental and should be installed intentionally, typically in debug builds.

## 7. Compose child stores explicitly

```kotlin
val parent = ekamStore<ParentState, ParentIntent, ParentEffect>(
  name = "ParentStore",
  initialState = ParentState(),
  scope = viewModelScope,
) {
  on<ParentIntent.ChildChanged> { changed ->
    reduce { copy(childValue = changed.value) }
  }

  child(
    child = childStore,
    ownership = ChildStoreOwnership.OWNED,
    mapStateToParentIntent = { childState ->
      ParentIntent.ChildChanged(childState.value)
    },
    mapEffectToParentIntent = { null }, // explicitly ignore child effects
  )
}
```

State and effects require explicit mappings. `OWNED` means the parent closes the child; `BORROWED` means the parent only detaches. A child can have one active parent connection. Use `closeAndJoin()` when shutdown must await task and child cleanup.

## 8. Persist state without blocking transitions

Core defines the platform-neutral `StatePersistence<S>` port. Its synchronous `restore(defaultState)` runs before the store is exposed; its suspendable `persist(state)` runs on the runtime IO dispatcher after commits. Persistence uses a conflated latest-snapshot queue, so a slow writer does not block the actor and intermediate snapshots may be coalesced.

On Android, create the adapter with `savedStateHandle.persist(MyStateSaver)` from `:ekam-android` and register it inside the store DSL with `persist(persistence)`. The Android adapter keeps `SavedStateHandle` and AndroidX types out of core. The optional callback can be registered as `persist(persistence) { committedState -> ... }`; it runs asynchronously after the persistence port.

## 9. Close stores

Tie store lifetime to its owning ViewModel or feature scope. Call `close()` for immediate cancellation, or suspend in `closeAndJoin()` when deterministic cleanup is required. Do not close a store from an individual Compose recomposition.

## Legacy implementation boundary

The superseded prototype's reducer, command, and effect-handler implementation types are not part of the Ekam 1.0 public API. The 1.0 API is the canonical store contract described in this guide; no compatibility layer or migration path is provided.

## Release status

This guide is versioned for the Ekam 1.0 public API. The implementation and sample migration are merged. Stable release still requires completion of the remaining gates in the [production acceptance matrix](architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md), validation of the exact release candidate, and explicit project-owner approval.

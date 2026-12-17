# Ekam 1.0 — Getting Started

Ekam 1.0 uses one progressive authoring model. The old `EkamCommand`, `Reducer`, `EffectHandler`, and four-parameter `LegacyEkamStore` authoring surface is internal migration infrastructure and is not part of the 1.0 consumer API. A store owns immutable state, accepts typed intents, emits one-shot effects, and schedules asynchronous work through internal task descriptors. The public store has three type parameters: state, intent, and effect. There is no public command generic.

> This guide describes the 1.0 branch API. The redesign is still undergoing migration and release validation; consult the [1.0 acceptance matrix](architecture/EKAM_2_0_ACCEPTANCE_MATRIX.md) and [1.0 release notes](releases/1.0.0.md) before treating a branch build as a stable release.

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

## 3. Dispatch and observe

- `dispatch(intent)` is non-suspending and returns `true` when the intent entered the bounded queue. It returns `false` when the store is closed or the queue is full; overload is also reported as an `IntentDroppedEvent`.
- `send(intent)` suspends until the synchronous transition has committed. It fails if the store is closed or the bounded queue cannot accept the intent.
- `state` is a `StateFlow<S>`.
- `effects` is a bounded, single-consumer flow. Multiple collectors compete for effects; install one lifecycle-aware UI collector.
- `events` is a single-consumer runtime diagnostic flow, distinct from the tooling wire protocol. Cross-cutting observers are invoked directly by the runtime.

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
val runtime = EkamRuntime(
  dispatchers = platform.dispatchers,
  clock = platform.clock,
  observers = applicationObservers,
)

val config = EkamStoreConfig(
  enableInspector = BuildConfig.DEBUG,
  enableStrictMode = BuildConfig.DEBUG,
  effectBufferCapacity = 64,
  intentBufferCapacity = 256,
  taskBufferCapacity = 128,
)
```

Runtime and store configuration are immutable snapshots. Hilt integration can provide the application runtime with platform dispatchers, clock, and observer multibindings. Avoid relying on process-global mutable defaults.

## 6. Inspector and time travel

When `enableInspector` is enabled, the store registers an `InspectableStoreHandle` and records initial and subsequent state snapshots. Use `timeTravelTo(index)` to display a historical state and `resumeLive()` to restore the latest live head. New live intents continue to update the live head while the UI is displaying history; reducers and side effects are not replayed when scrubbing.

Inspector APIs are experimental and should be enabled intentionally, typically in debug builds.

## 7. Compose child stores explicitly

```kotlin
parent.connectChildStore(
  child = childStore,
  ownership = ChildStoreOwnership.OWNED,
  mapStateToParentIntent = { childState ->
    ParentIntent.ChildChanged(childState.value)
  },
  mapEffectToParentIntent = { childEffect ->
    null // explicitly ignore child effects
  },
)
```

State and effects require explicit mappings. `OWNED` means the parent closes the child; `BORROWED` means the parent only detaches. A child can have one active parent connection. Use `closeAndJoin()` when shutdown must await task and child cleanup.

## 8. Close stores

Tie store lifetime to its owning ViewModel or feature scope. Call `close()` for immediate cancellation, or suspend in `closeAndJoin()` when deterministic cleanup is required. Do not close a store from an individual Compose recomposition.

## 9. Migrating from 1.0

| 1.0 authoring concept | 1.0 direction |
|---|---|
| `EkamStore<S, I, C, E>` | `EkamStore<S, I, E>` |
| `Reducer.reduce(state, intent)` | `on<Intent> { reduce { ... } }` |
| `EffectHandler<Command, Intent>` | `runAsync(key, policy) { ...; send(ResultIntent) }` |
| Public command type and command generic | Internal typed task descriptor generated by the DSL |
| Process-global runtime defaults | Injected `EkamRuntime` and immutable `EkamStoreConfig` |
| Implicit child composition | Explicit `connectChildStore` mappings and ownership |

The old implementation is isolated in the internal legacy source during migration. Do not build new 1.0 features on the legacy authoring surface.

## Release status

This guide is versioned with the 1.0 redesign branch. Stable release requires the [production acceptance matrix](architecture/EKAM_2_0_ACCEPTANCE_MATRIX.md), complete migration of feature samples, and a green CI matrix on the exact release candidate commit.

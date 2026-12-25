# Ekam 1.0 — Getting Started

Ekam 1.0 uses **one unified 6-verb MVI DSL** guarded by `@EkamDsl`. There are no marker interfaces (`EkamState`/`EkamIntent`/`EkamEffect`), no public `Command` generic, no `SimpleEkamStore`, no `EffectHandler`, and no `EkamViewModel` base class.

A store owns immutable state `S`, accepts typed actions `A`, emits bounded single-consumer one-shot UI events `E`, observes continuous flows, and runs keyed asynchronous tasks whose state updates route back through the single-writer actor.

> **Implementation status:** This API is available on `main`. **Release status:** Stable 1.0.0 has not been published. Previously published 1.0.0 prototype packages are superseded. Build from `main` while release validation and explicit publication approval remain pending. See the [production acceptance matrix](architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md) and [unreleased release notes](releases/1.0.0.md).

## 1. Define state, actions, and events

```kotlin
data class CounterState(val count: Int = 0, val isLoading: Boolean = false)

sealed interface CounterAction {
  data object Increment : CounterAction
  data object Refresh : CounterAction
}

sealed interface CounterEvent {
  data object ReachedLimit : CounterEvent
}
```

Keep state immutable. Actions are plain Kotlin types representing user or domain inputs (no internal result action boilerplate required). Events represent ephemeral UI cues such as navigation, snackbars, or haptics; dialogs, banners, and persistent errors belong in state.

## 2. Create a store with the 6-verb `@EkamDsl`

```kotlin
val store = createStore<CounterState, CounterAction, CounterEvent>(
  name = "CounterStore",
  initialState = CounterState(),
  scope = viewModelScope,
) {
  onStart {
    // Runs once after optional state restoration
  }

  on<CounterAction.Increment> {
    update { copy(count = count + 1) }
    if (currentState.count == 10) emitEvent(CounterEvent.ReachedLimit)
  }

  on<CounterAction.Refresh> {
    update { copy(isLoading = true) }
    task(
      key = "counter-refresh",
      mode = TaskMode.Latest,
      debounce = 150.milliseconds,
      onError = { update { copy(isLoading = false) } },
    ) {
      val value = repository.loadCount()
      update { copy(count = value, isLoading = false) }
    }
  }
}
```

For event-free stores, use `createStateStore<CounterState, CounterAction>(...)` which returns `StateStore<CounterState, CounterAction>` (`typealias` for `EkamStore<S, A, Nothing>`).

Each `on<Action>`, `onStart`, and `observe(...)` handler runs synchronously on the store's serialized single-writer actor:
- `update { copy(...) }` is pure and synchronous (`@EkamDsl` blocks `suspend`, `task`, and `emitEvent` inside `update` at compile time).
- `emitEvent(event)` sends a one-shot UI cue to the bounded single-consumer `events: Flow<E>`.
- `task(key, mode, debounce, retry, onError) { ... }` runs suspend work off-actor; `TaskScope.update` and `TaskScope.emitEvent` route commits safely back through the single-writer actor. `CancellationException` is always rethrown before retry or `onError`.

## 3. Standalone Store + Thin ViewModel + Compose

```kotlin
class CounterStore @Inject constructor(
  private val repository: CounterRepository,
  private val runtime: EkamRuntime = EkamRuntime(),
) {
  fun create(scope: CoroutineScope) = createStore<CounterState, CounterAction, CounterEvent>(
    name = "CounterStore",
    initialState = CounterState(),
    scope = scope,
    runtime = runtime,
  ) { /* 6 verbs */ }
}

@HiltViewModel
class CounterViewModel @Inject constructor(counterStore: CounterStore) : ViewModel() {
  private val store = counterStore.create(viewModelScope)
  val state: StateFlow<CounterState> = store.state
  val events: Flow<CounterEvent> = store.events
  fun onAction(action: CounterAction) { store.dispatch(action) }
  override fun onCleared() { store.close(); super.onCleared() }
}
```

In Compose, collect state with `viewModel.state.collectAsStateWithLifecycle()` and one-shot events with `CollectEvents(viewModel.events) { ... }` (using `repeatOnLifecycle(Lifecycle.State.STARTED)` on `Dispatchers.Main.immediate`).

## 4. Dispatch and observe

- `dispatch(action)` is non-blocking and returns `true` when accepted into the bounded queue (`false` when closed or full; overflow emits `ActionDroppedEvent`).
- `send(action)` suspends until the synchronous handler commits (or throws if closed/full).
- `state` is a `StateFlow<S>`.
- `events` is a bounded, single-consumer UI event flow (`droppedEventCount` tracks overflow).
- `diagnostics` is a bounded, single-consumer runtime `StoreEvent` stream (`droppedDiagnosticCount`), distinct from the serialized tooling wire protocol. `StoreObserver` callbacks run on a bounded asynchronous worker (`droppedObserverNotificationCount`).

## 5. Task modes, debounce, and retry

`task(...)` supports four `TaskMode` policies per key:

| Mode | Behavior | Typical use |
|---|---|---|
| `TaskMode.Latest` | Cancel older work for the same key (default) | Search, refresh, live validation |
| `TaskMode.Drop` | Drop a new task while same-key work is active | Prevent duplicate checkout taps |
| `TaskMode.Sequential` | Queue same-key work in FIFO order | Ordered repository mutations |
| `TaskMode.Concurrent` | Run independent tasks concurrently | Independent uploads or telemetry |

Optional `debounce: Duration` runs before attempt 1 (cancelling superseded calls under `TaskMode.Latest`). Optional `retry: TaskRetryPolicy` controls bounded retries for idempotent operations. `ObserveRetryPolicy` separately governs `observe(...)` streams.

## 6. Inject runtime policy and observers

```kotlin
val config = EkamStoreConfig(
  failOnUnhandledAction = false,
  eventBufferCapacity = 64,
  actionBufferCapacity = 256,
  taskBufferCapacity = 128,
  diagnosticBufferCapacity = 256,
  observerBufferCapacity = 256,
)

val runtime = Ekam.configure {
  dispatchers = platform.dispatchers
  clock = platform.clock
  defaultStoreConfig = config
  addObservers(applicationObservers)
}
```

## 7. Compose child stores natively

```kotlin
val parent = createStore<ParentState, ParentAction, ParentEvent>(
  name = "ParentStore",
  initialState = ParentState(),
  scope = scope,
  onClose = { childStore.close() },
) {
  observe(childStore.state, name = "child-state") { childState ->
    update { copy(childValue = childState.value) }
  }
  observe(childStore.events, name = "child-events") { childEvent ->
    emitEvent(ParentEvent.FromChild(childEvent))
  }
}
```

## 8. Persist state without blocking transitions

Core defines the platform-neutral `StatePersistence<S>` port. Synchronous `restore(defaultState)` runs before initial exposure and before `onStart`; asynchronous `persist(state)` runs conflated on the runtime IO dispatcher after commits.

On Android, create the adapter with `savedStateHandle.persist(MyStateSaver)` from `:ekam-android` and pass `persistence = ...` to `createStore(...)` or `createStateStore(...)`.

## 9. Close stores

Tie store lifetime to its owning `ViewModel` (`onCleared() { store.close() }`) or feature scope. Call `close()` for immediate cancellation or `closeAndJoin()` in tests/deterministic shutdown.

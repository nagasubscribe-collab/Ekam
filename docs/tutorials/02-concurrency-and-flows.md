# Tutorial 2: Flows, Concurrency & Child Stores in Ekam 1.0

Ekam 1.0 keeps one serialized single-writer actor while providing keyed asynchronous tasks, lifecycle-aware flow observation, and native child-store composition around it.

## 1. Choose a `TaskMode` (plus `debounce`, `retry`, and `onError`)

`task(...)` accepts a key, a `TaskMode`, optional `debounce`, optional `TaskRetryPolicy`, and an actor-serialized `onError` handler:

| `TaskMode` | Semantics | Example |
|---|---|---|
| `Latest` | Cancel the previous same-key task and start the newest | Search, refresh |
| `Drop` | Reject new same-key work while a task is active | Duplicate submit taps |
| `Sequential` | Execute same-key tasks FIFO | Ordered repository writes |
| `Concurrent` | Execute independently | Independent reads or telemetry |

```kotlin
on<SearchAction.QueryChanged> { action ->
  update { copy(query = action.value, isLoading = true, errorMessage = null) }
  task(
    key = "search",
    mode = TaskMode.Latest,
    debounce = 300.milliseconds,
    onError = { failure ->
      update { copy(isLoading = false, errorMessage = failure.message ?: "Search failed") }
    },
  ) {
    val results = repository.search(action.value)
    update { copy(results = results, isLoading = false) }
  }
}
```

Task retry is opt-in and bounded via `TaskRetryPolicy`:

```kotlin
task(
  key = "receipt_sync",
  mode = TaskMode.Sequential,
  retry = TaskRetryPolicy(
    maxAttempts = 3,
    initialDelay = 250.milliseconds,
    shouldRetry = { it is IOException },
  ),
  onError = { failure ->
    emitEvent(CheckoutEvent.ShowSnackbar(failure.message ?: "Sync failed"))
  },
) {
  repository.syncReceipt()
  update { copy(synced = true) }
}
```

`CancellationException` is never swallowed, retried, or routed to `onError`. Superseded `Latest` tasks are checked for liveness under the store lock so they can never ghost-write via `TaskScope.update`, `TaskScope.emitEvent`, or `onError`. Ensure retryable work is idempotent.

## 2. React to external streams with `observe(...)`

Use `observe(...)` for connectivity, Room/DataStore queries, feature flags, experiments, or any continuous `Flow`:

```kotlin
val store = createStore<AppState, AppAction, AppEvent>(
  name = "AppStore",
  initialState = AppState(),
  scope = scope,
  runtime = runtime,
) {
  observe(
    flow = platform.connectivity.status,
    name = "connectivity",
    mode = ObserveMode.WhileSubscribed(stopTimeout = 2.seconds),
    retry = ObserveRetryPolicy(maxAttempts = 3, initialDelay = 500.milliseconds),
    onError = { failure ->
      update { copy(connectivityError = failure.message) }
    },
  ) { status ->
    update { copy(isOnline = status is ConnectivityStatus.Online, connectivityError = null) }
  }
}
```

- `ObserveMode.AlwaysActive` collects for the full store lifetime.
- `ObserveMode.WhileSubscribed(stopTimeout)` collects only while `store.state` has active subscribers, stopping after the configured timeout.
- `ObserveRetryPolicy` is separate from `TaskRetryPolicy` because stream and task lifecycles differ.
- Both `onEach` and `onError` route through the single-writer actor via suspending `send` so emissions and recovery are never silently dropped under backpressure.

## 3. Compose child stores natively with `observe` + `onClose`

Child stores compose directly using the exact same `observe(...)` verb and `onClose` callback (ADR-013)—no wrapper connection API required:

```kotlin
val parent = createStore<ParentState, ParentAction, ParentEvent>(
  name = "ParentStore",
  initialState = ParentState(filter = filterStore.state.value),
  scope = scope,
  runtime = runtime,
  onClose = { filterStore.close() }, // Owned child; omit for a borrowed/shared child
) {
  observe(filterStore.state, name = "filter-state") { childState ->
    update { copy(filter = childState) }
  }

  observe(filterStore.events, name = "filter-events") { childEvent ->
    when (childEvent) {
      is FilterEvent.ResetApplied -> emitEvent(ParentEvent.ShowSnackbar("Filters cleared"))
    }
  }

  on<ParentAction.Filter> { action ->
    filterStore.dispatch(action.nested)
  }
}
```

- **Owned child:** pass `onClose = { child.close() }`. Closing the parent closes the child idempotently.
- **Borrowed / shared child:** omit `child.close()` from `onClose`. Closing the parent cancels only the parent's `observe(...)` collectors while leaving the shared child alive.
- Child state and events always enter the parent through its single-writer actor; child task failures stay isolated inside the child store.

## 4. Runtime diagnostics

Pass `StoreObserver` implementations through an immutable `EkamRuntime`:

```kotlin
val runtime = EkamRuntime(
  dispatchers = platform.dispatchers,
  clock = platform.clock,
  observers = observers,
)
```

`StoreObserver` receives callbacks for actions, transitions, task lifecycle, terminal task failures, observe-stream failures, persistence failures, dropped UI events, and strict-mode warnings. Transition/task/persistence notifications run on a bounded asynchronous observer queue; lifecycle callbacks (`onStoreCreated`, `onStoreClosed`) are synchronous and exception-isolated.

`store.diagnostics: Flow<StoreEvent>` is a per-store bounded single-consumer diagnostic stream (separate from `store.events: Flow<E>`). Use `StoreObserver` for cross-cutting telemetry across all stores.

## 5. Backpressure and shutdown

Action, UI event, diagnostic, observer, and sequential task queues are all bounded by `EkamStoreConfig`.
- `dispatch(action)` returns `false` when the store is closed or full, emitting `ActionDroppedEvent` on saturation.
- `send(action)` suspends until the action's synchronous handler commits on the actor, or throws on closure/cancellation/handler failure.
- Use `close()` for immediate idempotent cancellation and `closeAndJoin()` when the owner must await full task, persistence, observer, and `onClose` cleanup.

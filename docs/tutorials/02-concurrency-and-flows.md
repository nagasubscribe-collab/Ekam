# Tutorial 2: Flows, Concurrency & Child Stores in Ekam 2.0

Ekam 2.0 keeps one serialized transition loop while allowing typed asynchronous tasks and external event streams around it.

## 1. Choose a task policy

`runAsync` accepts a key and a `ConcurrencyPolicy`. Tasks sharing a key follow the selected policy.

| Policy | Semantics | Example |
|---|---|---|
| `Latest` | Cancel the previous same-key task and start the newest | Search, refresh |
| `Drop` | Reject new same-key work while a task is active | Duplicate submit taps |
| `Sequential` | Execute same-key tasks FIFO | Ordered repository writes |
| `Concurrent` | Execute independently | Independent reads or telemetry |

```kotlin
on<SearchIntent.QueryChanged> { intent ->
  reduce { copy(query = intent.value, resultsLoading = true) }
  runAsync(key = "search", policy = ConcurrencyPolicy.Latest) {
    send(SearchIntent.ResultsLoaded(repository.search(intent.value)))
  }
}
```

Task retry is opt-in and bounded:

```kotlin
runAsync(
  key = "receipt_sync",
  policy = ConcurrencyPolicy.Sequential,
  retryPolicy = RetryPolicy(
    maxAttempts = 3,
    initialDelayMs = 250,
    shouldRetry = { it is IOException },
  ),
) {
  repository.syncReceipt()
  send(CheckoutIntent.ReceiptSynced)
}
```

Cancellation is not retried. Ensure retryable work is idempotent. If external work completed but routing its result intent fails, the runtime does not replay that external operation.

## 2. React to external streams with EventSource

Use `eventSource` for connectivity, database observations, flags, experiments, or other external flows:

```kotlin
val connectivity = eventSource(
  name = "connectivity",
  mode = SubscriptionMode.WhileSubscribed(stopTimeoutMs = 2_000),
) {
  platform.connectivity.status.map { status ->
    AppIntent.ConnectivityChanged(status is ConnectivityStatus.Online)
  }
}

val store = ekamStore<AppState, AppIntent, AppEffect>(
  name = "AppStore",
  initialState = AppState(),
  scope = scope,
  runtime = runtime,
  eventSources = listOf(connectivity),
) {
  on<AppIntent.ConnectivityChanged> { intent ->
    reduce { copy(isOnline = intent.isOnline) }
  }
}
```

`AlwaysActive` sources run for the store lifetime. `WhileSubscribed` sources follow subscriptions to the store's state flow and stop after their configured timeout. Event-source retry is separate from task retry.

## 3. Compose child stores explicitly

A child connection requires explicit state and effect mappings plus an ownership policy:

```kotlin
val connection = parent.connectChildStore(
  child = filterStore,
  ownership = ChildStoreOwnership.OWNED,
  mapStateToParentIntent = { childState ->
    ParentIntent.FilterChanged(childState.selectedFilter)
  },
  mapEffectToParentIntent = { childEffect ->
    null // Ignore child effects, or map them to parent intents.
  },
  onFailure = { error -> logger.warn("Child forwarding failed", error) },
)
```

- `OWNED`: closing the parent connection closes the child.
- `BORROWED`: closing the connection detaches the child but leaves it running.
- A child can have one active parent connection.
- State/effect mapping and forwarding failures are isolated and can be reported through `onFailure`.
- `closeAndJoin()` waits for forwarding jobs and owned child shutdown.

## 4. Runtime diagnostics

Pass observers through an immutable `EkamRuntime`:

```kotlin
val runtime = EkamRuntime(
  dispatchers = platform.dispatchers,
  clock = platform.clock,
  observers = observers,
)
```

The runtime calls observer hooks for intents, transitions, task lifecycle, terminal task failures, event-source failures, persistence failures, dropped effects, and strict-mode warnings. Observer exceptions are isolated from store execution.

Runtime `events` are a single-consumer diagnostic stream, not a broadcast. Use the observer list for cross-cutting telemetry that must be delivered independently of UI collectors.

## 5. Backpressure and shutdown

Intent, effect, and sequential task queues are bounded by `EkamStoreConfig`. `dispatch` returns `false` when the store cannot accept an intent and publishes an `IntentDroppedEvent` when the store is open but its intent queue is full. `send` fails instead of silently dropping work. Configure capacities based on expected bursts and ensure callers handle overload.

Use `close()` for immediate cancellation and `closeAndJoin()` when the owner must await task and child cleanup.

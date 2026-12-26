# Ekam lifecycle and concurrency

This guide explains when a store accepts work, how state transitions are serialized, where asynchronous work runs, and what shutdown guarantees. It complements the [architecture overview](overview.md) and [testing cookbook](../testing/cookbook.md).

## Store lifecycle at a glance

A store is owned by a feature or thin `ViewModel` scope. It is not owned by a composable invocation. Create it once at the feature boundary, expose its `state` and `events` to UI, and close it when that owner ends.

~~~mermaid
stateDiagram-v2
  [*] --> Created
  Created --> Active: restored + onStart + observe
  Active --> Closing: close()
  Active --> Closing: owner scope cancelled
  Closing --> Closed: channels closed, queues drained, onClose
  Closed --> [*]
~~~

**`close()`** initiates idempotent shutdown and cancellation. **`closeAndJoin()`** additionally suspends until tracked tasks, persistence/observer drains, and `onClose` have completed. Prefer `closeAndJoin()` when a test or owner needs deterministic cleanup.

## Dispatch-to-transition sequence

~~~mermaid
sequenceDiagram
  autonumber
  participant UI as UI / feature
  participant Q as Bounded action queue
  participant A as Serialized actor
  participant S as StateFlow
  participant E as Bounded event queue
  UI->>Q: dispatch(action) or send(action)
  alt queue accepts action
    Q->>A: next action
    A->>A: run matching synchronous on<Action> handler
    A->>A: update { ... } / emitEvent(...) / task(...)
    A->>S: publish committed state
    A->>E: enqueue ephemeral UI event (if emitted)
    A-->>UI: send() completes after commit
  else closed or queue full
    Q-->>UI: dispatch() returns false / send() throws
  end
~~~

Important distinctions:

- **`dispatch(action): Boolean`** is non-suspending. `true` means the bounded queue accepted the action, not that the transition has committed. `false` means the store is closed or the queue is full (emitting `ActionDroppedEvent` when open).
- **`send(action)`** suspends until the synchronous transition commits on the actor (or throws on closure/cancellation/handler failure). It does not wait for asynchronous `task(...)` work or UI event handling.
- Handlers are serialized and guarded by `@EkamDsl`. Keep them short and deterministic: read `currentState`, call `update { ... }`, call `emitEvent(...)`, and schedule `task(...)`.
- Never perform network/database I/O, block a thread, suspend, or launch an untracked coroutine inside a handler.

## Async task lifecycle (`task(...)`)

~~~mermaid
sequenceDiagram
  autonumber
  participant H as on<Action> / onStart / observe
  participant T as Keyed task scheduler
  participant R as Repository / domain
  participant A as Store actor
  H->>T: task(key, mode, debounce, retry, onError) { ... }
  Note over H,A: Current synchronous transition commits first
  T->>R: optional debounce -> execute suspend work (with retry)
  alt success
    T->>A: TaskScope.update / TaskScope.emitEvent (actor message)
    A->>A: verify taskJob.isActive under stateLock & commit
  else non-cancellation failure
    T->>A: ActorMessage.TaskError (actor message)
    A->>A: verify taskJob.isActive, release admission, run onError
  end
~~~

Tasks are tracked by the store. Inside a `task(...)` block, `TaskScope.update`, `TaskScope.emitEvent`, and `onError` all route back through the single-writer actor queue so no coroutine ever mutates state off-actor. Before committing, the actor checks `taskJob.isActive` under `stateLock` so superseded or cancelled tasks can never ghost-write.

### `TaskMode` is scoped by task key

| `TaskMode` | Same-key behavior | Good fit |
|---|---|---|
| **`Latest`** | Cancel the previous active task and start the newest | Search query, refresh, live validation |
| **`Drop`** | Reject new work while a same-key task is active | Duplicate submit tap |
| **`Sequential`** | Queue same-key work in FIFO order on a synchronized lane | Ordered writes or mutations |
| **`Concurrent`** | Allow same-key work to overlap | Independent reads or uploads |

Use stable, domain-meaningful keys. Different keys are independent scheduling lanes.

### Debounce, cancellation, and retries

- **`debounce`** runs before task execution using virtual-time-compatible `delay(...)`. Cancelling during debounce reports `TaskLifecycleOutcome.CANCELLED` and never invokes the task body or `onError`.
- **`CancellationException`** always propagates—it is never swallowed, retried, or routed to `onError`.
- **`Latest` / `Drop` `onError` admission:** Admission locks are released inside `stateLock` only after the liveness check passes and immediately before executing `onError`, so a superseded task cannot ghost-write and a failing task's `onError` can safely schedule a recovery task under the same key without the failing task's `finally` releasing the new task's lock.
- **`Sequential` teardown:** Lane lookup, liveness verification, lazy worker creation, `invokeOnCompletion` cleanup, and `trySend` are synchronized under a single lock so a finishing worker never strands a newly enqueued task.
- **`TaskRetryPolicy`** is opt-in and bounded. Retry only idempotent, explicitly recoverable failures.

## Continuous stream observation (`observe(...)`)

Use `observe(flow, name, mode, retry, onError) { value -> ... }` to collect external `Flow`s safely on the store scope:

- **`ObserveMode.AlwaysActive`** collects for the full store lifetime.
- **`ObserveMode.WhileSubscribed(stopTimeout)`** collects only while `store.state` has active subscribers, stopping after the configured timeout.
- **`ObserveRetryPolicy`** is separate from `TaskRetryPolicy` because stream and task lifecycles differ.
- Both `onEach` and `onError` suspend on `queue.send(...)` + actor acknowledgement so stream values and error recovery are never silently dropped under actor queue backpressure.

## Native child-store composition (`observe` + `onClose`)

~~~mermaid
sequenceDiagram
  participant P as Parent store
  participant C as Child store
  P->>C: observe(child.state) / observe(child.events)
  C-->>P: state snapshots & events routed through parent actor
  P->>C: child.dispatch(childAction)
  P->>P: close() / closeAndJoin()
  alt Owned child (onClose = { child.close() })
    P->>C: child.close()
  else Borrowed child (no child.close() in onClose)
    Note over C: Parent stops observing; child remains active
  end
~~~

Per [ADR-013](../../feature/adrs/ADR-013-child-store-composition.md), child stores compose using `observe(child.state)`, `observe(child.events)`, and `onClose = { child.close() }`:
- **Owned child:** close the child in the parent's `onClose` callback.
- **Borrowed / shared child:** omit `child.close()` from `onClose` so closing the parent only cancels its observers.
- Child task and observe failures remain isolated inside the child's `SupervisorJob`.

## Events, diagnostics, observers, and backpressure

- **`state: StateFlow<S>`** exposes the latest committed snapshot.
- **`events: Flow<E>`** is bounded and single-consumer (at-most-once UI cues). Install one `CollectEvents(viewModel.events)` collector per store.
- **`diagnostics: Flow<StoreEvent>`** is a separate per-store bounded single-consumer diagnostic stream.
- **`StoreObserver`** callbacks provide cross-cutting observation across stores. Transition, task, observe, and persistence notifications run in order on a bounded asynchronous queue (slow observers never block the actor; overflow increments `droppedObserverNotificationCount`). Lifecycle callbacks (`onStoreCreated`, `onStoreClosed`) are synchronous and exception-isolated.
- Action, UI event, diagnostic, sequential task, observer, and persistence queues are bounded by `EkamStoreConfig`.

## Persistence lifecycle

Core restores synchronously through `StatePersistence.restore(initialState)` before `createStore` returns (and before `onStart`). After state commits, persistence writes run asynchronously on `runtime.dispatchers.io` via a conflated queue so slow storage never blocks transitions.

On Android, `SavedStateHandle.persist(saver, prefix = ...)` from `:ekam-android` supplies the adapter while keeping AndroidX types out of `:ekam-core`.

## Lifecycle checklist

- [ ] Store is constructed once by a standalone factory hosted in a thin `ViewModel`, never in a composable.
- [ ] UI observes `state` with `collectAsStateWithLifecycle()`.
- [ ] Exactly one `CollectEvents` collector handles ephemeral `events`.
- [ ] All async work uses `task(...)` or `observe(...)`; `update { ... }` stays pure and synchronous.
- [ ] Task keys, `TaskMode`, `debounce`, and `TaskRetryPolicy` match product semantics.
- [ ] `ObserveMode` matches whether the stream should stay active off-screen.
- [ ] Owned children close in `onClose`; borrowed children do not.
- [ ] Shutdown calls `store.close()` in `onCleared()` (or `closeAndJoin()` in tests/deterministic owners).
- [ ] Persistence stores compact durable state only.

For deterministic tests of these contracts, see the [testing cookbook](../testing/cookbook.md).

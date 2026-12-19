# Ekam lifecycle and concurrency

This guide explains when a store accepts work, how state transitions are serialized, where asynchronous work runs, and what shutdown guarantees. It complements the [architecture overview](overview.md) and [testing cookbook](../testing/cookbook.md).

## Store lifecycle at a glance

A store is owned by a feature or ViewModel scope. It is not owned by a composable invocation. Create it once at the feature boundary, expose its state to UI, and close it when that owner ends.

~~~mermaid
stateDiagram-v2
  [*] --> Created
  Created --> Active: initialized / restored
  Active --> Closing: close()
  Active --> Closing: owner scope cancelled
  Closing --> Closed: jobs and connections cancelled
  Closed --> [*]
~~~

**close()** initiates shutdown and cancellation. **closeAndJoin()** additionally suspends until tracked work and owned-child cleanup have completed. Prefer the latter when a test or owner needs deterministic cleanup.

## Dispatch-to-transition sequence

~~~mermaid
sequenceDiagram
  autonumber
  participant UI as UI / feature
  participant Q as Bounded intent queue
  participant A as Serialized actor
  participant S as StateFlow
  participant E as Effect queue
  UI->>Q: dispatch(intent) or send(intent)
  alt queue accepts intent
    Q->>A: next intent
    A->>A: run matching synchronous handler
    A->>A: reduce { ... } / effect(...)
    A->>S: publish committed state
    A->>E: enqueue one-shot effect (if emitted)
    A-->>UI: send() completes after transition
  else closed or queue full
    Q-->>UI: dispatch() returns false / send() fails
  end
~~~

Important distinctions:

- **dispatch(intent)** is non-suspending. **true** means the bounded queue accepted the intent, not that the transition has already committed. **false** means the store is closed or the queue cannot accept it.
- **send(intent)** suspends until the synchronous transition commits. It does not wait for asynchronous tasks or UI effect handling.
- Handlers are serialized. Keep them short and deterministic: read current state, call **reduce**, enqueue effects, and schedule work.
- Never perform network/database I/O, block a thread, suspend, or launch an untracked coroutine inside a handler.

## Async task lifecycle

~~~mermaid
sequenceDiagram
  autonumber
  participant H as Intent handler
  participant T as Task scheduler
  participant R as Repository / platform
  participant A as Store actor
  H->>T: runAsync(key, policy) { ... }
  Note over H,A: Current transition commits first
  T->>R: execute suspend work
  R-->>T: result / failure
  T->>A: send(typed result intent)
  A->>A: handle result and reduce state
~~~

Tasks are tracked by the store. Their result must re-enter the actor through a typed intent. This preserves one transition path and makes task outcomes testable.

### Concurrency policy is scoped by task key

| Policy | Same-key behavior | Good fit |
|---|---|---|
| **Latest** | Cancel the previous active task and start the newest | Search query, refresh, live validation |
| **Drop** | Reject new work while a same-key task is active | Duplicate submit tap |
| **Sequential** | Queue same-key work in FIFO order | Ordered writes or mutations |
| **Concurrent** | Allow same-key work to overlap | Independent reads or uploads |

Use stable, domain-meaningful keys. Different keys are separate scheduling lanes. Do not use **Latest** for operations that must all complete, and do not use **Concurrent** for mutations whose order matters.

### Cancellation and retries

- **Latest** cancels older same-key work cooperatively. Cancellation is not a retryable failure.
- Store shutdown cancels tracked tasks and event-source collectors.
- Retry only explicitly recoverable failures and only when repeating the operation is safe.
- Use idempotency keys for writes that may be retried after uncertain network outcomes.
- If external I/O completed but routing the result intent fails because the store is closing, Ekam does not replay that I/O operation.
- A task that calls blocking, non-cancellable code can delay shutdown. Use cancellable APIs or isolate blocking work appropriately.

## Event-source lifecycle

An **eventSource** converts an external flow into typed intents:

- **SubscriptionMode.AlwaysActive** follows the store lifetime.
- **SubscriptionMode.WhileSubscribed(stopTimeoutMs)** follows subscriptions to the store's state flow and stops after the configured timeout.

Use **WhileSubscribed** for streams useful only while the feature is observed, such as connectivity or feature-flag projections. Use **AlwaysActive** when the source must keep feature state current independent of UI collection. Event-source retry is separate from task retry.

## Child-store ownership and shutdown

~~~mermaid
sequenceDiagram
  participant P as Parent store
  participant C as Child store
  participant F as Forwarding job
  P->>C: connectChildStore(ownership, mappings)
  C->>F: observe child state/effects
  F->>P: send mapped parent intent
  P->>F: close connection
  alt OWNED
    P->>C: close child
    P->>F: join forwarding and child cleanup
  else BORROWED
    P->>F: detach forwarding only
    Note over C: Child remains active
  end
~~~

A child can have one active parent connection. Define state and effect mappings explicitly; returning **null** from a mapping intentionally ignores that child update/effect. **OWNED** means the parent closes the child. **BORROWED** means the parent only detaches it. A parent close must not accidentally shut down a borrowed child.

Avoid creating a child store during recomposition. Construct it in the owning feature/ViewModel and attach it once. Close the parent with **closeAndJoin()** when deterministic teardown is required.

## Effects, observers, and backpressure

- **state** is a **StateFlow**; collectors observe the latest state.
- **effects** is bounded and single-consumer. Multiple collectors compete for items; they do not receive broadcast copies. Install one lifecycle-aware UI collector.
- Runtime **events** are also single-consumer diagnostics. Do not use them as a broadcast telemetry bus.
- **StoreObserver** callbacks are the cross-cutting observation mechanism. Notifications are delivered in order on a bounded background queue, so slow callbacks do not block the transition actor. Overflow is counted and diagnosed.
- Store creation/close registration hooks are synchronous lifecycle callbacks; keep them short.
- Intent, effect, task, observer, and persistence capacities are deliberate backpressure boundaries. Check return values and dropped counters/events rather than assuming queues are unbounded.

## Persistence lifecycle

Core restores through **StatePersistence.restore(defaultState)** before exposing the store. After commits, persistence runs asynchronously on the runtime IO dispatcher. The persistence queue is conflated: if storage is slow, intermediate snapshots may be skipped and the latest state is retained. It is a state snapshot mechanism, not an audit log.

On Android, **SavedStateHandle.persist(...)** from **:ekam-android** supplies the adapter. Keep AndroidX types out of core.

## Lifecycle checklist

- [ ] Store is constructed once by a stable feature/ViewModel owner.
- [ ] UI observes **state** with lifecycle-aware collection.
- [ ] Exactly one active collector handles one-shot **effects**.
- [ ] Every coroutine performing feature work is tracked by **runAsync** or an explicitly owned external component.
- [ ] Task keys and policies match product semantics.
- [ ] Event-source mode matches whether the feature must remain current off-screen.
- [ ] Child ownership is explicit; no child is attached to two parents.
- [ ] Shutdown uses **closeAndJoin()** where cleanup must be awaited.
- [ ] Retry is bounded, recoverable, and safe for the operation.
- [ ] Persistence stores durable state and handles conflation.
- [ ] Queue rejection and dropped diagnostics are handled.

For practical tests of these contracts, see the [testing cookbook](../testing/cookbook.md).

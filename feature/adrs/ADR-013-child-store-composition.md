# ADR-013: Native child-store composition via `observe` and `onClose`

- **Status:** Accepted for Ekam 1.0 implementation (revised for the Unified 6-Verb MVI DSL)
- **Date:** 2026-12-16 (revised 2026-12-25)
- **Decision owner:** Project owner
- **Scope:** Core composition pattern; no 1.0 compatibility requirement

## Context

Ekam 1.0 retains child-store composition as a first-class capability so complex screens can decompose state machines cleanly without turning into monolithic "god" stores. Earlier 1.0 prototypes introduced a separate `EkamChildConnection` / `ChildStoreOwnership` / `connectChildStore` API surface alongside `ekamStore`.

When Ekam 1.0 unified around the **6-Verb MVI DSL** (`on`, `onStart`, `observe`, `update`, `task`, `emitEvent`), `observe(flow, name, mode)` and `createStore(..., onClose = { ... })` already expressed every guarantee of child composition directly—without adding a seventh verb or a parallel connection lifecycle API.

## Decision

Compose child stores natively using `observe(...)` and `onClose` rather than a separate `EkamChildConnection` / `ChildStoreOwnership` API:

1. **Read-only state projection:** A parent observes `child.state` via `observe(child.state, name = "child-state") { childState -> update { copy(...) } }`. Updates route strictly through the parent's single-writer FIFO actor; neither store mutates the other's state directly.
2. **Single-consumer event forwarding:** A parent observes `child.events` via `observe(child.events, name = "child-events") { childEvent -> ... }` and explicitly decides whether to forward (`emitEvent(...)`), absorb into parent state (`update { ... }`), or ignore a child event.
3. **Explicit child action dispatch:** Parent handlers that need to drive a child store invoke `child.dispatch(childAction)` (or `child.send(...)` inside a `task`) through the child's normal serialized actor—never calling handlers directly.
4. **Explicit ownership via `onClose`:**
   - **Owned child:** Pass `onClose = { child.close() }` to the parent's `createStore(...)` (or construct the child on a scope tied to the parent's lifecycle). Closing the parent closes the owned child idempotently.
   - **Borrowed / shared child:** Omit `child.close()` from `onClose`. Closing the parent cancels the parent's `observe(...)` collectors while leaving the shared child store running for other consumers.
5. **Lifecycle & failure isolation:** `observe(...)` collection is bound to the parent's `storeJob` (and supports `ObserveMode.AlwaysActive` and `ObserveMode.WhileSubscribed`). Child task/stream failures remain isolated inside the child's `SupervisorJob` and never crash or cancel the parent.
6. **Independent persistence & diagnostics:** Persistence (`StatePersistence<S>`) and runtime diagnostics / time-travel remain owned by each individual store; composition does not merge snapshots or persistence namespaces.

### Canonical Example

```kotlin
fun createParentStore(
  scope: CoroutineScope,
  child: EkamStore<ChildState, ChildAction, ChildEvent>,
): EkamStore<ParentState, ParentAction, ParentEvent> = createStore(
  name = "ParentStore",
  initialState = ParentState(child = child.state.value),
  scope = scope,
  onClose = { child.close() }, // omit for a borrowed/shared child
) {
  observe(child.state, name = "child-state") { childState ->
    update { copy(child = childState) }
  }

  observe(child.events, name = "child-events") { childEvent ->
    when (childEvent) {
      is ChildEvent.Notify -> emitEvent(ParentEvent.ShowSnackbar(childEvent.message))
    }
  }

  on<ParentAction.Child> { action ->
    child.dispatch(action.nested)
  }
}
```

## Required tests

- Owned child closes when parent closes (`onClose = { child.close() }`); borrowed child remains usable after parent closes.
- Repeated `close()` / `closeAndJoin()` on parent and child is idempotent.
- Observing `child.state` updates the parent strictly through the parent's single-writer actor without direct state mutation.
- Forwarding `child.events` preserves order and delivers at most once; unforwarded events are consumed cleanly.
- Parent cancellation stops child-stream observation without leaking coroutines.
- Child task or observe-stream failure remains isolated and does not cancel the parent.
- Persistence and diagnostics remain local to each store.

## Consequences

- Zero additional DSL verbs or wrapper interfaces (`EkamChildConnection`, `ChildStoreOwnership`, `connectChildStore` are removed).
- Core remains platform-neutral with no Android lifecycle dependency.
- Developers and LLMs reuse the exact same `observe(...)` + `onClose` primitives they already know from the 6-verb DSL.

## Alternatives considered

- Retain dedicated `EkamChildConnection` / `ChildStoreOwnership` / `connectChildStore` APIs: rejected as redundant ceremony once `observe(...)` and `onClose` provide identical single-writer routing and explicit ownership.
- Implicitly close every observed child: rejected because it breaks borrowed/shared child stores.
- Broadcast child events automatically: rejected because `EkamStore.events` is intentionally single-consumer, at-most-once.
- Merge parent and child persistence/time-travel histories: rejected as ambiguous and outside composition's responsibility.
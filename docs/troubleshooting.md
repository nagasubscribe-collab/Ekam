# Troubleshooting Ekam 1.0

This page collects symptoms that usually come from lifecycle ownership, flow collection, queue semantics, or asynchronous task policy. Start by checking the store contract in the [Ekam 1.0 guide](ekam-1.0.md).

## State does not update

- Confirm the intent was accepted. `dispatch(intent)` returns `false` if the store is closed or its bounded queue cannot accept the intent.
- Check that an `on<Intent>` handler is registered for the concrete intent type.
- Keep state immutable and make changes only through `reduce { ... }`.
- Do not mutate a state object or launch an untracked coroutine from a handler.
- If you use `send(intent)`, remember it waits for the synchronous transition to commit; it does not wait for effects or asynchronous tasks.

## An effect is received by only one screen

This is expected. The effects stream is bounded and single-consumer: multiple collectors compete for items rather than receiving broadcast copies. Install one lifecycle-aware collector at the UI boundary and route the effect to the appropriate UI behavior. Put durable information—such as validation errors, banners, and loading state—in state instead.

## Search results arrive out of order

Use a stable task key and `ConcurrencyPolicy.Latest` for replaceable work such as search or refresh. Ensure each result carries enough information to reject stale results when the domain requires additional validation. Use `Concurrent` only when tasks are independent; use `Sequential` for ordered same-key operations and `Drop` to ignore duplicate work while a task is active.

## A task is cancelled unexpectedly

- Check whether another task with the same key uses `Latest`.
- Check whether the owning store or its parent was closed.
- Treat cancellation as lifecycle control, not as a retryable failure.
- Do not assume a task is retried after external I/O completes but sending its result intent fails.
- Retry only bounded, recoverable, idempotent operations.

## A child store stops when its parent closes

Check the declared ownership. `OWNED` means the parent connection closes the child; `BORROWED` means it detaches without closing the child. A child supports one active parent connection. Use `closeAndJoin()` when shutdown must await forwarding and owned-child cleanup.

## A child cannot be attached to another parent

Ensure its previous connection has been detached and its forwarding lifecycle has completed. Do not attach one child store to multiple parents concurrently. Make state and effect mappings explicit at each parent boundary.

## Slow observers affect diagnostics

Observer notifications use a bounded ordered background queue, so slow callbacks should not block the serialized transition actor. Check `droppedObserverNotificationCount` and the corresponding dropped-notification diagnostic. Keep synchronous store-created/store-closed registration callbacks short; they are lifecycle callbacks, not background notification delivery.

## State persistence appears to skip intermediate snapshots

Persistence uses a conflated latest-snapshot queue. This is intentional: slow storage writes do not block state transitions, and intermediate snapshots may be coalesced. Persist durable state, not a log of every transition. If every event must be retained, use a separate durable event-storage design.

## Studio does not show a store

Studio does not automatically instrument applications. The host must explicitly install the optional tooling observer, register inspectable stores, and start the loopback server. Confirm the app and desktop client are using the same local connection settings. The loopback transport is intended for trusted local development; do not expose it on a network interface or treat loopback as authentication.

## Still stuck?

Capture the exact Ekam version or source commit, the relevant store configuration, the task key/policy, and a minimal reproduction. Avoid sharing credentials, tokens, or unredacted application state. Check the [FAQ](faq.md), [architecture overview](architecture/overview.md), and [testing tutorial](tutorials/04-testing-pyramid.md) before filing an issue.

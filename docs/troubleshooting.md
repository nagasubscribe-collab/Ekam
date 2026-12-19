# Troubleshooting Ekam 1.0

Use this page as a symptom-to-diagnosis guide. Most integration issues come from misunderstanding a bounded queue, single-consumer flow, task policy, or lifecycle owner.

Start with [Lifecycle and concurrency](architecture/lifecycle-and-concurrency.md) for the full runtime sequence and [the testing cookbook](testing/cookbook.md) for deterministic reproductions.

## State does not update

**Symptoms:** UI remains unchanged, a loading indicator never clears, or a user action appears ignored.

**Check:**

1. Did **dispatch(intent)** return `true`? A false return means the store is closed or its bounded intent queue could not accept the intent.
2. Is there an **on<Intent>** handler for the concrete intent type?
3. Does the handler call **reduce { ... }**? Mutating an object already held in state does not create a new immutable state snapshot.
4. Does the async task send a typed result intent back to the store?
5. Does every success/failure path clear the loading state?

**Fix:** keep state immutable; use **reduce** in handlers; perform I/O in **runAsync**; handle repository failure through a typed intent or **onFailure** callback. Use **send(intent)** when the caller must await the transition commit.

## An intent is dropped or a dispatch returns false

The intent queue is bounded by **EkamStoreConfig**. **dispatch** is non-suspending and returns false when the store is closed or the queue is full. A true return means accepted into the queue, not committed.

**Fix:** do not blindly retry every rejected action. Decide whether the caller should disable/retry the action, use suspending **send**, or increase capacity after measuring the expected burst. Observe the dropped-intent diagnostic and queue metrics. Avoid hiding overload by making queues arbitrarily large.

## An effect is received by only one screen

This is expected. **effects** is a bounded single-consumer stream. Multiple collectors compete for items; they do not each receive a copy.

**Fix:** install one lifecycle-aware collector at the feature/UI boundary and route the effect to the correct UI behavior. Put durable information—validation errors, banners, loading state, dialog visibility—in state. Do not use effects as a state synchronization channel.

## Runtime events appear to disappear

The runtime **events** flow is also single-consumer, not a broadcast. If multiple diagnostics consumers need independent delivery, register **StoreObserver** implementations instead. Observer notifications are delivered in order on a bounded background queue; slow observers do not block the serialized actor, but queue overflow is counted and diagnosed.

Keep synchronous store-created/store-closed registration callbacks short. They are lifecycle callbacks, not background notification delivery.

## Search results arrive out of order

**Cause:** requests for one logical operation use independent keys or a policy that permits overlap.

**Fix:** use one stable key and **ConcurrencyPolicy.Latest** for replaceable work such as search or refresh. If the domain needs stronger guarantees, include a request/version token in the result intent and reject stale results in the handler. Use **Concurrent** only when tasks are independent, **Sequential** for ordered same-key operations, and **Drop** to suppress duplicate work while a task is active.

## A task is cancelled unexpectedly

**Check:**

- Another same-key task may have started with **Latest**.
- The owning store or parent may have begun shutdown.
- A task may have been explicitly cancelled by its owner.
- A cancellation exception may be caught too broadly and incorrectly converted into a normal failure.

**Fix:** allow cancellation to propagate. Cancellation is lifecycle control, not a retryable failure. Do not catch **Throwable** and turn it into a success/failure intent without rethrowing cancellation. Use a different key or policy if concurrent execution is actually required.

## A task keeps running after a screen disappears

A screen disappearing does not necessarily mean its ViewModel/store owner has ended. That is expected for configuration changes and retained navigation back stacks. Conversely, a store created in a composable or a coroutine launched outside the store may outlive the UI unexpectedly.

**Fix:** create the store in a ViewModel or explicit feature owner. Track store work with **runAsync**. Use **WhileSubscribed** event sources when the stream should stop after the last state subscriber leaves. Close the store when the actual owner ends.

## A store leaks or shutdown never completes

**Common causes:** untracked coroutines, blocking non-cancellable calls, a child forwarding job that cannot finish, or a resource that is not closed by its owner.

**Fix:**

- Keep store lifetime attached to a ViewModel/feature scope.
- Do not launch independent work from handlers.
- Use cancellable repository APIs; isolate blocking calls appropriately.
- Use **closeAndJoin()** when deterministic cleanup is required.
- Check child ownership and ensure a borrowed child is not accidentally expected to close with its parent.

## A child store stops when its parent closes

Check the ownership declaration:

- **OWNED:** the parent connection closes the child.
- **BORROWED:** the parent detaches the connection but leaves the child running.

A child supports one active parent connection. Do not attach the same child to multiple parents concurrently. Map child state/effects explicitly; returning null intentionally ignores that update/effect.

## A child cannot be attached to another parent

The previous connection may still be active or its forwarding lifecycle may not have completed.

**Fix:** detach/close the old connection and await cleanup before attaching the child elsewhere. Avoid racing parent teardown against child reattachment. Add a deterministic barrier-based test for the expected ordering.

## Retry does not happen, or an operation happens twice

Retry is opt-in and bounded. A failure must satisfy the retry predicate. Cancellation is never retried. A retry repeats the external operation; if a request may have reached the server before the client lost the response, a retry can duplicate a write.

**Fix:** retry only recoverable failures and use idempotency keys for non-idempotent writes. Test attempt count and backoff with virtual time. Ekam does not replay external work merely because routing the result intent failed during store shutdown.

## Persistence appears to skip intermediate states

Persistence uses a conflated latest-snapshot queue. This is intentional: slow storage does not block transitions, and intermediate snapshots may be coalesced.

**Fix:** persist durable current state, not every transition. If every event must be retained, use a separate durable event log/repository. Test that the final snapshot is persisted and that storage failure does not roll back committed state.

## SavedStateHandle restores the default state

Check the **StateSaver** schema version, key prefix, supported primitive value types, and configured payload size. The Android bridge falls back to the provided default state for invalid, unsupported, oversized, or newer saved schemas.

**Fix:** keep saved payload small, version the schema, implement migration for supported older versions, and test restore/migration with Robolectric. Do not store credentials, large result lists, or database source-of-truth data in SavedStateHandle.

## Studio does not show a store

Studio does not automatically instrument an application. The host must explicitly install the optional tooling observer, register inspectable stores, and start the loopback server. Confirm the application and desktop client use the same local connection settings.

The loopback transport is intended for trusted local development. Do not expose it on a network interface or treat loopback as authentication. Scrubbing history changes the tooling projection only; it does not rewind the live store.

## Still stuck?

Capture the exact source commit or package version, store configuration, task key/policy, relevant lifecycle owner, and a minimal reproduction. Redact credentials, tokens, personal data, and production state before sharing logs or traces.

Read [Architecture overview](architecture/overview.md), [Lifecycle and concurrency](architecture/lifecycle-and-concurrency.md), [Testing cookbook](testing/cookbook.md), [FAQ](faq.md), and [Tutorial 2](tutorials/02-concurrency-and-flows.md) before filing an issue.

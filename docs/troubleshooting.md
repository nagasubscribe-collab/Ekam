# Troubleshooting Ekam 1.0

Use this page as a symptom-to-diagnosis guide. Most integration issues come from misunderstanding a bounded queue, single-consumer flow, `TaskMode`, `@EkamDsl` scope, or lifecycle owner.

Start with [Lifecycle and concurrency](architecture/lifecycle-and-concurrency.md) for the full runtime sequence and [the testing cookbook](testing/cookbook.md) for deterministic reproductions.

## State does not update

**Symptoms:** UI remains unchanged, a loading indicator never clears, or a user action appears ignored.

**Check:**

1. Did `dispatch(action)` return `true`? A `false` return means the store is closed or its bounded action queue could not accept the action.
2. Is there an `on<ConcreteAction>` handler registered for the exact concrete action class? (Supertype/abstract registrations are rejected at build time.)
3. Does the handler call `update { copy(...) }`? Mutating an object already held in state does not emit a new immutable snapshot.
4. Inside `task(...)`, did you call `update { ... }` on success AND in `onError` so `isLoading` is always cleared?

**Fix:** keep state immutable; mutate only via `update { ... }`; perform I/O inside `task(...)`; handle failures in `onError = { ... }`. Use `send(action)` when the caller must await synchronous transition commit.

## `IllegalArgumentException` when creating a store

**Cause:** `StoreBuilder.on<SubAction>` fails fast at build time when:
- You register an abstract class or interface instead of an exact concrete action subtype, OR
- You register two handlers for the same concrete action class, OR
- Two `observe(...)` streams share the same `name`.

The error message includes `Store '<name>'` and the offending type/name so you can fix it immediately.

## Compiler error calling `task(...)` or `emitEvent(...)` inside `update { ... }`

**Cause:** This is intentional! `@EkamDsl` guards `StoreBuilder`, `HandlerScope`, `TaskScope`, and the `update` receiver so side effects cannot be invoked implicitly inside pure synchronous `update { ... }` blocks.

**Fix:** Move `task(...)` and `emitEvent(...)` outside `update { ... }`, directly inside the `on<Action>` / `onStart` / `observe` / `onError` handler body (or call `emitEvent(...)` inside `task { ... }`).

## An action is dropped or `dispatch` returns `false`

The action queue is bounded by `EkamStoreConfig.actionBufferCapacity`. `dispatch` is non-suspending and returns `false` when the store is closed or full (emitting `ActionDroppedEvent` when open). A `true` return means queued, not committed.

**Fix:** Do not blindly retry every rejected action. Decide whether the UI should disable/throttle the trigger, use suspending `send(action)`, or tune capacity after measuring bursts.

## A UI event is received by only one screen

This is expected. `store.events` is a bounded single-consumer stream. Multiple collectors compete for items; they do not each receive copies.

**Fix:** Install one `CollectEvents(viewModel.events)` collector at the route boundary. Put durable UI state—validation errors, dialogs, banners, loading flags—in `state`, not `events`.

## Runtime diagnostics appear to disappear

`store.diagnostics: Flow<StoreEvent>` is also a bounded single-consumer stream, separate from `store.events`. If multiple telemetry consumers need independent delivery, register `StoreObserver` implementations on `EkamRuntime`. Observer notifications run in order on a bounded background queue; overflow increments `droppedObserverNotificationCount` and emits `ObserverNotificationDroppedEvent`.

## Search results arrive out of order

**Cause:** Requests for one logical operation use different keys or `TaskMode.Concurrent`.

**Fix:** Use one stable key and `TaskMode.Latest` (with optional `debounce = 300.milliseconds`). Ekam cancels the previous task and verifies `taskJob.isActive` under `stateLock` before committing any `TaskScope.update`, `TaskScope.emitEvent`, or `onError` callback, preventing ghost writes. Use `Drop` to ignore duplicate taps while active, `Sequential` for FIFO ordered mutations, and `Concurrent` only for independent requests.

## A task is cancelled unexpectedly

**Check:**
- A newer same-key task started under `TaskMode.Latest`.
- The owning store (or parent `viewModelScope`) closed/cancelled.
- Your task caught `Throwable` or `CancellationException` and swallowed it.

**Fix:** Always allow `CancellationException` to propagate—never swallow it, retry it, or pass it to `onError`.

## A task keeps running after a screen disappears

A screen leaving composition does not immediately close its `ViewModel` during configuration changes or back-stack retention. Conversely, a store created inside a composable or an untracked coroutine may outlive the screen unexpectedly.

**Fix:** Always host standalone stores in a thin `ViewModel` (`store.close()` in `onCleared()`). Keep async work inside `task(...)` and use `ObserveMode.WhileSubscribed(stopTimeout)` for flows that should pause when no UI subscribes to `state`.

## A child store stops (or stays alive) unexpectedly when its parent closes

Check the parent's `onClose` callback (ADR-013):
- **Owned child:** `onClose = { child.close() }` closes the child when the parent closes.
- **Borrowed / shared child:** omitting `child.close()` cancels only the parent's `observe(child.state)` / `observe(child.events)` collectors while leaving the child running.

## Retry does not happen, or an operation runs twice

`TaskRetryPolicy` and `ObserveRetryPolicy` are opt-in and bounded. Failures must match `shouldRetry`, and `CancellationException` is never retried. Retrying re-executes the suspending block, so ensure retried network writes are idempotent (or use idempotency keys).

## Persistence appears to skip intermediate states or restores defaults

Persistence writes run asynchronously on `runtime.dispatchers.io` via a conflated queue—slow storage skips intermediate snapshots and persists the latest state. On Android, `SavedStateHandle.persist(saver, prefix = ...)` falls back to `initialState` if the saved schema version is incompatible, unrecognized, or exceeds the payload budget.

**Fix:** Persist compact durable user input/drafts only, bump `schemaVersion` with a `migrate(...)` implementation when changing keys, and store durable domain records in repositories/databases.

## Studio does not show a store

Studio does not auto-instrument apps. Install the optional tooling observer via `Ekam.configure { installTooling() }`, register inspectable stores, and start the loopback transport on trusted local development builds only. Time-travel scrubbing updates only the inspector's historical projection—never live `store.state`.

## Still stuck?

Capture the exact source commit, `EkamStoreConfig`, task key/`TaskMode`, lifecycle owner, and a minimal `StoreTestHarness` reproduction. Always redact credentials, tokens, and PII before sharing traces.

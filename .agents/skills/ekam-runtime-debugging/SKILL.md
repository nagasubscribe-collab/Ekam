---
name: ekam-runtime-debugging
description: Diagnose Ekam state, task, observe-stream, child-store, persistence, observer, and lifecycle failures using source and correlated runtime evidence.
---

# Ekam runtime debugging

Use for concurrency bugs, missing/duplicated transitions, stale results, cancellation, debounce, retry, observe-stream reconnects, child lifecycle, persistence, observer delivery, and shutdown failures.

## Evidence-first diagnosis
1. Record exact repository SHA and Ekam API version.
2. Reproduce with a focused deterministic test before changing production code.
3. Read implementation, accepted ADR, tests, and module configuration; do not infer semantics from trace labels or snippets.
4. Separate observed facts, hypotheses, and unknowns, with source/test evidence.
5. Locate the failing layer: core, Android adapter, app repository, tooling projection, test harness, or external infrastructure.

## Reconstruct execution
- Prefer monotonic sequence numbers and causal identifiers over wall-clock timestamps.
- Correlate action acceptance, handler, transition, task scheduling/debounce/attempt, actor-routed `TaskScope.update`/`emitEvent`, `onError`, `observe` emissions, persistence, observer notification, and close events.
- Check task identity and concurrency key. Distinguish scheduled, started, superseded, cancelled, retried, failed, and completed.
- Verify cancelled task coroutines cannot commit ghost writes (`taskJob.isActive` check before actor commit) and commit failures (`TaskActorCommitException`) do not trigger retries of completed async I/O.
- `dispatch` reports bounded queue acceptance (`Boolean`); `send` waits for synchronous handler commit/failure. Neither waits for async tasks.
- Inspect queue capacity (`actionBufferCapacity`, `eventBufferCapacity`, `diagnosticBufferCapacity`, `observerBufferCapacity`), overflow, and drop counters (`droppedEventCount`, `droppedDiagnosticCount`, `droppedObserverNotificationCount`).
- `StoreObserver` uses a bounded FIFO asynchronous worker and fans out in registration order; lifecycle callbacks are synchronous and exception-isolated.
- `EkamStore.events` (UI events) and `EkamStore.diagnostics` (runtime `StoreEvent`s) are bounded single-consumer streams, not broadcast.
- Runtime event objects are distinct from serialized tooling protocol envelopes.

## Failure-specific checks
### Tasks and observe streams
- Verify key, `TaskMode` (`Latest`, `Sequential`, `Drop`, `Concurrent`), and `debounce` duration.
- `CancellationException` from suspending task/observe work must always propagate (never retried or passed to `onError`).
- Check retry limits, backoff, predicates, idempotency; `TaskRetryPolicy` and `ObserveRetryPolicy` are separate.
- Verify `ObserveMode.WhileSubscribed(stopTimeout)` collector lifecycle when UI collectors subscribe/unsubscribe.

### Child stores and shutdown
- Child stores compose via `observe(child.state)` / `observe(child.events)` and explicit `onClose = { child.close() }`.
- Inspect parent/child close ordering, observer completion, and idempotent `close()` / `closeAndJoin()`.

### Persistence
- Verify synchronous restore before exposure (`onStart` runs after restore).
- Inspect schema/version, corrupt-data fallback, write ordering, conflation, and process-death expectations.
- Core uses platform-neutral `StatePersistence<S>`; inspect Android `SavedStateHandleBridge` / `SavedStateHandle.persist(...)` separately.

### Tooling
- Confirm tooling is opt-in and outside core dependency graph.
- Time travel changes inspector historical projection, not live state or application side effects.

## Fix safely
1. Add deterministic regression test for the failing sequence.
2. Fix the smallest underlying cause; avoid arbitrary delays, broad catches, or global locks without evidence.
3. Preserve synchronous pure handlers and `@EkamDsl` fences.
4. Isolate ordinary observer callback exceptions; do not swallow fatal JVM errors or `CancellationException`.
5. Verify bounded resources, cleanup, and idempotent close.
6. Run focused tests, then relevant module/consumer suites and inspect CI for the exact candidate SHA.

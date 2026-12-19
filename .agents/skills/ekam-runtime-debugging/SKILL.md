---
name: ekam-runtime-debugging
description: Diagnose Ekam state, task, event-source, child-store, persistence, observer, and lifecycle failures using source and correlated runtime evidence.
---

# Ekam runtime debugging

Use for concurrency bugs, missing/duplicated transitions, stale results, cancellation, retry, event-source reconnects, child lifecycle, persistence, observer delivery, and shutdown failures.

## Evidence-first diagnosis
1. Record exact repository SHA and Ekam API version.
2. Reproduce with a focused deterministic test before changing production code.
3. Read implementation, accepted ADR, tests, and module configuration; do not infer semantics from trace labels or snippets.
4. Separate observed facts, hypotheses, and unknowns, with source/test evidence.
5. Locate the failing layer: core, Android adapter, app repository, tooling projection, test harness, or external infrastructure.

## Reconstruct execution
- Prefer monotonic sequence numbers and causal identifiers over wall-clock timestamps.
- Correlate intent acceptance, handler, transition, task scheduling/attempt, result intent, effect, child forwarding, persistence, observer notification, and close events.
- Check task identity and concurrency key. Distinguish scheduled, started, superseded, cancelled, retried, failed, and completed.
- Verify superseded task results cannot overwrite newer state; inspect cancellation and reducer guards.
- `dispatch` reports bounded queue acceptance; `send` waits for synchronous transition commit/failure. Neither waits for effects/tasks.
- Inspect queue capacity, overflow, rejection/drop counters, and caller handling of dispatch results.
- `StoreObserver` uses a bounded FIFO asynchronous worker and fans out in registration order. Saturation can drop and account for diagnostics; callbacks do not run on the serialized actor.
- Store lifecycle callbacks are synchronous and exception-isolated; do not conflate them with async transition/task diagnostics.
- `EkamStore.events` is bounded single-consumer; multiple collectors compete. It is not broadcast.
- Runtime event objects are distinct from serialized tooling protocol envelopes.

## Failure-specific checks
### Tasks and event sources
- Verify key and `Latest`, `Sequential`, `Drop`, or `Concurrent` policy.
- Cancellation from suspending task/source work must propagate.
- Check retry limits, backoff, predicates, idempotency; task and event-source retry are separate.
- Inspect `onFailure` without hiding original failure or swallowing cancellation.

### Child stores and shutdown
- A child has one active parent connection. Verify mappings and `OWNED` / `BORROWED` ownership.
- Inspect attach/detach, parent/child close, collector completion, and idempotent cleanup.
- Parent shutdown closes owned children and detaches borrowed children.

### Persistence
- Verify synchronous restore before exposure.
- Inspect schema/version, corrupt-data fallback, write ordering, conflation, and process-death expectations.
- Core uses platform-neutral `StatePersistence<S>`; inspect Android SavedStateHandle adapter separately.

### Tooling
- Confirm tooling is opt-in and outside core dependency graph.
- Time travel changes inspector historical projection, not live state or application side effects.
- Distinguish missing runtime evidence from a runtime defect.

## Fix safely
1. Add deterministic regression test for the failing sequence.
2. Fix the smallest underlying cause; avoid arbitrary delays, broad catches, or global locks without evidence.
3. Preserve synchronous pure handlers and one logical transition per matched handler.
4. Isolate ordinary observer callback exceptions; do not swallow fatal JVM errors or cancellation from suspending work.
5. Verify bounded resources, cleanup, and idempotent close.
6. Run focused tests, repeat race-sensitive tests when useful, then relevant module/consumer suites.
7. Inspect CI for the exact candidate SHA.

## Privacy and reporting
Treat source and traces as private. Redact credentials, personal data, and sensitive fields before external processing. Raw and redacted traces both require explicit external trace consent. `:ekam-ai-api` enforces consent but does not redact or collect context. Report proven facts, unknowns, regression tests, exact verification, and remaining hypotheses.

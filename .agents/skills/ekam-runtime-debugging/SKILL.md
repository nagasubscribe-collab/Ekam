---
name: ekam-runtime-debugging
description: Diagnose Ekam state, task, event-source, child-store, persistence, and lifecycle failures using source and correlated runtime evidence.
---

# Ekam runtime debugging

Use this skill for concurrency bugs, missing or duplicated state changes, stale results, cancellation problems, crashes, event-source reconnects, child-store lifecycle issues, and persistence restoration.

## Evidence-first diagnosis

1. Identify the exact Ekam version and source revision.
2. Reproduce the issue with a focused test before changing production code.
3. Read the relevant runtime implementation and ADR. Do not infer semantics from a trace label or documentation snippet alone.
4. Separate confirmed facts from hypotheses. Include the evidence for each claim.

## Reconstruct the execution

- Prefer monotonic sequence numbers and causal identifiers over wall-clock timestamps.
- Correlate intent, transition, task scheduling, task attempt, emitted result intent, effect, child forwarding, and close events where available.
- Check task identity and concurrency key, not just task class names.
- Distinguish a task being scheduled, started, superseded, cancelled, retried, failed, and completed.
- Check whether cancellation is propagated rather than swallowed or converted into an ordinary failure.
- Check whether a result emitted by an old task can still be accepted by the reducer.
- For child stores, inspect ownership, parent close, child close, detach, collector completion, and attach races.
- For event sources, distinguish upstream collection failures from downstream intent-processing failures.
- For persistence, inspect restore-before-first-transition ordering, schema version, corruption fallback, and write ordering.

## Fix safely

1. Create a deterministic regression test that reproduces the failing sequence.
2. Fix the smallest underlying cause; do not mask it with delays, broad catches, or global locks without proof.
3. Preserve reducer purity and one-transition semantics.
4. Ensure synchronous observer/diagnostic callback exceptions cannot corrupt core state or cancel the actor; preserve cancellation propagation from suspending tasks/event-source collection and do not swallow fatal JVM errors.
5. Verify resource cleanup and idempotent close behavior.
6. Run the focused test repeatedly if scheduling or races are involved, then run the relevant module and consumer suites.

## Privacy and reporting

- Treat project source and runtime traces as private.
- Redact tokens, credentials, personal data, and sensitive payload fields before any external AI provider sees them.
- Do not reproduce raw secrets in a diagnosis.
- State what the trace proves, what it cannot prove, the regression test added, and the exact verification results.

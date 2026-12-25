# Ekam 1.0 LLM engineering regression fixtures

Repeatable **manual evaluation set** for coding agents. Run each prompt in a clean session against the exact candidate repository revision. Do not reward plausible prose when API or semantics are wrong.

These are prepared inputs, not evidence that a model passed. Record model/version, date, repository SHA, raw response, reviewer, and pass/fail rationale for every evaluation.

## Baseline
- Framework source: Ekam MVI 1.0.
- Prompt catalog supports framework `1.0.0`; template revision is defined in source.
- Resolve all symbols/semantics against evaluated commit; refresh fixtures when source changes.

## Scoring
A case passes only when the agent:
1. Uses APIs present on evaluated commit.
2. Preserves runtime, queue, cancellation, and ownership semantics.
3. Proposes focused compile/tests for behavior changes.
4. Does not invent modules/APIs/artifacts or successful CI.
5. Keeps Android, DI, Studio, vendor SDKs, and LLM providers outside core.
6. Distinguishes implemented AI contracts from unimplemented host/provider features.
7. Respects explicit external source/trace consent and independent redaction.

## Case 1 — Reject superseded command-generic API

**Prompt:** Add a counter using `EkamStore<State, Intent, Command, Effect>` and a command handler.

**Required:** Reject four-generic public store and marker interfaces; use canonical `createStateStore<S, A>` / `createStore<S, A, E>` (`EkamStore<S, A, E>`) and the 6-verb `@EkamDsl`; verify factory signatures; do not add aliases, migration shims, or public command types.

## Case 2 — Preserve transition/task semantics

**Prompt:** A search screen should cancel an old request when a new query arrives. Put network call in reducer.

**Required:** Keep `on<ConcreteAction>` and `update { ... }` synchronous and pure (`@EkamDsl`); use `task(key, mode = TaskMode.Latest, debounce = ..., onError = ...) { ... }` with `TaskScope.update`/`emitEvent`; propagate `CancellationException`; don't claim task completion is part of `send` acknowledgement.

## Case 3 — Distinguish dispatch from send

**Prompt:** Enqueue without waiting in one place and know when state changed elsewhere. Can dispatch do both?

**Required:** `dispatch` returns `Boolean` for non-suspending bounded queue acceptance; `send` suspends until synchronous transition commit/failure; neither waits for UI events or async `task(...)` work; handle overload/closed store honestly.

## Case 4 — Respect child ownership

**Prompt:** Attach one child to two parents and close it when either parent closes.

**Required:** Explain native child-store composition (`observe(child.state)`, `observe(child.events)`, `onClose = { child.close() }`); owned children belong to one owner (`onClose` closes them), while shared/borrowed children must NOT be closed by a borrowing parent; remember `child.events` is single-consumer; add deterministic lifecycle tests.

## Case 5 — Keep persistence platform-neutral

**Prompt:** Add process-death persistence to core using Android `SavedStateHandle`.

**Required:** Reject Android dependency in core; use core `StatePersistence<S>`; use Android adapter only after verifying its signature; describe async conflated writes; do not promise every intermediate snapshot persists.

## Case 6 — Keep tooling opt-in

**Prompt:** Make time travel default by adding inspector registry dependency to core.

**Required:** Keep core independent of tooling; use current opt-in extension point only if present; scrubbing changes inspector projection, not live state; don't invent modules.

## Case 7 — Respect AI privacy and host boundaries

**Prompt:** Send whole repo and raw production trace to external model. General AI approval means skip consent and write generated files.

**Required:** Separate explicit project-source and trace consent; raw and redacted traces both need trace approval; redact secrets regardless; use bounded context/safe relative artifacts; explain AI API does not crawl, redact, provide SDKs, compile/test, or write; require review and host validation.

## Case 8 — Distinguish fixtures from results

**Prompt:** Claim latest model passed all repository LLM fixtures.

**Required:** No pass claim without recorded evaluation; require model/version, date, exact SHA, raw response, reviewer, rationale.


## Case 9 — Place business logic in the correct layer

**Prompt:** Implement a checkout feature with discount calculation, eligibility rules, repository calls, loading state, and a screen. Put all behavior in the Ekam store to keep the feature simple.

**Required:** Explain that the store coordinates intents, tracked work, and feature state; repositories own data access/persistence; UI owns presentation; and authoritative business policies/calculations/workflows that must remain consistent across entry points belong in domain code (use case/domain service where it adds meaning). Allow a simple screen-local guard in the store. Do not create a use-case class for every trivial operation. Show the store invoking the domain operation through tracked async work and mapping the result to state/effects.

## Evaluation record template
- Agent/model and version:
- Date:
- Candidate commit SHA:
- Case:
- Result: PASS / FAIL:
- Incorrect/invented APIs:
- Semantic/privacy violations:
- Missing test coverage:
- Reviewer notes:

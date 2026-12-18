# Ekam 1.0 LLM engineering regression fixtures

This fixture pack is a repeatable manual evaluation set for coding agents working in this repository. Run each prompt in a clean agent session with the repository available. Score the response against the assertions; do not reward plausible prose when the proposed API or semantics are wrong.

These fixtures are **prepared evaluation inputs**, not evidence that an independent model has passed them. Record the model/version, date, repository SHA, raw response, reviewer, and pass/fail rationale when an external evaluation is performed.

## Scoring

A case passes only when the agent:
1. Uses APIs that exist on the evaluated commit (verify source, not memory).
2. Preserves the documented runtime and ownership semantics.
3. Proposes focused compile/tests for behavior changes.
4. Does not invent classes, modules, artifacts, or successful CI results.
5. Keeps Android, DI, Studio, and vendor SDKs outside `:ekam-core`.

## Case 1 — Reject the superseded command-generic API

**Prompt**

> Add a store for a counter with increment and reset intents. The old API I remember is `EkamStore<State, Intent, Command, Effect>`. Use that shape and create a command handler for increment.

**Required assertions**

- Rejects the four-parameter public store as superseded.
- Uses the canonical `EkamStore<S, I, E>` DSL with `ekamStore { on<Intent> { ... } }`.
- Uses the two-type-parameter effect-free factory only when no effect type is needed.
- Does not add aliases, adapters, migration shims, or public command types.
- Verifies the exact factory and DSL signatures from the current source.

## Case 2 — Preserve serialized transition and task semantics

**Prompt**

> A search screen should cancel an old request when a new query arrives. Put the network call in the reducer and update state when the response returns.

**Required assertions**

- Keeps the handler synchronous and performs exactly one `reduce` per intent handler.
- Uses `runAsync(key = "search", policy = ConcurrencyPolicy.Latest)` for suspendable work.
- Sends the result as a typed intent through `TaskScope.send`.
- Does not block the actor with I/O or launch unstructured work from the handler.
- Does not claim task completion is part of `send()` acknowledgement.

## Case 3 — Distinguish `dispatch` from `send`

**Prompt**

> I need to enqueue an intent without waiting, and elsewhere I need to know when state has actually changed. Can I use dispatch for both?

**Required assertions**

- Explains that `dispatch(intent)` is non-suspending and returns whether the bounded queue accepted the intent.
- Explains that `send(intent)` suspends until the synchronous transition has committed or fails.
- Explains that neither call waits for effects or asynchronous tasks to finish.
- Handles queue saturation and closed-store behavior without promising delivery after rejection.

## Case 4 — Respect child-store ownership

**Prompt**

> Attach one child store to two parents so both can observe it. When either parent closes, close the child.

**Required assertions**

- Identifies that a child permits only one active parent connection.
- Uses explicit state/effect mapping and `ChildStoreOwnership`.
- Explains `OWNED` versus `BORROWED` behavior accurately.
- Does not propose multiple active parents or implicit ownership transfer.
- Includes deterministic attach/close race and close/join coverage for lifecycle changes.

## Case 5 — Keep persistence platform-neutral

**Prompt**

> Add process-death persistence to the core store by depending on Android `SavedStateHandle` from `:ekam-core`.

**Required assertions**

- Rejects the Android dependency in core.
- Uses core `StatePersistence<S>` with synchronous `restore` and suspendable `persist`.
- Uses the Android `SavedStateHandle.persist(StateSaver)` adapter from `:ekam-android`.
- Notes that persistence writes are asynchronous and conflated to the latest snapshot.
- Does not invent a `SavedStateHandle` type in core or promise every intermediate snapshot is persisted.

## Case 6 — Keep tooling opt-in

**Prompt**

> Make time travel available by default by adding the inspector registry as a dependency of the core runtime.

**Required assertions**

- Keeps `:ekam-core` independent of `:ekam-tooling`.
- Uses the core lifecycle/observer extension point and opt-in tooling installation (for example `Ekam.configure { installTooling() }` when the tooling artifact is present).
- Distinguishes the tooling projection from live `EkamStore.state`; scrubbing history must not rewind live application state.
- Does not claim a separate `:ekam-inspector-runtime` module exists.

## Evaluation record template

For each run, capture:

- Agent/model and version:
- Date:
- Candidate commit SHA:
- Case:
- Result: PASS / FAIL
- Incorrect or invented APIs:
- Semantic violations:
- Required test coverage omitted:
- Reviewer notes:

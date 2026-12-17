# ADR-014: Ekam 1.0 public architecture ratification

- **Status:** Accepted for Ekam 1.0 implementation
- **Date:** 2026-12-16
- **Decision owner:** Project owner
- **Scope:** Public authoring model, runtime configuration, event contracts, retry, and persistence boundaries

## Context

The Ekam 1.0 production plan proposed a clean-break public API and runtime architecture, with D2–D9 held as explicit project-owner decision gates. The project owner approved D2–D9 on 2026-12-16. This ADR records that approval so implementation, examples, documentation, and validation share one source of truth.

## Decisions

The following decisions are approved:

1. **D2 — One progressive authoring DSL.** A single canonical DSL serves both simple and advanced stores. Advanced capabilities extend the same authoring model rather than requiring consumers to rewrite a feature into a separate reducer/command API.
2. **D3 — No public command generic.** Remove the command type parameter from the public store/ViewModel contract. Preserve typed internal task descriptors, scheduler identity, concurrency policy, and diagnostics.
3. **D4 — Synchronous pure reducers.** Reducers remain synchronous and pure. One matched intent handler produces one logical state transition; I/O, suspension, dispatchers, clocks, and coroutine launches stay outside the reducer phase.
4. **D5 — Extensible public StoreEvent.** The public runtime event root is extensible and not a sealed hierarchy. Consumers must not be forced to exhaustively handle every event added by the framework.
5. **D6 — Runtime/wire separation.** Runtime events are distinct from the ADR-012 serialized tooling protocol. An adapter maps runtime events to wire envelopes; the protocol version changes only when the serialized wire contract changes.
6. **D7 — Immutable injectable runtime configuration.** Use immutable, injectable `EkamRuntime` / `EkamStoreConfig` configuration. No mandatory mutable process-global configuration API.
7. **D8 — Separate retry policies.** Task retry and event-source retry remain distinct policies because their lifecycles and failure semantics differ. They may share backoff primitives, clocks, and delay infrastructure.
8. **D9 — Platform-neutral persistence.** Core exposes a platform-neutral persistence port. Android-specific `SavedStateHandle` integration belongs in `:ekam-android`.

## Required implementation constraints

Approval establishes the architectural direction; it does not waive compile-time proof or define every low-level signature. Before stabilizing the API, implementation must specify and test:

- DSL type inference, handler matching, duplicate registration, and JVM erasure.
- Task result routing, task identity, cancellation, exception isolation, and concurrency semantics.
- Atomicity and exception behavior for the single logical transition.
- Event payload stability, bounded asynchronous observer ordering, overflow accounting, delivery guarantees, and observer-failure isolation.
- `send` commit acknowledgement versus `dispatch` queue acceptance; neither API waits for effects or async tasks.
- Shutdown ordering: persistence and observer queues drain before `onStoreClosed` and `onClose` callbacks.
- Runtime defaults, bounded capacities, dispatcher/clock injection, ownership, and shutdown.
- Task and event-source retry limits, jitter, cancellation, and testability.
- Persistence restore barrier, schema versioning, corruption handling, write ordering, and process-death behavior.

These are implementation contracts to be made explicit in API documentation and executable tests. Do not infer unspecified behavior from illustrative snippets.

## Consequences

- D2–D9 are no longer approval blockers; the implementation may proceed against these decisions.
- Public API signatures remain subject to compile-tested prototypes and the repository's acceptance gates.
- The 1.0 samples and Showcase must migrate to the actual implemented API, not illustrative or placeholder APIs.
- The clean-break policy in ADR-001/D1 remains in force; no 1.0 compatibility layer or migration guide is required.
- This approval does not authorize merging PR #58 or publishing a stable 1.0.0 release. Those remain separate explicit approvals.

## Alternatives considered

- Retain separate simple and advanced authoring APIs: rejected in favor of one progressive DSL.
- Keep a public command generic: rejected; typed task descriptors remain internal.
- Permit suspending or impure reducers: rejected to preserve deterministic serialized transitions.
- Seal the public event root: rejected to allow framework evolution without exhaustive downstream breakage.
- Use one retry policy for tasks and streams: rejected because their lifecycle semantics differ.
- Put Android persistence types in core: rejected to keep core platform-neutral.
- Require mutable global runtime configuration: rejected in favor of injectable immutable configuration.

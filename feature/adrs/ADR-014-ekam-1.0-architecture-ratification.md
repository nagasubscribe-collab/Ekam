# ADR-014: Ekam 1.0 public architecture ratification

- **Status:** Accepted for Ekam 1.0 implementation
- **Date:** 2026-12-16
- **Decision owner:** Project owner
- **Scope:** Public authoring model, runtime configuration, event contracts, retry, and persistence boundaries

## Context

The Ekam 1.0 production plan proposed a clean-break public API and runtime architecture, with D2–D9 held as explicit project-owner decision gates. The project owner approved D2–D9 on 2026-12-16. This ADR records that approval so implementation, examples, documentation, and validation share one source of truth.

## Decisions

The following decisions are approved:

1. **D2 — One progressive authoring DSL.** A single canonical DSL serves both simple and advanced stores. Advanced capabilities extend the same authoring model rather than requiring consumers to rewrite a feature into a separate reducer/command API. The builder exposes explicit `source(eventSource)`, `persist(port)`, `child(...)`, and `onStart { ... }` blocks alongside typed `on<Intent>` handlers. A `StateStore<S, I, E>` typealias names the canonical store contract without introducing a second implementation.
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

## Observability surface distinction

Ekam intentionally exposes three different observation contracts:

1. **`StoreObserver`:** runtime-wide, ordered, bounded asynchronous fan-out to each registered observer. It is for cross-cutting diagnostics and tooling adapters.
2. **`EkamStore.events`:** a per-store bounded single-consumer flow. Multiple collectors compete for events; it is not broadcast.
3. **Tooling protocol:** versioned serialized wire envelopes produced by an adapter. Runtime objects and protocol payloads are not interchangeable.

The storeId-bearing lifecycle and intent callbacks are the identity-aware entry points invoked by the runtime. Name-only overloads are convenience hooks for observers that deliberately aggregate stores by display name and do not need to distinguish duplicate-named instances. Lifecycle callbacks are synchronous and exception-isolated; intent/task/transition diagnostics use the asynchronous observer queue and may be dropped under queue saturation.

## Consequences

- D2–D9 are no longer approval blockers; the implementation may proceed against these decisions.
- Public API signatures remain subject to compile-tested prototypes and the repository's acceptance gates.
- The 1.0 samples and Showcase must migrate to the actual implemented API, not illustrative or placeholder APIs.
- The clean-break policy in ADR-001/D1 remains in force; no 1.0 compatibility layer or migration guide is required.
- **Historical approval boundary (2026-12-16):** At the time this ADR was accepted, it did not authorize merging the implementation or publishing a stable 1.0.0 release; those required separate approvals. The implementation has since been merged into `main`. This ADR does not itself authorize stable package publication, which remains a separate release decision.

## Alternatives considered

- Retain separate simple and advanced authoring APIs: rejected in favor of one progressive DSL.
- Keep a public command generic: rejected; typed task descriptors remain internal.
- Permit suspending or impure reducers: rejected to preserve deterministic serialized transitions.
- Seal the public event root: rejected to allow framework evolution without exhaustive downstream breakage.
- Use one retry policy for tasks and streams: rejected because their lifecycle semantics differ.
- Put Android persistence types in core: rejected to keep core platform-neutral.
- Require mutable global runtime configuration: rejected in favor of injectable immutable configuration.

## Ratified runtime semantics

The implementation resolves the operational contracts left open above as follows:

1. **Handler matching:** an exact runtime intent-class registration always wins. If there is no exact match, Ekam selects the unique most-specific assignable registered type. If multiple incomparable supertypes match, processing fails with an ambiguity error; registration order is never a tie-breaker. A missing handler follows `EkamStoreConfig.failOnUnhandledIntent`.
2. **Observer delivery:** transition/task/persistence diagnostics are enqueued to one bounded FIFO worker and fanned out to registered observers in registration order. User observer callbacks never execute on the serialized intent actor. If the queue is full, the notification is dropped and `droppedObserverNotificationCount` plus a runtime drop event record the loss. Observer exceptions are isolated per observer. Store-created/store-closed lifecycle callbacks are synchronous, exception-isolated lifecycle hooks outside the intent actor.
3. **Intent acknowledgement:** `dispatch(intent)` means queue acceptance only and returns immediately with a Boolean; it does not acknowledge processing. `send(intent)` suspends until the intent has been processed and its synchronous state transition committed, or throws if processing fails/cancellation/closure prevents that commit. Neither API waits for effects or asynchronous tasks started by the transition.
4. **Time travel:** capture, replay, and restoration controls remain in the opt-in tooling module/API. They are not added to the ordinary store authoring surface or core's default consumer dependency graph.

These semantics are part of the 1.0 contract and must remain covered by focused regression tests and API documentation. Observer delivery is intentionally best-effort under configured queue saturation; applications requiring durable business events must model them as state or application-owned streams, not diagnostics.


## Canonical DSL configuration semantics

The progressive builder configuration blocks have the following lifecycle contract:

- **`source(source)`:** registers a uniquely named event source. Event-source collection starts after child connections and startup hooks have been installed, then follows the source's subscription policy.
- **`persist(port)`:** permits one platform-neutral `StatePersistence<S>` port. `restore(defaultState)` runs synchronously before the store is returned; committed snapshots are written asynchronously through the existing conflated persistence worker. An optional persistence callback runs after the port write.
- **`child(...)`:** declares a child-store connection as part of parent construction. State/effect projections and ownership are explicit; parent shutdown closes owned children and detaches borrowed children.
- **`onStart { ... }`:** registers synchronous startup hooks in declaration order. Hooks run after child connections are attached and before event sources start. If a hook fails, construction is aborted and the partially created store is closed.

The factory retains runtime/scope/configuration inputs and explicit low-level source, persistence, and close hooks for advanced programmatic composition. Feature-level composition should use the progressive DSL; configuring the same persistence port through both the factory and `persist(port)` is rejected, and event-source names must remain unique. The DSL blocks are the canonical authoring path, while the factory-level parameters remain final advanced entry points rather than a second store API. These blocks are implemented and covered by canonical-engine tests rather than being illustrative-only API.

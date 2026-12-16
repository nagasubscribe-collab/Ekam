# ADR-013: 2.0-native child-store composition

- **Status:** Accepted for Ekam 2.0 implementation
- **Date:** 2026-12-16
- **Decision owner:** Project owner
- **Scope:** Core composition contract; no 1.0 compatibility requirement

## Context

Ekam 2.0 retains child-store composition as a first-class capability, but does not carry forward an undocumented or implicit connectChild contract. Composition must make state projection, intent routing, effect mapping, ownership, cancellation, and disconnection explicit.

## Decision

Introduce an explicit, closeable child-store connection contract in core. A connection is a unidirectional bridge between an owning parent scope and one child store:

1. Child state is observed as a read-only stream and explicitly projected to a parent intent; the connection never mutates either store's state directly.
2. Child effects are observed through the child's single-consumer effect stream and explicitly mapped to a parent intent. Returning null intentionally consumes and filters that effect; there is no implicit effect collector or default mapper.
3. The connection does not route parent intents into the child. Callers that need to send child intents must use the child's normal serialized `dispatch`/`send` path; reducers are never invoked directly.
4. A connection has one owner and one child. A child store cannot be attached to multiple active owners through the same connection.
5. Closing a connection is idempotent, stops forwarding and collection, and cancels only connection-owned jobs.
6. Child-store closure is governed by an explicit ownership policy. OWNED closes the child when the connection closes; BORROWED only detaches. No implicit ownership.
7. Parent/connection cancellation is cooperative. No blocking joins occur on the caller's thread; an explicit suspending close-and-join operation is provided where deterministic completion is required.
8. State and effect forwarding are lifecycle-bound to the supplied parent scope. Child task/source failures remain isolated by the child's supervisor and are surfaced through the configured failure callback; they do not silently cancel the parent.
9. Persistence and time travel remain owned by the individual stores. A connection does not merge snapshots or create a shared persistence namespace.

The initial public surface will be a small core contract (EkamChildConnection, ChildStoreOwnership, and a factory/binding API) rather than a DSL-only child declaration. DSL sugar may be added only after the primitive contract is proven.

## Required tests

- parent cancellation closes connection and its collectors;
- OWNED closes child; BORROWED leaves child usable;
- repeated close is safe;
- close-and-join waits for connection jobs and owned child shutdown;
- child-state projection updates the parent through its serialized intent actor without mutating either store directly;
- explicit child-intent dispatch preserves the child's serialized actor ordering;
- mapped effects preserve order and are delivered at most once through the configured route;
- a null effect mapping intentionally consumes the child effect without forwarding it;
- effect mapper/handler failure is isolated and reported;
- child task/source failure does not cancel parent;
- parent cancellation closes the connection and its forwarding jobs;
- cancellation during state/effect forwarding does not leak jobs;
- child completion automatically detaches the connection;
- duplicate attachment/ownership misuse is rejected;
- failed attachment does not transfer ownership or close the child;
- time travel and persistence remain local to each store.

## Consequences

- Child composition remains in the 2.0 capability set with explicit lifecycle semantics.
- The old implicit connectChild behavior is not preserved as a compatibility shim.
- Core remains platform-neutral; no Android lifecycle dependency is introduced.
- Exact Kotlin factory signatures must be compile-tested for inference and JVM erasure before stabilization.
- Documentation and sample coverage are required before the capability is considered complete.

## Alternatives considered

- Exclude child composition from 2.0: rejected because the project owner explicitly requested a new native contract.
- Implicitly close every child: rejected because it makes borrowed/shared ownership unsafe.
- Automatically broadcast child effects: rejected because effects are one-shot and must have a single explicit delivery route.
- Merge parent and child persistence/time-travel histories: rejected as ambiguous and outside the connection's responsibility.
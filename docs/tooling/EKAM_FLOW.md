# Ekam Flow

## Current implementation

The Flow milestone provides the pure Kotlin `:ekam-flow-model` module.

- `FlowNode` models stores, actions, state transitions, UI events, observed streams, and task lifecycle diagnostics.
- `FlowEdge` represents directed relationships with explicit evidence provenance.
- `FlowGraph` validates unique node IDs and all edge endpoints, and defensively copies node/edge lists.
- `FlowGraphBuilder` builds validated graphs.
- `RuntimeFlowGraphRecorder` projects the versioned Ekam tooling event stream into an observed graph.

The public authoring API is the Unified 6-Verb `EkamStore<S, A, E>` DSL (`createStore` / `createStateStore`): synchronous `on<Action>` handlers commit transitions via `update`, while `task(...)` schedules internal typed task descriptors. A graph node labelled `COMMAND` is a wire/graph vocabulary label for task lifecycle diagnostics; it does not imply a public command type or command generic.

## Evidence semantics

- `STATIC_ANALYSIS`: a source analyzer found a possible relationship.
- `RUNTIME_OBSERVED`: the relationship was seen in a recorded execution.
- `DEVELOPER_DECLARED`: metadata explicitly supplied by the application author.

The runtime recorder emits only `RUNTIME_OBSERVED` edges. It does not infer possible branches or dead code. A graph's absence of an edge means only that the relationship was not represented in the events supplied to that recorder.

## Runtime graph mapping

- Action received -> action/intent node.
- Transition committed -> state-transition node; if its correlation ID resolves to a recorded action, add an action-to-state edge.
- Task scheduled -> task diagnostic node; if its correlation ID resolves to a recorded transition, add a transition-to-task edge.
- Later task lifecycle events update the same node with outcome, attempt, duration, `TaskMode`, and key.

The recorder consumes the serialized ADR-012 tooling protocol, not the in-process `StoreEvent` flow or `StoreObserver` callbacks directly. An adapter maps runtime observations to wire envelopes.

## Observability boundaries

- `StoreObserver` provides ordered, bounded asynchronous fan-out to registered diagnostics observers.
- `EkamStore.events` (UI cues) and `EkamStore.diagnostics` (`StoreEvent`) are separate bounded single-consumer streams.
- Tooling events are versioned wire envelopes with their own IDs, sequence numbers, and correlation metadata.

These are distinct contracts with different delivery and serialization guarantees. Do not treat them as interchangeable event buses.

## Not yet implemented

- Kotlin PSI / Analysis API source scanning.
- Static relationships for handler branches, task declarations, and UI event routing.
- Source navigation integration.
- Static-analysis graph renderer and source navigation for source-analysis edges.
- Architecture-versus-runtime comparison and branch coverage hints.

Static analysis will be implemented separately from the runtime recorder. It must report unsupported constructs rather than guess.

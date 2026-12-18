# Ekam Flow

## Current implementation

The Flow milestone adds the pure Kotlin `:ekam-flow-model` module.

- `FlowNode` models stores, intents, state transitions, effects, event sources, and task/command lifecycle diagnostics. Static-analysis graphs may also represent handler/reducer and effect-handler relationships.
- `FlowEdge` represents directed relationships with explicit evidence provenance.
- `FlowGraph` validates unique node IDs and all edge endpoints, and defensively copies node/edge lists.
- `FlowGraphBuilder` builds validated graphs.
- `RuntimeFlowGraphRecorder` projects the versioned Ekam tooling event stream into an observed graph.

The public authoring API is the progressive `EkamStore<S, I, E>` DSL: synchronous `on<Intent>` handlers create transitions, while `runAsync` registers internal typed task descriptors. A graph node labelled `COMMAND` is a tooling/graph vocabulary label for task lifecycle diagnostics; it does not imply a public `EkamCommand` type or command generic.

## Evidence semantics

- `STATIC_ANALYSIS`: a source analyzer found a possible relationship.
- `RUNTIME_OBSERVED`: the relationship was seen in a recorded execution.
- `DEVELOPER_DECLARED`: metadata explicitly supplied by the application author.

The runtime recorder emits only `RUNTIME_OBSERVED` edges. It does not infer possible branches or dead code. A graph's absence of an edge means only that the relationship was not represented in the events supplied to that recorder.

## Runtime graph mapping

- Intent received -> intent node.
- Transition committed -> state-transition node; if its correlation ID resolves to a recorded intent, add an intent-to-state edge.
- Task scheduled -> task/command diagnostic node; if its correlation ID resolves to a recorded transition, add a transition-to-task edge.
- Later task lifecycle events update the same node with outcome, attempt, duration, policy, and concurrency key.

The recorder consumes the serialized tooling protocol, not the in-process `StoreEvent` flow or `StoreObserver` callbacks directly. An adapter is responsible for mapping runtime observations to wire envelopes.

## Observability boundaries

- `StoreObserver` provides ordered, bounded asynchronous fan-out to registered diagnostics observers.
- `EkamStore.events` is a bounded single-consumer flow; multiple collectors compete for events.
- Tooling events are versioned wire envelopes with their own IDs, sequence numbers, and correlation metadata.

These are distinct contracts with different delivery and serialization guarantees. Do not treat them as interchangeable event buses.

## Not yet implemented

- Kotlin PSI / Analysis API source scanning.
- Static relationships for handler branches, task declarations, and effect routing.
- Source navigation integration.
- Static-analysis graph renderer and source navigation for source-analysis edges.
- Architecture-versus-runtime comparison and branch coverage hints.

Static analysis will be implemented separately from the runtime recorder. It must report unsupported constructs rather than guess.

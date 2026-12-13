# Ekam Flow

## Current implementation

The first Flow milestone adds the pure Kotlin `:ekam-flow-model` module.

- `FlowNode` models stores, intents, reducers, state, commands, effects, effect handlers, and event sources.
- `FlowEdge` represents directed relationships with explicit evidence provenance.
- `FlowGraph` validates unique node IDs and all edge endpoints, and defensively copies node/edge lists.
- `FlowGraphBuilder` builds validated graphs.
- `RuntimeFlowGraphRecorder` projects the versioned Ekam tooling event stream into an observed graph.

## Evidence semantics

- `STATIC_ANALYSIS`: a source analyzer found a possible relationship.
- `RUNTIME_OBSERVED`: the relationship was seen in a recorded execution.
- `DEVELOPER_DECLARED`: metadata explicitly supplied by the application author.

The runtime recorder emits only `RUNTIME_OBSERVED` edges. It does not infer possible branches or dead code. A graph's absence of an edge means only that the relationship was not represented in the events supplied to that recorder.

## Runtime graph mapping

- Intent received -> intent node.
- Transition committed -> state-transition node; if its correlation ID resolves to a recorded intent, add an intent-to-state edge.
- Command scheduled -> command node; if its correlation ID resolves to a recorded transition, add a transition-to-command edge.
- Later command lifecycle events update the same command node with outcome, attempt, duration, policy, and concurrency key.

The recorder retains at most `maxNodes` graph nodes (default 500) and removes edges and pending correlation references when nodes are evicted. It consumes the same session-scoped sequence and correlation IDs emitted by `EkamToolingObserver`.

## Not yet implemented

- Kotlin PSI / Analysis API source scanning.
- Reducer branch and command/effect handler static relationships.
- Source navigation integration.
- Compose graph renderer and runtime overlay UI.
- Architecture-versus-runtime comparison and branch coverage hints.

Static analysis will be implemented separately from the runtime recorder. It must report unsupported constructs rather than guess.

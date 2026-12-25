# Inspector Runtime

The Inspector runtime is provided by the opt-in `:ekam-tooling` module. It contains bounded tooling primitives for the in-app inspector and local Studio integration; it is not a separate Gradle publication.

## Event infrastructure

### `BoundedToolingEventBuffer`

- Implements `ToolingEventSink`.
- Retains the newest events in a thread-safe in-memory ring buffer.
- Exposes immutable snapshots through a StateFlow.
- Counts evicted events and supports clear/reset.
- Does not perform disk or network I/O.

The default capacity is 2,000 events. Hosts can choose a smaller capacity for memory-constrained processes.

### `RedactingToolingEventSink`

- Wraps another sink and applies a host-supplied `ToolingTextRedactor` to event summaries and diagnostic text.
- Preserves event identity, ordering, IDs, and non-text metadata.
- Is defense in depth, not a guarantee that arbitrary secrets are detected.

## State snapshot bridge

`ToolingSnapshotObserver` is a separate opt-in observer that sends structured snapshots to a `ToolingSnapshotSink`. A host-supplied provider maps store state (`Any`) to scalar strings; a non-empty allowlist is required, selected fields can be masked, and values are bounded/redacted before publication. See [State Snapshot Bridge](STATE_SNAPSHOT_BRIDGE.md).

## Loopback transport

`LoopbackToolingServer` streams both event and snapshot frames as NDJSON to local clients using bounded per-client queues. It binds to loopback only and exposes no command input path. See [Loopback Transport](LOOPBACK_TRANSPORT.md).

## Studio desktop consumer

The `:studio:desktop` client renders the event stream, command lifecycle, and a bounded read-only state snapshot timeline. It retains decoded scalar values only, filters by store, and clears history on reconnect. See [Desktop Application](EKAM_STUDIO_DESKTOP_MVP.md) and [Read-only Time Travel](READ_ONLY_TIME_TRAVEL.md).

## Remaining work

Persistent trace bundle import/export, schema migration policy, richer source navigation, and IDE integration remain future work. They are intentionally not part of the current snapshot inspector.

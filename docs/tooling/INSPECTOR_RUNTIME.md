# Inspector Runtime

## Current implementation

The `:ekam-inspector-runtime` module provides two small primitives over the shared tooling protocol.

### BoundedToolingEventBuffer

- Implements `ToolingEventSink`.
- Retains the newest events in a thread-safe in-memory ring buffer.
- Exposes immutable snapshots through a StateFlow.
- Counts evicted events.
- Supports clear/reset.
- Does not perform disk or network I/O.

The default capacity is 2,000 events. Hosts can choose a smaller capacity for memory-constrained processes.

### RedactingToolingEventSink

- Wraps another sink.
- Applies a host-supplied `ToolingTextRedactor` to intent summaries, transition summaries, command details, and diagnostic messages.
- Preserves event identity, ordering, IDs, and non-text metadata.

The host is responsible for supplying appropriate redaction rules. This adapter is not a secret detector and does not replace structured state-field redaction.

## Usage

Construct one session and one observer for the application recording session. Pass a redacting buffer as the observer sink:

```kotlin
val buffer = BoundedToolingEventBuffer(maxEvents = 1_000)
val safeSink = RedactingToolingEventSink(buffer, appRedactor)
val observer = EkamToolingObserver(
  session = session,
  sink = safeSink,
)
```

Register the same observer with stores that should share a session sequence. Consumers can collect `buffer.events` and feed events to Studio, Flow, or an approved trace export.

## Remaining work

- Local-only transport for a separate desktop process.
- Persistent trace bundle codec and schema migration.
- Structured snapshot serialization and per-field redaction.
- Backpressure/drop policies for live transport.

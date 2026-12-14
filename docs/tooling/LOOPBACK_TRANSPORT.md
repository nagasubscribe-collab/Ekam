# Ekam Studio loopback transport

The optional `:ekam-inspector-runtime` transport streams tooling events to a local Studio process
as newline-delimited JSON (one `ToolingEventEnvelope` per line).

## Security and lifecycle

- The server binds only to `InetAddress.getLoopbackAddress()`; it never listens on a LAN interface.
- It is opt-in. Hosts must explicitly create and start `LoopbackToolingServer`.
- The transport is outbound-only: a connected client can observe events but cannot issue commands
  or mutate application state.
- The runtime does not persist events or perform socket writes in `ToolingEventSink.publish`.
- Each client has a bounded queue and independent writer thread. A slow client drops its oldest
  queued event rather than blocking the store or other clients.
- Hosts should wrap the sink in `RedactingToolingEventSink` before connecting it to a recorder.
  Redaction is defense in depth, not a complete secret detector.
- Close the server when the debug session ends. Do not enable it in production by default.

## Wire format

Each line is a JSON object with protocol version, session/event identifiers, sequence, timestamp,
store identifier, event kind, optional correlation ID, and a typed payload. Sequence numbers order
events within a session; timestamps are informational. Clients must tolerate missing optional
fields and reject unsupported protocol versions rather than guessing at payload semantics.

The transport deliberately has no HTTP endpoint, authentication scheme, command channel, cloud
relay, or remote debugging capability. A future Studio host can connect to the selected loopback
port and consume the stream without adding dependencies to `:ekam-core`.

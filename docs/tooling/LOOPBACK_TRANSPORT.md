# Ekam Studio loopback transport

The optional `:ekam-inspector-runtime` transport streams tooling event and state-snapshot frames to a local Studio process as newline-delimited JSON (one JSON object per line).

## Security and lifecycle

- The server binds only to `InetAddress.getLoopbackAddress()`; it never listens on a LAN interface.
- Loopback binding is not client authentication: any local process that can reach the port can read the stream. There is no client authentication or transport encryption.
- Use only on a trusted, single-user development workstation. Do not expose the port through SSH forwarding, container port publishing, reverse proxies, shared hosts, or other remote-access mechanisms.
- It is opt-in. Hosts must explicitly create and start `LoopbackToolingServer`.
- The transport is outbound-only: connected clients observe frames but cannot issue commands or mutate application state.
- The runtime does not persist events or perform socket writes in the store observer's publish path.
- Each client has a bounded queue and independent writer thread. A slow client drops its oldest queued frame rather than blocking the store or other clients.
- Hosts should apply appropriate event redaction and use the snapshot bridge's allowlist/masking before exposing state. The built-in assignment redactor is best-effort defense in depth, not a complete secret detector; never place credentials or personal data in diagnostic summaries.
- Close the server when the debug session ends. Do not enable it in production by default.

## Wire frames

Each line is a JSON object with a `frameType` discriminator:

- `frameType=event` carries the event protocol envelope (protocol/session/event identifiers, sequence, timestamp, store identifier, event kind, optional correlation ID, and typed payload).
- `frameType=snapshot` carries a versioned state snapshot: session/snapshot/store IDs, schema version, capture timestamp, optional transition index, and allowlisted scalar string fields.

Consumers should reject malformed frames and safely ignore unsupported frame types or protocol/schema versions rather than guessing at their meaning. Event sequence numbers order events within a session; timestamps are informational.

The transport deliberately has no HTTP endpoint, command channel, cloud relay, or remote debugging capability. Studio is a passive observer.

See [State Snapshot Bridge](STATE_SNAPSHOT_BRIDGE.md) for host configuration and [Read-only Time Travel](READ_ONLY_TIME_TRAVEL.md) for desktop history behavior.

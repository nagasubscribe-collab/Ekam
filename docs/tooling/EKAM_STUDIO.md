# Ekam Studio

Ekam Studio is the developer-tooling experience for observing a running Ekam application. It consists of opt-in runtime instrumentation, a loopback-only transport, and a standalone Compose Desktop client. The tooling is additive and does not add desktop or IDE dependencies to `:ekam-core`.

## Current implementation

- Opt-in runtime observer and bounded tooling event infrastructure in `:ekam-inspector-runtime`.
- Loopback-only server streaming newline-delimited JSON frames to local clients.
- Compose Desktop client in `:studio:desktop` with live event timeline, store selector, command monitor, search, event-kind filtering, structured event detail, correlation, transition/command summaries, and filtered NDJSON copy.
- Structured snapshot bridge with host-owned scalar mapping, a required field allowlist, masking, and redaction.
- Bounded State Inspector history, historical field inspection, and field-level comparison when session, store, and schema versions match.
- Reconnection with up to five retries, bounded exponential backoff, manual cancellation, and visible diagnostics.

## Run Studio

From the repository root:

```bash
./gradlew :studio:desktop:run
```

Studio is only the viewer. The host must explicitly start `LoopbackToolingServer`, route an `EkamToolingObserver` to it for the stores to inspect, and expose its actual bound port. Start Studio and connect to that port. See the [desktop run guide](EKAM_STUDIO_DESKTOP_MVP.md) for setup, snapshots, demo APKs, and release installers.

Build a native installer for the current OS with:

```bash
./gradlew :studio:desktop:packageDistributionForCurrentOS
```

## Read-only and privacy boundaries

- Runtime tooling is opt-in; hosts decide which stores and fields to expose.
- The server binds only to loopback and the protocol is outbound-only.
- Event details and correlation are read-only projections; selecting an event does not change runtime behavior.
- The desktop client does not send intents, dispatch commands, invoke reducers, replay events, or apply historical state.
- Snapshot values are scalar strings, not arbitrary object graphs. Hosts must avoid exposing secrets and use masking/redaction as defense in depth.
- The desktop retains at most 200 snapshots and 1,000,000 estimated characters; a single incoming frame is limited to 65,536 characters. History clears on a new connection.

## Detailed guides

- [Desktop application: run, connect, build, and download](EKAM_STUDIO_DESKTOP_MVP.md)
- [Runtime architecture](DEVELOPER_TOOLING_ARCHITECTURE.md)
- [Inspector runtime](INSPECTOR_RUNTIME.md)
- [Loopback transport](LOOPBACK_TRANSPORT.md)
- [State snapshot bridge](STATE_SNAPSHOT_BRIDGE.md)
- [Read-only time travel](READ_ONLY_TIME_TRAVEL.md)

## Remaining extensions

Trace import/export bundles, richer source navigation, Flow graph rendering, and IDE integration remain separate future work. Studio provides read-only historical inspection and comparison, not deterministic execution replay or state restoration.

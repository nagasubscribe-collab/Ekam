# Ekam Studio

Ekam Studio is the developer-tooling experience for observing a running Ekam application. It consists of opt-in runtime instrumentation, a loopback-only transport, and a standalone Compose Desktop client. The tooling is additive and does not add desktop or IDE dependencies to `:ekam-core`.

## Current implementation

- An opt-in runtime observer and bounded tooling event infrastructure in `:ekam-inspector-runtime`.
- A loopback-only server that streams newline-delimited JSON frames to connected local clients.
- A Compose Desktop application in `:studio:desktop` with a live event timeline, observed-store selector, command monitor, case-insensitive event search, selectable event rows, and a structured detail pane that pretty-prints the full selected JSON frame. Transition events also surface transition index, changed fields, and reducer duration; command events surface command type, policy, outcome, attempt, and duration. The pane displays protocol event/correlation IDs and up to 20 directly related intent, transition, and command events. Malformed frames remain visible as received.
- A structured snapshot bridge: hosts map state to scalar fields through `ToolingSnapshotProvider`, require a non-empty allowlist, and can mask selected fields or apply a text redactor.
- A State Inspector with bounded in-memory snapshot history, store filtering, a timeline slider, historical field inspection, and field-level comparison against the previous retained snapshot. Added, removed, and changed allowlisted fields are shown only when session, store, and schema versions match.- Connection lifecycle handling with up to five automatic retries, bounded exponential backoff, manual cancellation, and visible diagnostics (status, retry count, last error, and last successful connection time).

## Read-only and privacy boundaries

- Runtime tooling is opt-in; hosts decide which stores and fields to expose.
- The server binds only to loopback and the protocol is outbound-only.
- Search, correlation links, and event details are read-only projections over the bounded event buffer; selecting an event never changes capture, retention, or runtime behavior.
- The desktop client does not send intents, dispatch commands, invoke reducers, replay events, or apply historical state.
- Snapshot values are scalar strings, not arbitrary object graphs. Hosts must avoid exposing secrets and should use masking/redaction as defense in depth.
- The desktop retains at most 200 snapshots and 1,000,000 estimated characters; a single incoming frame is limited to 65,536 characters. History is cleared when a new connection is started.

## Run

```bash
./gradlew :studio:desktop:run
```

Start the host application's `LoopbackToolingServer` in a debug/tooling configuration and connect to its configured port. To display state history, register a `ToolingSnapshotObserver` with an explicit field allowlist and a host-owned provider.

## Detailed guides

- [Desktop application](EKAM_STUDIO_DESKTOP_MVP.md)
- [Runtime architecture](DEVELOPER_TOOLING_ARCHITECTURE.md)
- [Inspector runtime](INSPECTOR_RUNTIME.md)
- [Loopback transport](LOOPBACK_TRANSPORT.md)
- [State snapshot bridge](STATE_SNAPSHOT_BRIDGE.md)
- [Read-only time travel](READ_ONLY_TIME_TRAVEL.md)

## Remaining extensions

Trace import/export bundles, richer source navigation, Flow graph rendering, and an IDE integration remain separate future work. Studio currently provides read-only historical inspection and comparison, not deterministic execution replay or state restoration.

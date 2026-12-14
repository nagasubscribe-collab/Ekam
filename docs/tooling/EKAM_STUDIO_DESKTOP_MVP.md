# Ekam Studio Desktop

The standalone Studio client is a local-only Compose Desktop application in `:studio:desktop`.

## Included

- Connect to an explicitly started Ekam loopback tooling server by port. Integration tests exercise the real TCP client/session boundary against an ephemeral loopback server, including NDJSON delivery, reconnect after stream closure, and manual disconnect.
- Retry transient connection failures and unexpected stream closures up to five times with bounded exponential backoff (500 ms to 8 seconds); manual disconnect cancels retries.
- Display connection status, retry attempts, the latest failure reason, and the last successful connection timestamp.
- Display a bounded live event timeline.
- Derive a store explorer from observed `storeId` values.
- Filter the command monitor to command lifecycle event kinds.
- Search event frames case-insensitively across store ID and payload text; independently filter by event kind (including partial kind matches), combined with selected store and panel filters.
- Copy visible event frames as newline-delimited JSON, honoring the active store, panel, and search filters.
- Receive structured snapshot frames and retain decoded scalar values in a bounded in-memory history.
- Browse historical snapshots with a slider and inspect session/store identity, capture timestamp, schema version, optional transition index, and allowlisted fields.
- Clear the snapshot history when starting a new connection.

## Deliberate limitations

- The app connects only to the local loopback interface; it does not discover devices or connect over a LAN.
- State snapshots are opt-in and host-defined. Studio does not reflectively serialize arbitrary application state.
- History is in-memory only and is not persisted across reconnects or process restarts.
- Time travel is inspection-only: there is no restore, replay, reducer invocation, command dispatch, or live-state mutation API.
- Source navigation, persistent trace bundles, Flow graph rendering, AI-assisted diagnosis, and an Android Studio plugin are not part of this implementation.

## Run

```bash
./gradlew :studio:desktop:run
```

Start the host application's opt-in `LoopbackToolingServer`, then enter its selected port in Studio. The server's port is chosen by the host; when using port `0`, read the actual bound port from `LoopbackToolingServer.port` and surface it in the host's debug UI or logs.

For state history, also register `ToolingSnapshotObserver` with a non-empty field allowlist and a provider that maps the desired state values to strings. See [State Snapshot Bridge](STATE_SNAPSHOT_BRIDGE.md) and [Read-only Time Travel](READ_ONLY_TIME_TRAVEL.md).

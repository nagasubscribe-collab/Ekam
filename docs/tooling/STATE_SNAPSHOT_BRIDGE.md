# Ekam Studio state snapshot bridge

Snapshots are opt-in, outbound-only point-in-time views. Attach a `ToolingSnapshotObserver` to a
store's observer list only in a debug/tooling configuration.

The host supplies a `ToolingSnapshotProvider` that maps the current store state (`Any`) to named scalar
strings. A non-empty `includedFields` allowlist is mandatory; provider fields outside it are
discarded. `redactedFields` are replaced with `[REDACTED]`, remaining values pass through an
optional `ToolingTextRedactor`, and both field count and value length are bounded.

```kotlin
val snapshotObserver = ToolingSnapshotObserver(
  sessionId = session.sessionId,
  schemaVersion = 1,
  includedFields = setOf("resultCount", "loading"),
  provider = ToolingSnapshotProvider { state ->
    state as SearchState
    mapOf("resultCount" to state.results.size.toString(), "loading" to state.isLoading.toString())
  },
  sink = loopbackServer,
)
```

The NDJSON wire frame has `frameType=snapshot`, protocol version, session/snapshot IDs, store ID,
host-owned schema version, capture timestamp, optional transition index, and approved scalar fields.
Studio's State panel displays these snapshots; it does not apply them to the live application.

No reflection-based serialization, persistence, remote commands, or automatic state capture is added.
Hosts own schema migrations and should avoid selecting sensitive values even when a redactor exists.

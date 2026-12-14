# Read-only state time-travel in Ekam Studio

Ekam Studio keeps a bounded in-memory history of structured snapshots received from the opt-in tooling bridge.

- The State Inspector filters snapshots by store and provides a timeline slider to inspect earlier or later captures.
- Each snapshot displays session/store identity, capture timestamp, schema version, optional transition index, and allowlisted scalar fields.
- History clears on reconnect and is bounded to 200 snapshots, 1,000,000 retained characters, and 65,536 characters per incoming frame.
- Malformed frames, duplicate IDs, invalid metadata, and fields outside the bridge's scalar size limits are rejected.
- Snapshots are retained as immutable scalar values; raw frames and live Ekam state objects are not retained.

## Safety boundary

Time travel is inspection-only. Studio has no restore, replay, reducer invocation, command dispatch, or state-application API. Selecting a historical snapshot changes only the desktop view and cannot mutate the connected application.

Schema versions are displayed as provided. This iteration deliberately does not migrate or reinterpret older schemas.

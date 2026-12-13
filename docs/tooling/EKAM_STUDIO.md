# Ekam Studio

## Current implementation slice

The existing in-app Inspector now provides:

- Store selector backed by `EkamInspectorRegistry`.
- Time Travel over recorded state snapshots.
- State tab for latest top-level state fields.
- Commands tab for command ID, policy/key, outcome, attempt, duration, and detail.
- State Flow tab showing runtime-observed intent, state-transition, and command nodes.
- Existing Analytics, Logs & Perf, and Crashes & JSON views.

The sample RoastOps store opts into a shared process-local tooling session in debug/Inspector mode. The session uses a bounded event buffer and a basic redactor for common sensitive key/value assignments.

This is an embedded Inspector increment, not the standalone desktop application or Android Studio plugin.

## Design constraints

- Reuse the existing `EkamInspectorRegistry` and `TimeTravelObserver`.
- Do not make runtime depend on desktop or IntelliJ SDKs.
- Runtime Flow shows only relationships observed in the current event recording.
- State inspection is shallow and summary-based; structured snapshot adapters and per-field redaction remain future work.
- Historical scrubbing is read-only and does not re-run commands or reducers.
- The sample runtime observer is opt-in at store construction; it does not instrument every store automatically.

## Remaining Studio work

1. Structured snapshot serialization with per-field redaction.
2. Parent/child store metadata and hierarchy view.
3. Search and filters for command outcomes and event timeline.
4. Trace import/export bundles and optional persistence.
5. Local-only transport and standalone Compose Desktop application.
6. Android Studio plugin after desktop protocol and UX stabilize.

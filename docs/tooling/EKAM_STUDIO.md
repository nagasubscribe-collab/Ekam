# Ekam Studio

## Current implementation slice

The first Studio-facing UI increment extends the existing in-app Inspector rather than creating a parallel debugging screen:

- Store selector: uses the existing `EkamInspectorRegistry`.
- Time Travel: retains the existing historical snapshot scrubber.
- State: displays the latest recorded state snapshot as inspectable top-level fields.
- Commands: displays bounded command lifecycle history, including stable command ID, concurrency policy/key, outcome, attempt, duration, and diagnostic detail.
- Analytics, Logs & Perf, and Crashes & JSON: retain existing telemetry and export views.

This is an embedded Inspector improvement, not the standalone desktop application described in the product roadmap.

## Design constraints

- Reuse the existing `TimeTravelObserver` and `InspectableStoreHandle`.
- Do not make the application runtime depend on desktop or IntelliJ SDKs.
- Keep state inspection shallow and summary-based. A custom state snapshot adapter is needed for safe structured expansion and redaction.
- The command timeline reads the existing bounded `commandEvents` StateFlow.
- Historical state scrubbing remains read-only; it does not replay commands or re-execute reducers.

## Remaining Studio work

1. Structured snapshot serialization with per-field redaction.
2. Parent/child store metadata and hierarchy view.
3. Search and filters for command outcomes and event timeline.
4. Trace import/export bundles and optional persistence.
5. Standalone Compose Desktop application and local-only transport.
6. Android Studio plugin after desktop protocol and UX stabilize.

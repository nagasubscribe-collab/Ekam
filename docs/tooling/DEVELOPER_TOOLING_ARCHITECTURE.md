# Ekam Developer Tooling Architecture

**Status:** Proposed implementation architecture  
**Scope:** Ekam Studio, Ekam Flow, and Ekam AI  
**Core compatibility:** Additive; no dependency from `:ekam-core` to desktop, IDE, graph UI, or LLM SDKs.

## Goals

1. Reuse Ekam's existing `StoreObserver`, `TimeTravelObserver`, `CommandTraceEvent`, and `EkamInspectorRegistry`.
2. Give all developer tools one versioned event and metadata contract.
3. Keep runtime instrumentation bounded, opt-in, non-blocking, and safe to disconnect.
4. Keep static source analysis separate from runtime execution evidence.
5. Make AI output reviewable and compiler/test validated.

## Existing capabilities to extend

The current runtime already records reducer transitions, state diffs, command outcomes (scheduled, executed, cancelled by Latest, dropped by Drop, retried, failed), strict-mode warnings, and time-travel snapshots. The in-app Inspector exposes store selection, history scrubbing, analytics/performance/log views, and JSON export.

The initial implementation must not introduce a second observer hierarchy or a competing time-travel recorder. The new tooling protocol is an adapter-facing, versioned contract over the existing observer data.

## Shared data contract

`EkamToolingProtocol` defines:

- `ToolingSession`: recording identity, framework version, protocol version, start time.
- `ToolingEventEnvelope`: session-scoped monotonic sequence, event ID, store ID, timestamp, event kind, optional correlation ID, typed payload.
- `ToolingEventPayload`: bounded summaries for intent, transition, command lifecycle, and diagnostics.
- `ToolingSourceLocation`: source path and optional line/column range.
- `ToolingEventSequencer`: thread-safe sequence allocation; it does not retain events.

Protocol v1 is intentionally independent of JSON, Kotlin serialization, Android, and transport choices. A transport adapter owns wire encoding. Unknown event kinds and newer protocol versions must be rejected or safely ignored by consumers, never misinterpreted.

### Ordering and correlation

- Sequence numbers are strictly increasing within one `ToolingSession`.
- Wall-clock timestamps are informational and are not a global ordering guarantee across stores.
- Event IDs are unique within a session.
- Correlation IDs are optional; consumers must tolerate missing relationships.
- A command lifecycle needs a stable command ID across schedule/start/retry/terminal events. The runtime instrumentation phase will add this identity to the existing command trace callbacks without changing command scheduling semantics.

### Privacy and payload discipline

- Protocol payloads contain summaries and identifiers, not arbitrary state or intent object graphs.
- Full state snapshots remain behind the existing explicit Inspector/time-travel opt-in and a configurable snapshot adapter.
- Hosts must redact configured fields before transport or persistence.
- Never include credentials, authorization headers, access tokens, or raw secrets in event details.
- Do not bind a network listener to non-loopback interfaces by default.

## Product boundaries

### Ekam Studio

Standalone Compose Desktop application first; Android Studio plugin later. It consumes the tooling event stream and snapshot/trace query interface. Initial panels: Store Explorer, State Inspector, Event Timeline, Command Monitor, Time Travel, trace export.

### Ekam Flow

A platform-neutral graph model represents stores, intents, reducers, state, commands, effects, handlers, and event sources. Static analysis produces *possible* relationships and source locations. Runtime overlays show only observed events. Absence from a recording is not proof of dead code.

### Ekam AI

A provider-neutral orchestrator consumes versioned Ekam documentation, source snippets selected by the developer, graph metadata, compiler diagnostics, tests, and redacted traces. Generated changes are proposed as diffs; compilation and tests are required before output is labeled validated. No source edits or external source upload without explicit developer approval/configuration.

## Proposed module evolution

Extract only when a consumer exists; do not create empty modules prematurely.

- Existing `:ekam-core`: observer contracts and runtime event production only.
- Future `:ekam-inspector-api`: stable protocol and snapshot abstractions if external tooling needs a separately versioned API.
- Future `:ekam-inspector-runtime`: bounded recording and transport adapters.
- Future `:ekam-flow-model` and `:ekam-flow-analysis`: graph contract and Kotlin source analysis.
- Future `:ekam-ai-api`, `:ekam-ai-context`, `:ekam-ai-provider`, `:ekam-ai-validation`: AI tooling, outside core.
- Future `:studio:ekam-studio-desktop` and `:studio:ekam-studio-plugin`: UI and IDE integration.

## Delivery sequence

1. Versioned protocol and event correlation.
2. Runtime adapter, command IDs, bounded event buffer, redaction, local transport.
3. Studio desktop MVP using existing time-travel data.
4. Flow graph model, static analysis, and runtime overlay.
5. AI knowledge base, provider abstraction, code/test generation, validation.
6. Android Studio integration after desktop workflows stabilize.

## Non-goals for the first release

Deterministic execution replay, remote multi-developer debugging, cloud trace storage, autonomous source modification, and claims of whole-program dead-code detection.

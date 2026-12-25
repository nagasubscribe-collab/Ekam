---
name: ekam-architecture-review
description: Review Ekam API, runtime semantics, extensibility, performance, module boundaries, AI integration, and production readiness against current main.
---

# Ekam architecture review

## Establish baseline
- Record exact commit SHA and inspect actual Gradle module graph.
- Read `AGENTS.md`, accepted ADRs, public declarations, module build files, tests, and consumer samples.
- Treat source/tests at the reviewed SHA as authoritative; verify docs and AI context against them.
- Main currently implements Ekam MVI 1.0 (Unified 6-Verb DSL). Stable package publication is a separate owner-approved release decision.

## API simplicity and power
- Can newcomers build a feature in 10 minutes using only the 6 verbs (`on`, `onStart`, `observe`, `update`, `task`, `emitEvent`)?
- Does `@EkamDsl` prevent suspending or side-effect calls inside `update { ... }` at compile time?
- Are `createStore` / `createStateStore` inference, visibility, naming, defaults, failures, and acknowledgement semantics unambiguous?
- Are legacy marker interfaces (`EkamState`/`EkamIntent`/`EkamEffect`), `SimpleEkamStore`, `EkamCommand`, `Reducer`, `EffectHandler`, and `EkamViewModel` completely absent without compatibility shims?

## Runtime correctness
- Are all state mutations serialized through the single-writer FIFO actor (including `TaskScope.update` and `TaskScope.emitEvent`)?
- Are `TaskMode` (`Latest`, `Sequential`, `Drop`, `Concurrent`), `debounce`, `TaskRetryPolicy`, `onError`, and `CancellationException` propagation tested deterministically?
- Are buffers bounded and overflow documented/accounted (`droppedEventCount`, `droppedDiagnosticCount`, `droppedObserverNotificationCount`)?
- Is `dispatch` (`Boolean` queue acceptance) distinguished from `send` (suspends until synchronous handler commit)?
- Are `EkamStore.events` (UI cues) and `EkamStore.diagnostics` (runtime `StoreEvent`s) clearly separated?
- Are observer notifications delivered through bounded async fan-out with exception isolation, distinct from synchronous lifecycle callbacks?
- Are restore barriers (before `onStart`), conflated persistence writes, schema evolution, and corruption fallback verified?

## Extensibility and module boundaries
- Is `:ekam-core` independent of Android, Compose, Hilt, Studio, tooling, vendor SDKs, and LLM providers?
- Is `SavedStateHandle` strictly in `:ekam-android`, and do Android samples follow Standalone Store + Thin ViewModel + `CollectEvents`?
- Are platform capabilities ports with adapters outside core?
- Is tooling opt-in and is the wire protocol versioned independently from runtime events?
- Is `:ekam-ai-api` standalone/provider-neutral rather than a provider/network/filesystem integration?

## AI integration and LLM friendliness
- Are public docs, project source, raw traces, and redacted traces classified distinctly?
- Are external source/trace uploads blocked absent explicit consent?
- Is context bounded and are artifacts safe relative-path proposal data?
- Are prompt templates (`EkamAiPromptCatalog`), skills, `AGENTS.md`, `README.md`, and `docs/llms*.txt` aligned with the checked-out 6-verb DSL?

## Production quality
Review thread safety, memory/resource bounds, lifecycle leaks, dispatcher starvation, performance, deterministic race/failure/overload/cleanup tests, API/ABI baselines, dependency graph, Android Lint rules, consumer smoke tests, and compiled docs snippets.

## Finding format
For each finding state severity, evidence, user impact, and fix. Separate blockers from improvements. Report exact tested SHA, commands, CI run, and unresolved limits. Never report green without a completed successful run for that revision.

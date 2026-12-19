# Ekam AI Knowledge Pack Index

This is the curated index for an Ekam-version-aware assistant. Retrieve only the sources relevant to the task and include the exact framework version and repository commit in generated guidance.

## Framework version

- Current source API: Ekam MVI 1.0 (first production architecture), merged into `main` through PR #58.
- Stable 1.0.0 publication is pending; use the repository source on `main` for development and validation.
- Previously published prototype 1.0.0 artifacts are superseded and are not authoritative for the current API.
- Prompt catalog revision: 1. Unknown framework versions must not silently reuse this 1.0 guidance.

## Primary sources

| Topic | Repository source | Use |
|---|---|---|
| Engineering rules | `AGENTS.md` and `CLAUDE.md` | Source-of-truth order, architecture constraints, validation |
| Feature template | `docs/llm/FEATURE_PLAYBOOK.md` | State, intent, effect, progressive store DSL |
| Anti-patterns | `docs/llm/ANTI_PATTERNS.md` | Current API misuse and corrective patterns |
| Public contracts | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamContracts.kt` | State, intent, effect, retry and policy contracts; `StateStore` alias |
| Canonical store DSL/runtime | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamStore.kt` | `on<Intent>`, `runAsync`, `source`, `persist`, `child`, `onStart`, acknowledgement and shutdown |
| Runtime config/events | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamRuntime.kt` | Immutable runtime, bounded queues, runtime event contracts |
| Persistence | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamPersistence.kt` | Platform-neutral restore/persist contract |
| Observability | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamObservability.kt` | StoreObserver callbacks, traces, and diagnostic delivery |
| Testing | `ekam-testing/` and `docs/tutorials/04-testing-pyramid.md` | Store test harness, virtual time, Android/UI test boundaries |
| Architecture decisions | `feature/adrs/ADR-013-child-store-composition.md`, `feature/adrs/ADR-014-ekam-1.0-architecture-ratification.md` | Current child and public API contracts; older ADRs remain historical |
| Tooling protocol | `docs/tooling/DEVELOPER_TOOLING_ARCHITECTURE.md` | Versioned wire protocol and product boundaries |
| Flow model | `docs/tooling/EKAM_FLOW.md` | Graph semantics and evidence provenance |
| AI privacy | `docs/ai/EKAM_AI.md` | Consent and proposal validation |

## API rules for generated code

1. Use one canonical `EkamStore<S, I, E>` progressive DSL. Do not generate the superseded public `EkamCommand`, `Reducer`, `EffectHandler`, or four-generic store architecture.
2. Keep `on<Intent>` handlers synchronous and pure; use one `reduce { ... }` transform per transition.
3. Use `runAsync` for suspendable work and send typed result intents through `TaskScope.send`.
4. Use `source`, `persist`, `child`, and `onStart` blocks for store composition and lifecycle configuration.
5. Distinguish `StoreObserver` fan-out diagnostics from the bounded single-consumer `EkamStore.events` flow and from serialized tooling events.
6. Prefer compiled declarations and accepted current ADRs over old examples. When sources conflict, report the conflict.
7. Never claim a snippet compiles or tests pass until a validator reports success on the exact commit.

## Retrieval rules

- Include exact framework version, repository path, and commit SHA in task context.
- Retrieve only relevant source excerpts; do not upload the repository by default.
- Treat application source and runtime traces as private project context.
- Preserve citations/line references so findings can be verified.
- Do not invent APIs from historical ADRs or stale prompt material.

## Planned improvements

- Generate the index from public API and ADR metadata.
- Add versioned API symbol summaries.
- Add retrieval evaluation fixtures for common Ekam questions.
- Add prompt regression tests for fabricated API names, missing intent handlers, and incorrect concurrency claims.

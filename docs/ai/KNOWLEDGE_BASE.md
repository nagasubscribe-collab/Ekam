# Ekam AI Knowledge Pack Index

Curated index for an Ekam-version-aware coding assistant. Retrieve only relevant sources and include exact framework version and repository commit in generated guidance.

## Source baseline and version
- **Reviewed source baseline:** `e0e3e0b3d99885b0fbfda48ce2b37845dd33755b` (main).
- **Framework API:** Ekam MVI 1.0 as implemented on that revision.
- **Publication:** stable package publication is a separate owner-approved decision. Previously published prototype 1.0.0 artifacts are superseded.
- **AI prompt catalog:** supports framework `1.0.0`; template revision is 2.
- **Maintenance:** if public source, ADRs, module boundaries, runtime semantics, or AI contracts change, verify and refresh this pack. Never silently apply 1.0 prompts to unknown versions.

## Source-of-truth order
1. Accepted ADRs and explicit owner decisions.
2. Public declarations/implementation at exact checked-out SHA.
3. Executable tests and consumer samples built against that SHA.
4. Version-matched API/tutorial/architecture docs.
5. This index, skills, prompt templates, comments, and generated summaries.

Report conflicts; do not invent signatures.

## Primary sources

| Topic | Source | Use |
|---|---|---|
| Agent rules | `AGENTS.md`, `CLAUDE.md` | Invariants, verification, privacy |
| Feature skill | `.agents/skills/ekam-feature-engineering/SKILL.md` | Canonical DSL, modules, tests |
| Runtime skill | `.agents/skills/ekam-runtime-debugging/SKILL.md` | Evidence, cancellation, observers, lifecycle |
| Architecture skill | `.agents/skills/ekam-architecture-review/SKILL.md` | API, boundaries, AI/privacy, release |
| Feature playbook | `docs/llm/FEATURE_PLAYBOOK.md` | Feature authoring/lifecycle |
| Anti-patterns | `docs/llm/ANTI_PATTERNS.md` | Misuse and corrective patterns |
| Core contracts | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamContracts.kt` | State, intent, effect, retry/policy contracts |
| Store DSL/runtime | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamStore.kt` | `on`, `runAsync`, `source`, `persist`, `child`, `onStart`, acknowledgement/shutdown |
| Runtime config/events | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamRuntime.kt` | Runtime, bounded queues, event contracts |
| Persistence | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamPersistence.kt` | Platform-neutral persistence |
| Observability | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamObservability.kt` | StoreObserver and diagnostics |
| Testing | `:ekam-testing`, `docs/testing/cookbook.md`, `docs/tutorials/04-testing-pyramid.md` | Harness, virtual time, executable examples |
| Android | `:ekam-android` source/tests | SavedStateHandle, ViewModel/lifecycle/Compose |
| Platform/DI | `:ekam-platform`, `:ekam-hilt` | Platform ports and bindings |
| Child/API decisions | ADR-013 and ADR-014 under `feature/adrs/` | Child and public API contracts |
| Tooling protocol | `docs/tooling/DEVELOPER_TOOLING_ARCHITECTURE.md` | Versioned wire protocol/optional boundary |
| Flow model | `docs/tooling/EKAM_FLOW.md` | Graph semantics/evidence |
| AI contracts | `ekam-ai-api/src/main/kotlin/com/ekam/mvi/ai/EkamAiApi.kt` | Request, privacy, artifact, provider, validation |
| AI prompt catalog | `ekam-ai-api/src/main/kotlin/com/ekam/mvi/ai/EkamAiPromptCatalog.kt` | Version gate and task prompts |
| AI overview | `docs/ai/EKAM_AI.md` | Scope, privacy, host responsibilities |
| Evaluation fixtures | `verification/llm-regression/README.md` | Manual fixtures, not completed evaluation |

## Application business-logic boundary
- Domain/use cases own business policies, calculations, eligibility, and workflows that must remain consistent across entry points.
- Repositories own external data access, persistence, caching, SDK integration, and mapping.
- Stores coordinate intents, tracked work, feature state, and effects; they are not the default home for reusable business policy.
- UI owns rendering and presentation-only behavior.
- A local interaction guard (such as rejecting a blank search field) may remain in a store. Do not over-extract trivial operations into use-case classes.

## API rules for generated code
1. Use `EkamStore<S, I, E>` / `StateStore<S, I, E>` and canonical `ekamStore` DSL. Do not generate superseded command generic, `EkamCommand`, `Reducer`, `EffectHandler`, or four-generic store.
2. Handlers are synchronous/pure; compose one logical transition in `reduce { ... }`.
3. Use `runAsync` for suspension with stable key/policy and typed result intents through `send(...)`.
4. Use `source`, `persist`, `child`, `onStart` only with signatures verified in current source.
5. Distinguish `dispatch` queue acceptance from `send` transition acknowledgement; neither waits for effects/tasks.
6. Distinguish asynchronous bounded `StoreObserver` fan-out, synchronous lifecycle callbacks, and single-consumer `EkamStore.events`.
7. Keep core independent of Android, Compose, Hilt, tooling, Studio, vendor SDKs, and LLM providers.
8. Tooling is opt-in; time travel changes inspector projection, not live state.
9. Never claim compilation/tests without validator evidence on exact commit.

## AI API constraints
- Standalone/provider-neutral; no dependency on core.
- Context bounded to 64 items, 100,000 chars/item, 500,000 chars total.
- External project-source upload requires explicit source approval.
- External raw or redacted trace upload requires explicit trace approval.
- Non-null `sourcePath` is classified as project source.
- Consent is not redaction; host must redact secrets/sensitive fields.
- Artifacts are safe relative-path proposal data; API never writes files.
- `isValidated` requires compilation and tests attempted and no error diagnostics.
- Provider adapters, network, context collection, secret scanning, compiler/test integration, and UI are not implemented.

## Retrieval/reporting
Include exact version, path, and commit SHA. Retrieve only relevant excerpts; do not upload repository by default. Treat source/traces as private. Preserve line references. Separate confirmed behavior from inference. Never invent APIs from historical ADRs or stale prompts.

## Maintenance
When source/API/ADR/module/semantics change, update skills, root agent guidance, playbook, anti-patterns, AI docs, prompt catalog, and fixtures as applicable. Run `:ekam-ai-api:test` and relevant compile/tests. Refresh baseline only after review.

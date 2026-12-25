# Ekam AI Knowledge Pack Index

Curated index for an Ekam-version-aware coding assistant. Retrieve only relevant sources and include exact framework version and repository commit in generated guidance.

## Source baseline and version
- **Framework API:** Ekam MVI 1.0 — **Unified 6-Verb MVI DSL** (`@EkamDsl`).
- **Publication:** stable package publication is a separate owner-approved decision. Previously published prototype 1.0.0 artifacts are superseded.
- **AI prompt catalog:** supports framework `1.0.0`; template revision is `3`.
- **Maintenance:** if public source, ADRs, module boundaries, runtime semantics, or AI contracts change, verify and refresh this pack. Never silently apply 1.0 prompts to unknown versions.

## Source-of-truth order
1. Accepted ADRs and explicit owner decisions (`ADR-012`, `ADR-013`, `ADR-014`).
2. Public declarations/implementation at exact checked-out SHA.
3. Executable tests and consumer samples built against that SHA.
4. Version-matched API/tutorial/architecture docs.
5. This index, skills, prompt templates, comments, and generated summaries.

Report conflicts; do not invent signatures.

## Primary sources

| Topic | Source | Use |
|---|---|---|
| Agent rules | `AGENTS.md`, `CLAUDE.md` | Invariants, 6-verb quick reference, verification, privacy |
| Feature skill | `.agents/skills/ekam-feature-engineering/SKILL.md` | Canonical 6-verb DSL, Standalone Store + Thin ViewModel, tests |
| Runtime skill | `.agents/skills/ekam-runtime-debugging/SKILL.md` | Evidence, cancellation, ghost-write/admission races, observers, lifecycle |
| Architecture skill | `.agents/skills/ekam-architecture-review/SKILL.md` | API, boundaries, AI/privacy, release |
| Feature playbook | `docs/llm/FEATURE_PLAYBOOK.md` | Feature authoring/lifecycle |
| Anti-patterns | `docs/llm/ANTI_PATTERNS.md` | Misuse and corrective patterns |
| Core contracts | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamContracts.kt` | `@EkamDsl`, `TaskMode`, `ObserveMode`, `TaskRetryPolicy`, `ObserveRetryPolicy` |
| Store DSL/runtime | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamStore.kt` | `createStore`, `createStateStore`, `on`, `onStart`, `observe`, `update`, `task`, `emitEvent`, actor & shutdown |
| Runtime config/events | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamRuntime.kt` | `EkamRuntime`, `EkamStoreConfig`, `StoreEvent` contracts |
| Persistence | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamPersistence.kt` | Platform-neutral `StatePersistence<S>` and `StateSaver<S>` |
| Observability | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamObservability.kt` | `StoreObserver`, `TraceEntry`, diagnostics |
| Testing | `:ekam-testing`, `docs/testing/cookbook.md`, `docs/tutorials/04-testing-pyramid.md` | `StoreTestHarness`, virtual time, executable examples |
| Android | `:ekam-android` source/tests | `CollectEvents`, `collectState()`, `SavedStateHandle.persist(...)` |
| Platform/DI | `:ekam-platform`, `:ekam-hilt` | Platform ports and Hilt bindings for `EkamPlatform`/`EkamRuntime` |
| Child/API decisions | `feature/adrs/ADR-013-child-store-composition.md`, `feature/adrs/ADR-014-ekam-1.0-architecture-ratification.md` | Native child composition and ratified 6-verb public API |
| Tooling protocol | `docs/tooling/DEVELOPER_TOOLING_ARCHITECTURE.md` | Versioned wire protocol/optional boundary |
| Flow model | `docs/tooling/EKAM_FLOW.md` | Graph semantics/evidence |
| AI contracts | `ekam-ai-api/src/main/kotlin/com/ekam/mvi/ai/EkamAiApi.kt` | Request, privacy, artifact, provider, validation |
| AI prompt catalog | `ekam-ai-api/src/main/kotlin/com/ekam/mvi/ai/EkamAiPromptCatalog.kt` | Version gate and task prompts (rev 3) |
| AI overview | `docs/ai/EKAM_AI.md` | Scope, privacy, host responsibilities |
| Evaluation fixtures | `verification/llm-regression/README.md` | Manual fixtures, not completed evaluation |

## Application business-logic boundary
- Domain/use cases own business policies, calculations, eligibility, and workflows that must remain consistent across entry points.
- Repositories own external data access, persistence, caching, SDK integration, and mapping.
- Standalone stores coordinate actions, tracked `task(...)` work, `observe(...)` streams, feature state, and ephemeral events; they are not the default home for reusable business policy.
- UI owns rendering and presentation-only behavior.
- A local interaction guard (such as rejecting a blank search field) may remain in a store. Do not over-extract trivial operations into use-case classes.

## API rules for generated code
1. Use `createStore<S, A, E>` or `createStateStore<S, A>` (`StateStore<S, A>`) and the Unified 6-Verb MVI DSL (`on`, `onStart`, `observe`, `update`, `task`, `emitEvent`). Do not generate marker interfaces, a public command generic, `SimpleEkamStore`, `EffectHandler`, or `EkamViewModel`.
2. Keep `update { copy(...) }` pure and synchronous (`@EkamDsl` enforced). Register only exact concrete action subtypes in `on<SubAction>`.
3. Put suspension, I/O, `debounce`, and retries inside `task(key, mode, debounce, retry, onError) { ... }`; `TaskScope.update` and `TaskScope.emitEvent` route back through the actor, and `CancellationException` always propagates.
4. Use `observe(flow, name, mode, retry, onError)` for continuous streams and native child-store composition (`observe(child.state)`, `observe(child.events)`, `onClose = { child.close() }`).
5. Distinguish `dispatch` (`Boolean` queue acceptance) from `send` (suspends until synchronous commit/failure); neither waits for async tasks or UI event collection.
6. Distinguish asynchronous bounded `StoreObserver` fan-out, synchronous lifecycle callbacks, single-consumer `EkamStore.events` (UI cues), and single-consumer `EkamStore.diagnostics` (`StoreEvent`).
7. Keep `:ekam-core` pure JVM and independent of Android, Compose, Hilt, tooling, Studio, vendor SDKs, and LLM providers.
8. Tooling is opt-in; time travel changes inspector projection, never live state.
9. Never claim compilation/tests without validator evidence on exact commit.

## AI API constraints
- Standalone/provider-neutral; no dependency on `:ekam-core`.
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
When source/API/ADR/module/semantics change, update skills, root agent guidance, playbook, anti-patterns, AI docs, prompt catalog, and fixtures as applicable. Run `:ekam-ai-api:test` and relevant compile/tests.

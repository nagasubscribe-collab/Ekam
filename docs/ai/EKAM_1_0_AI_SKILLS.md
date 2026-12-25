# Ekam 1.0 AI Engineering Skills

This compact, source-aware skill pack supplements—not replaces—accepted ADRs, compiled public API, executable tests, and consumer examples.

**Reviewed baseline:** Unified 6-Verb MVI DSL (Ekam 1.0, `:ekam-ai-api` prompt catalog template revision 3). Always verify declarations and tests at the exact checked-out commit SHA.

## Included skills

| Skill | Use when | Focus |
|---|---|---|
| [Feature engineering](../../.agents/skills/ekam-feature-engineering/SKILL.md) | Building/changing features, stores, tasks, adapters | Unified 6-Verb `@EkamDsl`, Standalone Store + Thin ViewModel, module boundaries, deterministic tests |
| [Runtime debugging](../../.agents/skills/ekam-runtime-debugging/SKILL.md) | Diagnosing runtime/concurrency/lifecycle bugs | Correlated evidence, `task`/`observe` semantics, ghost-write/admission races, observers, persistence |
| [Architecture review](../../.agents/skills/ekam-architecture-review/SKILL.md) | Reviewing APIs, modules, AI integration, release readiness | Correctness, optional boundaries, privacy, production quality |

The `SKILL.md` files follow the portable Agent Skills convention and are repository guidance, not runtime dependencies.

## Application architecture placement
- Domain/use cases own authoritative business policies, calculations, eligibility, and workflows that must remain consistent across entry points.
- Repositories own data access, persistence, caching, SDK integration, and external-model mapping.
- Standalone feature stores orchestrate actions, tracked `task(...)` work, and `observe(...)` streams, mapping outcomes into feature state and ephemeral events.
- UI owns rendering and presentation-only behavior. Simple screen-local guards may remain in a store.
- Extract domain behavior when it is meaningful, reused, independently testable, or correctness-critical; do not create trivial use-case wrappers.

## Current framework contract

- `main` implements Ekam MVI 1.0 using the **Unified 6-Verb MVI DSL** (`@EkamDsl`). A source branch does not imply stable package publication.
- Canonical store: `EkamStore<S, A, E>` via `createStore(...)`, or event-free `StateStore<S, A>` via `createStateStore(...)`.
- No marker interfaces, no public command generic, no `SimpleEkamStore`, no `EffectHandler`, and no `EkamViewModel` base class.
- Six verbs: `on<ConcreteAction>`, `onStart`, `observe`, `update`, `task`, `emitEvent`.
- `update { copy(...) }` is pure and synchronous; `@EkamDsl` prevents side effects inside `update`.
- `task(key, mode, debounce, retry, onError)` supports `TaskMode` (`Latest`, `Sequential`, `Drop`, `Concurrent`), `TaskRetryPolicy`, and actor-routed `TaskScope.update` / `TaskScope.emitEvent` / `onError`. `CancellationException` always propagates.
- `observe(flow, name, mode, retry, onError)` supports `ObserveMode` (`AlwaysActive`, `WhileSubscribed`) and `ObserveRetryPolicy`.
- Runtime configuration is immutable/injectable through `EkamRuntime` and `EkamStoreConfig`.
- `dispatch` returns `Boolean` for bounded queue acceptance; `send` suspends until synchronous commit/failure.
- `StoreObserver` uses bounded asynchronous fan-out (synchronous lifecycle callbacks). `EkamStore.events` (UI cues) and `EkamStore.diagnostics` (`StoreEvent`) are separate bounded single-consumer streams.
- Core persistence is platform-neutral (`StatePersistence<S>` / `StateSaver<S>`); `SavedStateHandle.persist(...)` and `CollectEvents` live in `:ekam-android`.
- Child stores compose natively via `observe(child.state)`, `observe(child.events)`, and `onClose = { child.close() }` (owned) or omitting close (borrowed).
- Tooling/time travel are opt-in in `:ekam-tooling` and never modify live `store.state`.

## AI API implementation boundary

Current `:ekam-ai-api` provides task categories (feature contract, store implementation, async task, unit tests, concurrency analysis, trace diagnosis, refactor), bounded context with sensitivity labels, provider descriptors, explicit external source/trace consent, safe relative-path proposal artifacts, validation report models, orchestration, and a version-gated prompt catalog supporting framework version `1.0.0`, template revision 3.

It does **not** provide provider SDK adapters, network clients, project crawling/context collection, secret scanning/redaction, compiler/test-runner integration, Studio chat UI, or artifact application. Those are host/adapter responsibilities.

## Rules for AI agents

1. Read `AGENTS.md`, relevant skill, accepted ADRs (`ADR-013`, `ADR-014`), exact source declarations, and module build files.
2. Confirm signatures and dependencies at the evaluated SHA; do not trust stale examples or model memory over source.
3. Write compiling consumer tests for new/changed public API.
4. Test ordering, cancellation, ghost-write protection, debounce, retry, overload, failure isolation, ownership, persistence, and shutdown as relevant.
5. Keep `:ekam-core` pure JVM and independent of Android, Compose, DI, Studio, tooling, vendor SDKs, and LLM providers.
6. Never claim CI passed unless completed successfully on the exact reported SHA.
7. Treat generated artifacts as proposals; apply only after human review and host-side validation.
8. Redact secrets/sensitive trace fields before external processing. Explicit consent is separately required for project source and raw or redacted runtime traces sent externally.

## Regression fixtures and maintenance

[Manual fixtures](../../verification/llm-regression/README.md) cover API hallucination, pure `update`/task separation, acknowledgement, child ownership, persistence, opt-in tooling, privacy, and evaluation reporting. They are prepared inputs—not completed external model evaluations.

When API/source/ADR/module/semantics change, update skills, `AGENTS.md`, `CLAUDE.md`, feature playbook, anti-patterns, AI overview/index, prompt catalog, and fixtures as applicable. Run `:ekam-ai-api:test` plus relevant compile/tests.

## Non-goals
- No mandatory LLM dependency in `:ekam-core`.
- No implicit project crawling or external source upload.
- No automatic file writes from model output.
- No correctness claim without compiler, test, and review evidence.

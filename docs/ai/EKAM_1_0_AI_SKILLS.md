# Ekam 1.0 AI Engineering Skills

This compact, source-aware skill pack supplements—not replaces—accepted ADRs, compiled public API, executable tests, and consumer examples.

**Reviewed source baseline:** `e0e3e0b3d99885b0fbfda48ce2b37845dd33755b` (main, 2026-12-19; parent of the current documentation-only audit series). This is the source revision against which this pack was reconciled. The current branch may contain newer documentation-only commits; always verify declarations and tests at the checked-out SHA.

## Included skills

| Skill | Use when | Focus |
|---|---|---|
| [Feature engineering](../../.agents/skills/ekam-feature-engineering/SKILL.md) | Building/changing features, stores, tasks, adapters | Canonical DSL, module boundaries, deterministic tests |
| [Runtime debugging](../../.agents/skills/ekam-runtime-debugging/SKILL.md) | Diagnosing runtime/concurrency/lifecycle bugs | Correlated evidence, task/source semantics, observers, persistence |
| [Architecture review](../../.agents/skills/ekam-architecture-review/SKILL.md) | Reviewing APIs, modules, AI integration, release readiness | Correctness, optional boundaries, privacy, production quality |

The `SKILL.md` files follow the portable Agent Skills convention and are repository guidance, not runtime dependencies.

## Application architecture placement
- Domain/use cases own authoritative business policies, calculations, eligibility, and workflows that must remain consistent across entry points.
- Repositories own data access, persistence, caching, SDK integration, and external-model mapping.
- Feature stores orchestrate intents and tracked work, then map outcomes into feature state/effects; they are not the default home for reusable business policy.
- UI owns rendering and presentation-only behavior. Simple screen-local guards may remain in a store.
- Extract domain behavior when it is meaningful, reused, independently testable, or correctness-critical; do not create trivial use-case wrappers.

## Current framework contract

- Main implements Ekam MVI 1.0. A source branch does not imply stable package publication.
- Canonical store: `EkamStore<S, I, E>` / `StateStore<S, I, E>`, created with `ekamStore { on<Intent> { ... } }`.
- Do not generate the superseded command generic, `EkamCommand`, `Reducer`, or `EffectHandler` API.
- Handlers are synchronous/pure; one matched handler commits one logical transition.
- Suspendable work belongs in tracked `runAsync` tasks and returns through typed result intents.
- Policies: `Latest`, `Sequential`, `Drop`, `Concurrent`; retry only safe operations.
- Runtime configuration is immutable/injectable through `EkamRuntime` and `EkamStoreConfig`.
- `dispatch` reports bounded queue acceptance; `send` waits for synchronous transition commit/failure. Neither waits for effects/tasks.
- `StoreObserver` notifications use bounded asynchronous fan-out; lifecycle callbacks are synchronous. `EkamStore.events` is bounded single-consumer, not broadcast.
- Core persistence is platform-neutral; Android SavedStateHandle support is in the Android adapter.
- Child connections declare state/effect mapping and `OWNED` / `BORROWED` ownership.
- Tooling/time travel are opt-in and separate from live state and serialized protocol.

## AI API implementation boundary

Current `:ekam-ai-api` provides task categories (feature contract, store implementation, async task, unit tests, concurrency analysis, trace diagnosis, refactor), bounded context with sensitivity labels, provider descriptors, explicit external source/trace consent, safe relative-path proposal artifacts, validation report models, orchestration, and a version-gated prompt catalog. The catalog currently supports framework version `1.0.0`, template revision 2. The prompt catalog change is included in the reviewed source baseline.

It does **not** provide provider SDK adapters, network clients, project crawling/context collection, secret scanning/redaction, compiler/test-runner integration, Studio chat UI, or artifact application. Those are host/adapter responsibilities.

## Rules for AI agents

1. Read `AGENTS.md`, relevant skill, accepted ADRs, exact source declarations, and module build files.
2. Confirm signatures and dependencies at the evaluated SHA; do not trust examples/model memory over source.
3. Write compiling consumer tests for new/changed public API.
4. Test ordering, cancellation, retry, overload, failure isolation, ownership, persistence, and shutdown as relevant.
5. Keep core independent of Android, Compose, DI, Studio, tooling, vendor SDKs, and LLM providers.
6. Never claim CI passed unless completed successfully on the exact reported SHA.
7. Treat generated artifacts as proposals; apply only after human review and host-side validation.
8. Redact secrets/sensitive trace fields before external processing. Explicit consent is separately required for project source and raw or redacted runtime traces sent externally.

## Regression fixtures and maintenance

[Manual fixtures](../../verification/llm-regression/README.md) cover API hallucination, reducer/task separation, acknowledgement, child ownership, persistence, opt-in tooling, privacy, and evaluation reporting. They are prepared inputs—not completed external model evaluations.

When API/source/ADR/module/semantics change, update skills, `AGENTS.md`, `CLAUDE.md`, feature playbook, anti-patterns, AI overview/index, prompt catalog, and fixtures as applicable. Run `:ekam-ai-api:test` plus relevant compile/tests. Refresh the source baseline only after review.

## Non-goals
- No mandatory LLM dependency in `:ekam-core`.
- No implicit project crawling or external source upload.
- No automatic file writes from model output.
- No correctness claim without compiler, test, and review evidence.

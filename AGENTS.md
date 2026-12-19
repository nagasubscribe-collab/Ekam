# AGENTS.md — Ekam repository engineering rules

Current `main` implements Ekam MVI **1.0**. Stable package publication is a separate owner-approved release decision. Previously published GitHub Packages 1.0.0 artifacts are superseded prototypes, not authoritative API. Use the checked-out source revision for development and validation.

## Required skills
- Feature/API implementation: `.agents/skills/ekam-feature-engineering/SKILL.md`
- Runtime/concurrency/lifecycle diagnosis: `.agents/skills/ekam-runtime-debugging/SKILL.md`
- API, module, AI integration, and production-readiness review: `.agents/skills/ekam-architecture-review/SKILL.md`

See [`docs/ai/KNOWLEDGE_BASE.md`](docs/ai/KNOWLEDGE_BASE.md) for the AI source index and reviewed baseline. Skills are repository guidance, not runtime dependencies. Refresh them when source declarations, ADRs, module boundaries, or runtime semantics change.

## Source-of-truth order
1. Accepted ADRs and explicit owner decisions (including ADR-012, ADR-013, ADR-014).
2. Public source declarations at the checked-out commit.
3. Executable tests and consumer samples built against that commit.
4. Version-matched tutorials, API reference, and architecture docs.
5. README summaries, prompt templates, generated context packs, and comments.

Report conflicts. Do not invent APIs or reuse superseded prototype examples.

## Ratified Ekam 1.0 invariants
- One progressive authoring DSL for simple and advanced stores.
- No public command generic; typed task descriptors remain internal.
- Handlers are synchronous/pure; one matched handler produces one logical transition.
- I/O, suspension, coroutine launches, dispatchers, and clocks stay outside handlers.
- Public runtime event root is extensible and distinct from serialized tooling protocol.
- Runtime configuration is immutable/injectable; no mandatory mutable global configuration.
- Task retry and event-source retry are separate policies.
- Core persistence is platform-neutral; SavedStateHandle integration belongs in `:ekam-android`.
- **Domain/use cases own business meaning:** authoritative policies, calculations, eligibility, and workflows that must remain correct across screens or entry points.
- **Repositories/data own data access:** network, database, persistence, caching, SDK integration, and external-model mapping.
- **Ekam feature stores own orchestration:** handle intents, coordinate tracked work, and map outcomes into feature state/effects; do not make stores the default home for reusable business policy.
- **UI owns presentation:** rendering, formatting, focus, animation, and screen-local interaction.
- A simple screen-local guard (for example, rejecting a blank search field) may stay in a store. Extract meaningful business rules when they are reusable, independently testable, or correctness-critical; do not create a use case for every trivial operation.
- Child composition defines state/effect mapping, ownership, cancellation, failure isolation, and close semantics.

## Module and engineering rules
- Keep `:ekam-core` platform-neutral and independent of Android, Compose, Hilt, tooling, Studio, vendor SDKs, and LLM providers.
- Keep `:ekam-ai-api` standalone/provider-neutral; no provider SDK, implicit project crawling, network client, or filesystem mutation.
- Prefer immutable state and typed APIs; avoid reflection, global mutable state, stringly routing, and speculative public extension points.
- Propagate CancellationException from suspending tasks and event-source collection.
- `StoreObserver` transition/task/persistence notifications use a bounded asynchronous queue; lifecycle callbacks are synchronous. Isolate callback exceptions; do not catch fatal JVM `Error` in ordinary recovery paths.
- Bound queues/buffers and document overflow, delivery, and acknowledgement.
- Test success, failure, cancellation, concurrency, retry, overload, lifecycle, and cleanup deterministically.
- Consumer examples (Showcase/Todo) must compile against the canonical API.
- AI artifacts are proposals: review, compile, and test before application. Redact secrets/sensitive fields before external processing; consent does not replace redaction.

## AI privacy and implementation boundary
The current `:ekam-ai-api` defines task/context contracts, sensitivity labels, explicit external-provider consent for project source and runtime traces, bounded context, safe relative-path proposal artifacts, validation reports, orchestration, and a version-gated prompt catalog. It does not implement provider adapters, secret scanning/redaction, automatic context collection, IDE UI, compiler/test runner, or filesystem writes. The host owns these responsibilities. Raw and redacted traces both require explicit external trace consent.

## Verification
- Run focused module tests first, then the relevant JVM, Android, Studio, and sample build matrix.
- Verify CI for the exact branch head SHA. Queued/running workflows and older green runs are not proof.
- A DSL prototype in test sources is not a production API.
- Report exact commands, CI links, tested SHA, failures, and remaining limitations. Never claim unobserved test success.

## Release discipline
Do not create a stable release tag or publish packages until release gates are complete and the project owner explicitly approves. Implementation approval and release approval are separate.

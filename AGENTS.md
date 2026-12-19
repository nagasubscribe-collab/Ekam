# AGENTS.md — Ekam repository engineering rules

This repository contains Ekam MVI **1.0**, the first production architecture. The stable 1.0.0 release has not yet been published. Previously published GitHub Packages 1.0.0 artifacts are superseded prototype packages; never treat them as the current API. Use the source on `main` for development and validation until the stable release is explicitly approved and published.

## Required skills

Before substantial work, read the relevant skill:

- Feature/API implementation: `.agents/skills/ekam-feature-engineering/SKILL.md`
- Runtime/concurrency/lifecycle diagnosis: `.agents/skills/ekam-runtime-debugging/SKILL.md`
- Public API and production-readiness review: `.agents/skills/ekam-architecture-review/SKILL.md`

See `docs/ai/EKAM_1_0_AI_SKILLS.md` for the skill pack and AI-readiness roadmap.

## Source-of-truth order

1. Accepted ADRs checked into this branch (including ADR-012 (shared tooling protocol), ADR-013 (child-store composition), and ADR-014 (public architecture ratification)), plus explicitly approved 1.0 design decisions.
2. Compiled public source declarations at the checked-out commit.
3. Executable tests and consumer samples compiled against that same commit.
4. Version-matched tutorials and API reference.
5. README summaries, prompt templates, generated context packs, and comments.

If sources conflict, surface the conflict. Do not invent a missing API or copy superseded prototype examples into the new 1.0.0 implementation.

## Ratified Ekam 1.0 invariants

- One progressive authoring DSL for simple and advanced stores.
- No public command generic; typed task descriptors remain internal.
- Reducers are synchronous and pure; one matched intent handler produces one logical transition.
- I/O, suspension, coroutine launches, dispatchers, and clocks stay outside reducer execution.
- Public runtime event root is extensible and distinct from the serialized tooling protocol.
- Runtime configuration is immutable and injectable; no mandatory mutable global configuration.
- Task retry and event-source retry are separate policies.
- Core persistence is platform-neutral; Android SavedStateHandle integration belongs in `:ekam-android`.
- Child-store composition explicitly defines state projection, intent routing, effect mapping, ownership, cancellation, failure isolation, and close semantics.

## Engineering rules

- Keep `:ekam-core` platform-neutral; Android/Compose/DI/tooling adapters belong in their respective modules.
- Prefer immutable state and typed APIs. Avoid reflection, global mutable state, stringly typed routing, and speculative public extension points.
- Propagate CancellationException from suspending tasks and event-source collection. StoreObserver notifications are delivered asynchronously on a bounded background queue; lifecycle registration callbacks remain synchronous. Isolate observer callback exceptions so they cannot cancel the store actor. Do not catch fatal JVM Error in ordinary recovery paths.
- Bound queues and buffers; document overflow and delivery semantics.
- Treat persistence schema evolution, process death, lifecycle ownership, and close races as first-class behavior.
- Add deterministic tests for success, failure, cancellation, concurrency, retry, lifecycle, and resource cleanup using `:ekam-testing` (`store.test(this)` / `StoreTestScope`, `TestEkamDispatchers`, `TestClock`, `FakeEkamPlatform.create(...)`, and `RecordingNavigator` for Layer 1 JVM store tests, and `EkamComposeRobot` with `given` / `whenUser` / `thenVerify` on Robolectric for Layer 2 Compose UI journeys).
- Add consumer examples that compile against the actual 1.0 API. Todo and Weather samples must compile and run against the canonical API through their repository boundaries.
- Keep AI tooling provider-neutral and optional. Never send project source or runtime traces externally without explicit consent; generated changes must be validated and reviewed before application.

## Verification

- Run focused module tests first, then the complete relevant JVM, Android, Studio, and sample build matrix.
- Verify CI for the exact current branch head SHA. An in-progress workflow, an older successful run, or an uncompiled prototype is not proof.
- A DSL prototype in test sources is not a production API.
- Report exact commands, CI run links, tested SHA, failures, and remaining limitations. Never claim tests passed if they were not observed passing.

## Release discipline

Do not create a stable release tag or publish packages until the remaining release gates are complete and the project owner explicitly approves publication. Treat implementation approval and release approval as separate decisions.

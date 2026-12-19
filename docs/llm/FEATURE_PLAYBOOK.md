# Ekam MVI 1.0 — AI Feature Engineering Playbook

Use when generating/reviewing a feature against current Ekam 1.0 source. This is guidance, not API authority: verify every signature against the checked-out declarations and compile examples in the target module.

## 1. Inspect the project
Read `AGENTS.md` and the relevant skill; check exact commit, Gradle module graph, accepted ADRs, public declarations, and existing consumer patterns. Keep repositories, network clients, vendor SDKs, credentials, and data access in the application layer. Put authoritative business policies, calculations, eligibility, and cross-entry-point workflows in domain code/use cases. Stores orchestrate these operations and map outcomes to feature state; they are not the default home for reusable business rules.

## 2. Place business logic deliberately

Use this split before generating files:
- Put business policies, calculations, eligibility, and workflows that must be consistent across screens, APIs, or background jobs in domain code (a use case or domain service where it adds meaning).
- Keep remote/local access, persistence, caching, SDK calls, and DTO/entity mapping in repository/data implementations.
- Keep the Ekam store focused on feature orchestration: intent handling, tracked async calls, loading/error state, and mapping outcomes into state/effects.
- Keep rendering and presentation-only behavior in UI.

A local interaction guard such as refusing an empty search query may remain in the store. Do not create a use-case class for every trivial operation; extract business behavior when it is meaningful, reused, independently testable, or correctness-critical.

## 3. Define immutable contracts
A feature normally defines immutable `State : EkamState`, typed `Intent : EkamIntent`, and optional `Effect : EkamEffect`. Intents distinguish user actions from async results. Durable information belongs in state; transient navigation/snackbar/permission actions belong in effects. Avoid mutable collections and replayable Boolean flags.

## 4. Implement with canonical DSL
Use `EkamStore<S, I, E>` / `StateStore<S, I, E>` and `ekamStore { on<Intent> { ... } }`. Do not use superseded public command generic, `EkamCommand`, `Reducer`, or `EffectHandler` APIs.

- Handlers are synchronous/pure; compose updates into one logical `reduce { ... }` transition.
- Use `effect(value)` for transient actions.
- Put suspension in tracked `runAsync(key, policy, retryPolicy, onFailure) { ... }`.
- Return typed result intents through `send(resultIntent)`.
- Choose stable key and explicit `Latest`, `Sequential`, `Drop`, or `Concurrent` policy by business semantics.
- Retry only safe operations and use a narrow predicate.
- Handle task failures explicitly where user-visible recovery is needed.

Verify overload, inference, and imports from current source; do not copy sample signatures blindly.

## 5. Store semantics
- `dispatch(intent)` is non-suspending and reports bounded queue acceptance, not processing.
- `send(intent)` waits for synchronous transition commit/failure.
- Neither waits for effects or async tasks.
- `EkamStore.events` is bounded single-consumer; multiple collectors compete.
- `StoreObserver` provides ordered bounded asynchronous diagnostic fan-out; lifecycle callbacks are synchronous. Diagnostics are not durable business events.
- Tooling protocol envelopes differ from runtime event objects.

## 6. Compose and lifecycle
Collect state using lifecycle-aware APIs from `:ekam-android`. Use one lifecycle-aware effects collector. Do not launch untracked business work from composables. Use `source(...)`, `persist(port)`, `child(...)`, and `onStart { ... }` only as supported by source/ADR; check exact order and lifecycle contract.

## 7. Testing
Use `:ekam-testing` and deterministic coroutine test dispatchers/clock. Cover state/effects, task success/failure/cancellation, concurrency/retry, stale-result protection, bounded queues, source lifecycle, child ownership/close races, and persistence restore/write behavior as relevant. The repository has executable cookbook tests in `:ekam-testing` and a docs-snippet verification module; inspect current task names. Run focused tests, then relevant consumer/app/Studio/architecture checks.

## 8. AI privacy and generated changes
Select minimum task-relevant context. Redact credentials, tokens, personal data, and sensitive trace fields before request construction. Obtain explicit consent for external project-source or runtime-trace upload; redacted traces still require trace consent. Treat artifacts as proposals and require review plus host compiler/test validation before applying. Never claim validation unless compilation and tests were both attempted with no errors.

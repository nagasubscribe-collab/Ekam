# GitHub Copilot Instructions — Ekam MVI 1.0

Follow [`AGENTS.md`](../AGENTS.md), the relevant skill in `.agents/skills/`, [the feature playbook](../docs/llm/FEATURE_PLAYBOOK.md), and accepted ADRs. Source declarations and tests at the checked-out commit are authoritative; previously published prototype artifacts are not.

## Core rules
- Use canonical `EkamStore<State, Intent, Effect>` / `StateStore<State, Intent, Effect>` and `ekamStore { on<Intent> { ... } }`. Do not add a public command generic, `EkamCommand`, `Reducer`, `EffectHandler`, or compatibility shim.
- Keep state immutable. Handlers are synchronous and pure; compose one logical transition with `reduce { ... }`.
- Put I/O/suspension in tracked `runAsync(key, policy, retryPolicy, onFailure) { ... }` tasks. Return typed result intents with `send(...)`. Choose stable keys and explicit `Latest`, `Sequential`, `Drop`, or `Concurrent` policies.
- Use `effect(value)` for transient UI behavior and one lifecycle-aware collector for the bounded single-consumer effects flow.
- Distinguish `dispatch` (bounded queue acceptance) from `send` (synchronous transition commit/failure). Neither waits for effects or async tasks.
- `StoreObserver` transition/task/persistence notifications are bounded asynchronous fan-out; lifecycle callbacks are synchronous. `EkamStore.events` is single-consumer, not broadcast.
- Keep `:ekam-core` independent of Android, Compose, Hilt, tooling, Studio, vendor SDKs, and LLM providers. Platform ports/adapters live in their dedicated modules.
- Business rules/policies shared across screens or entry points belong in domain code/use cases. Stores orchestrate and map outcomes to state; repositories own data access; UI owns presentation. Keep simple screen-local guards in the store and avoid trivial use-case wrappers.
- Child connections require explicit state/effect mappings and `OWNED` / `BORROWED` ownership.
- Persistence core contract is platform-neutral; Android SavedStateHandle integration belongs in `:ekam-android`.
- Do not construct stores inside composables or launch untracked business work from composables.

## AI/privacy rules
- Treat model output as proposal data, never as applied code.
- Redact secrets and sensitive trace fields before constructing provider context.
- External project-source uploads require explicit source approval; raw and redacted runtime traces both require explicit trace approval.
- `:ekam-ai-api` provides provider-neutral contracts, bounded context, consent enforcement, safe relative-path artifacts, validation models, and versioned prompts. It does not provide provider SDKs, context crawling, redaction, compiler/test execution, or filesystem writes.
- Require human review and host-side compilation/tests before applying generated artifacts.

## Verification
Run focused module tests first, then relevant CI/consumer checks. Never report compilation or CI success without observing it on the exact candidate SHA.

```bash
./gradlew :ekam-core:test :ekam-flow-model:test :ekam-ai-api:test :ekam-tooling:test :ekam-lint:test
./gradlew :ekam-platform:testDebugUnitTest :ekam-hilt:testDebugUnitTest :ekam-android:testDebugUnitTest :ekam-testing:testDebugUnitTest
```

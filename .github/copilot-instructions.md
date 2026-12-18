# GitHub Copilot Instructions — Ekam MVI 1.0

When writing or editing Android code in this repository, follow [`AGENTS.md`](../AGENTS.md), [`docs/llm/FEATURE_PLAYBOOK.md`](../docs/llm/FEATURE_PLAYBOOK.md), and the accepted ADRs. The compiled source and tests on this branch are authoritative; do not reuse the superseded prototype API from `main` or previously published prototype artifacts.

## Core Rules

- Use the canonical `EkamStore<State, Intent, Effect>` DSL: `ekamStore { on<Intent> { ... } }`. For stores without effects, use the effect-free two-generic factory; do not add a command generic.
- Keep state immutable. Use read-only collections and replace values rather than mutating them.
- Keep each `on<Intent>` handler synchronous and deterministic. Perform one logical state transition with `reduce { ... }`; do not perform I/O, suspend, launch coroutines, or access clocks/dispatchers inside reducer execution.
- Use typed `runAsync(key, policy) { ... }` tasks for repository and other suspending work. Send typed result intents back through the store. Choose `Latest`, `Sequential`, `Drop`, or `Concurrent` deliberately and configure retry only when the operation is safe to repeat.
- Emit one-shot UI behavior with `effect(value)` and collect the bounded effects flow with one lifecycle-aware collector; multiple collectors compete for items.
- Use `:ekam-platform` ports for platform capabilities. Keep Android, Compose, Hilt, and optional tooling out of `:ekam-core`. Install inspector/time-travel tooling only through the optional `:ekam-tooling` module.
- Compose screens observe store state and dispatch intents. Do not construct stores inside `@Composable` functions or launch untracked business work from composables.
- Child stores must define state projection, intent routing, effect mapping, ownership, cancellation, failure isolation, and close behavior explicitly.
- Add deterministic tests for state transitions, effects, task policies, cancellation, retries, concurrency, persistence, and lifecycle/resource cleanup. Use the existing testing helpers and Compose robots where appropriate.

## Verification

Run focused tests while developing, then use the repository CI matrix for the full candidate validation:

```bash
./gradlew :ekam-core:test :ekam-flow-model:test :ekam-ai-api:test :ekam-tooling:test :ekam-lint:test
./gradlew :ekam-platform:testDebugUnitTest :ekam-hilt:testDebugUnitTest :ekam-android:testDebugUnitTest :ekam-testing:testDebugUnitTest
```

Do not report a snippet or API as verified unless it compiled against this branch. Confirm CI on the exact current PR head; an older green run is not evidence for newer commits.

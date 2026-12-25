# GitHub Copilot Instructions — Ekam MVI 1.0

Follow [`AGENTS.md`](../AGENTS.md), the relevant skill in `.agents/skills/`, [the feature playbook](../docs/llm/FEATURE_PLAYBOOK.md), and accepted ADRs (`ADR-013`, `ADR-014`). Source declarations and tests at the checked-out commit are authoritative; previously published prototype artifacts are not.

## Core rules
- Use the **Unified 6-Verb MVI DSL** (`@EkamDsl`): `createStore<State, Action, Event>(...)` or event-free `createStateStore<State, Action>(...)` returning `StateStore<State, Action>`. No marker interfaces, no public command generic, no `SimpleEkamStore`, no `EffectHandler`, and no `EkamViewModel` base class.
- Six verbs: `on<ConcreteAction>`, `onStart`, `observe`, `update`, `task`, `emitEvent`.
- Keep state immutable (plain Kotlin `data class`). `update { copy(...) }` is pure and synchronous (`@EkamDsl` prevents calling `task`/`emitEvent` implicitly inside `update`). Register exact concrete action subtypes once per store.
- Put I/O, suspension, `debounce`, and retries inside `task(key, mode, debounce, retry, onError) { ... }` using `TaskMode` (`Latest`, `Sequential`, `Drop`, `Concurrent`) and `TaskRetryPolicy`. `TaskScope.update` and `TaskScope.emitEvent` route back through the single-writer actor; `CancellationException` always propagates.
- Use `emitEvent(event)` only for bounded, single-consumer ephemeral UI cues (snackbars, navigation, haptics); keep dialogs, banners, and persistent errors in state. Collect `events` once per route via `CollectEvents(viewModel.events)`.
- Standardize Android hosting on **Standalone Store + Thin ViewModel** (~15 lines: `viewModelScope`, `state`, `events`, `onAction`, `onCleared() -> store.close()`). Never construct stores inside `@Composable` functions.
- Distinguish `dispatch` (`Boolean` bounded queue acceptance) from `send` (suspends until synchronous commit/failure). Neither waits for async tasks or UI event collection.
- `StoreObserver` transition/task/observe/persistence notifications use a bounded asynchronous queue; lifecycle callbacks are synchronous. `EkamStore.events` (UI cues) and `EkamStore.diagnostics` (`StoreEvent`) are separate bounded single-consumer streams.
- Keep `:ekam-core` pure JVM and independent of Android, Compose, Hilt, tooling, Studio, vendor SDKs, and LLM providers.
- Business rules/policies shared across screens belong in domain code/use cases; repositories own data access; standalone stores orchestrate; UI presents. Keep simple screen-local guards in the store and avoid trivial use-case wrappers.
- Compose child stores natively via `observe(child.state)`, `observe(child.events)`, and `onClose = { child.close() }` (owned) or omitting close (borrowed).
- Core persistence is platform-neutral (`StatePersistence<S>` / `StateSaver<S>`); `SavedStateHandle.persist(...)` belongs strictly in `:ekam-android`.

## AI/privacy rules
- Treat model output as proposal data, never as applied code.
- Redact secrets and sensitive trace fields before constructing provider context.
- External project-source uploads require explicit source approval; raw and redacted runtime traces both require explicit trace approval.
- `:ekam-ai-api` provides provider-neutral contracts, bounded context, consent enforcement, safe relative-path artifacts, validation models, and versioned prompts (rev 3). It does not provide provider SDKs, context crawling, redaction, compiler/test execution, or filesystem writes.
- Require human review and host-side compilation/tests before applying generated artifacts.

## Verification
Run focused module tests first, then relevant CI/consumer checks. Never report compilation or CI success without observing it on the exact candidate SHA.

```bash
./gradlew :ekam-core:test :ekam-flow-model:test :ekam-ai-api:test :ekam-tooling:test :ekam-lint:test
./gradlew :ekam-platform:testDebugUnitTest :ekam-hilt:testDebugUnitTest :ekam-android:testDebugUnitTest :ekam-testing:testDebugUnitTest
```

# GitHub Copilot Instructions — Ekam MVI 1.0

When writing or editing Android code in this repository, strictly follow [`AGENTS.md`](../AGENTS.md) and [`docs/llm/FEATURE_PLAYBOOK.md`](../docs/llm/FEATURE_PLAYBOOK.md).

## Core Rules
- Organize every feature module (`id("ekam.android.feature")`) into 3 files: `<Name>Contract.kt`, `<Name>Store.kt`, `<Name>Screen.kt`.
- Keep `EkamState` 100% immutable (`data class` with read-only collections) and use `Loadable<T>` (`Idle`, `Loading()`, `Success`, `Failure`) and `PagedState<T>`.
- Keep `Reducer.reduce()` pure and synchronous with explicit `: Transition<State, Command, Effect>` return type.
- Declare `override val concurrencyKey` and `override val concurrencyPolicy` (`Latest`, `Sequential`, `Drop`, `Concurrent`) on every `EkamCommand`.
- Emit one-shot UI events (navigation, snackbars, haptics) as `EkamEffect` collected via `store.CollectEffects { }`.
- Consume `EkamPlatform` ports in features; swap third-party SDKs (Firebase, LaunchDarkly, Statsig, Sentry, Ktor, Play Core) exclusively inside `EkamPlatform.build(context) { ... }`. See `docs/tutorials/05-customizing-platform-ports.md`.
- Add `Modifier.testTag("snake_case_id")` to interactive Compose nodes and write tests with `StoreTestHarness` (Layer 1) and `EkamComposeRobot` (Layer 2).

## Verification Command
```bash
./gradlew :ekam-core:test :ekam-platform:testDebugUnitTest :app:testDebugUnitTest
```

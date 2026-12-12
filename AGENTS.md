# AGENTS.md — Ekam MVI 1.0 AI Coding Ruleset

This repository uses **Ekam MVI 1.0** (`com.ekam.mvi`). Follow these rules strictly when adding or modifying features.

## 1. Golden 3-File Feature Rule
Every new feature module (`:feature:<name>`) uses `id("ekam.android.feature")` and consists of **3 primary files**:
1. `<Name>Contract.kt`: `State` (`EkamState`), `Intent` (`EkamIntent`), `Command` (`EkamCommand`), `Effect` (`EkamEffect`), optional `StateSaver`, `Flags`, and `Experiments`.
2. `<Name>Store.kt`: Pure `Reducer`, isolated `EffectHandler`, and `<Name>StoreHolder`.
3. `<Name>Screen.kt`: Stateless Jetpack Compose UI observing `store.collectState()` and `store.CollectEffects { }`.

## 2. Hard Invariants
- **Pure Reducer**: NEVER launch coroutines, perform I/O, read `System.currentTimeMillis()`, or mutate external objects inside `Reducer.reduce()`. Use `EkamClock` or `Command`s instead.
- **Immutable State**: All `EkamState` classes must be immutable `data class`es using read-only `List`/`Map`/`Set`.
- **One-Shot Effects via Channel**: Never model snackbars, haptics, or navigation as `Boolean` flags in `State`. Emit an `EkamEffect` via `Transition`.
- **Declare ConcurrencyPolicy**: Every `EkamCommand` MUST choose an explicit `ConcurrencyPolicy` (`Latest` for search/refresh, `Drop` for submit/checkout, `Sequential` for cart/queue edits, `Concurrent` for independent reads).
- **Platform Ports Only**: Feature modules MUST depend ONLY on `:ekam-core`, `:ekam-platform`, and `:ekam-android`. Never import Firebase, LaunchDarkly, OkHttp, or Room directly into a feature reducer/screen—use `EkamPlatform` ports.
- **Two-Tier Store Choice**:
  - Simple UI/toggle/filter store → `ekamStore<State, Intent, Effect> { on<Intent> { reduce { ... } } }`.
  - Async/network/AI/checkout store → full `EkamStore` with `Reducer` + `EffectHandler`.
- **UI Testability**: Assign `Modifier.testTag("snake_case_id")` to all primary buttons, inputs, cards, and navigation items.

## 3. Testing Requirements (3-Layer Pyramid)
1. **Layer 1 (JVM)**: Write fast reducer/store tests with `StoreTestHarness` and `TestClock` + `EkamTestFakes`.
2. **Layer 2 (BDD UI)**: Extend `EkamComposeRobot` under Robolectric (`@Config(sdk = [36])`) for critical screen flows.
3. **Layer 3 (E2E)**: Add high-level `.journey.xml` flows under `app/src/journeysTest/` for release-gating journeys.

## 4. Reference Docs
- `docs/llm/FEATURE_PLAYBOOK.md` — Copy-paste 3-file template.
- `docs/llm/ANTI_PATTERNS.md` — What NOT to do.
- `docs/tutorials/05-customizing-platform-ports.md` — Swapping vendor implementations for all 15 `EkamPlatform` ports.
- `docs/ai-tools/AI_CODING_TOOLS_GUIDE.md` — Tool setup & prompt templates (Claude Code, Antigravity, OpenCode, VS Code, Cursor).
- `docs/adr/ADR-001.md` .. `ADR-011.md` — Architectural rationale.

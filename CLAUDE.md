# CLAUDE.md — Ekam MVI 1.0 Workspace Guide

This repository hosts **Ekam MVI 1.0** (`com.ekam.mvi`), a modular, Kotlin-Flows-powered Android MVI framework for Jetpack Compose.

## Mandatory Rules

Follow [`AGENTS.md`](AGENTS.md) strictly on every edit. Key invariants:
1. **3-File Feature Rule**: Every feature module (`:feature:<name>`) uses `id("ekam.android.feature")` and contains `<Name>Contract.kt`, `<Name>Store.kt`, and `<Name>Screen.kt`.
2. **Pure Synchronous Reducer**: Never launch coroutines, perform I/O, call `System.currentTimeMillis()`, or store mutable collections inside `EkamState` or `Reducer.reduce()`.
3. **Exact Core API**:
   - `EkamCommand` overrides `concurrencyKey` and `concurrencyPolicy` (`Latest`, `Sequential`, `Drop`, `Concurrent`) + optional `retryPolicy`.
   - `Loadable<T>` variants are `Loadable.Idle`, `Loadable.Loading(previous)`, `Loadable.Success(data)`, `Loadable.Failure(error, previous)` (prefer `.toLoading()` and `.toFailure(error)`).
   - Declare explicit return type `: Transition<State, Command, Effect>` on `Reducer.reduce(...)`.
4. **Platform Ports Only**: Never import vendor SDKs (Firebase, LaunchDarkly, Sentry, OkHttp) in `:feature:*` modules — consume `EkamPlatform` ports and customize vendors inside `EkamPlatform.build(context) { ... }`.
5. **Two-Tier Stores**: Use `ekamStore { }` for simple local UI/child stores; use full `EkamStore` / `EkamViewModel` for async/network/AI flows.

## Essential Commands

```bash
# Run Layer 1 (Pure JVM Core & Platform) + Layer 2 (BDD Compose Robot on Robolectric)
./gradlew :ekam-core:test :ekam-platform:testDebugUnitTest :app:testDebugUnitTest

# Assemble debug APK
./gradlew :app:assembleDebug

# Publish all 6 library, BOM, and Version Catalog artifacts to Maven Local
./gradlew :ekam-core:publishToMavenLocal :ekam-platform:publishToMavenLocal :ekam-android:publishToMavenLocal :ekam-testing:publishToMavenLocal :ekam-bom:publishToMavenLocal :ekam-catalog:publishToMavenLocal
```

## Deep References

- [`AGENTS.md`](AGENTS.md) — Core invariants & 3-layer testing rules
- [`docs/llm/FEATURE_PLAYBOOK.md`](docs/llm/FEATURE_PLAYBOOK.md) — Golden 3-file feature template
- [`docs/llm/ANTI_PATTERNS.md`](docs/llm/ANTI_PATTERNS.md) — Top 10 MVI anti-patterns to avoid
- [`docs/tutorials/05-customizing-platform-ports.md`](docs/tutorials/05-customizing-platform-ports.md) — Vendor adapter recipes (Firebase, LaunchDarkly, Statsig, Ktor, Sentry, Gemini Nano)
- [`docs/ai-tools/AI_CODING_TOOLS_GUIDE.md`](docs/ai-tools/AI_CODING_TOOLS_GUIDE.md) — Prompt templates & tool-specific workflows

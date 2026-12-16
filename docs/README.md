# Ekam MVI 1.0 Documentation

Welcome to the official documentation for **Ekam MVI 1.0** — a modular, Kotlin-Flows-powered, **LLM-first** Android MVI framework built for Jetpack Compose.

## Recommended Learning Path

### Stage 1 — Fundamentals (start here if you are new to MVI or Ekam)

1. [Ekam Fundamentals](fundamentals/README.md) — A guided beginner path with four short lessons.
2. [1. The Ekam Mental Model](fundamentals/01-mental-model.md) — Store, State, Intent, Reducer, Transition, and the event loop.
3. [2. State, Intent, Reducer & Transition](fundamentals/02-state-intent-reducer.md) — Immutable snapshots and pure state updates.
4. [3. Commands, EffectHandlers & Effects](fundamentals/03-commands-and-effects.md) — Async work, result intents, concurrency, and one-shot events.
5. [4. Compose, ViewModel & Lifecycle](fundamentals/04-compose-and-lifecycle.md) — Lifecycle-aware collection and ownership.
6. [Core Concepts reference](core-concepts.md) — Concise glossary and decision guide.

### Stage 2 — Build and operate real features

7. [Getting Started](getting-started.md) — Add Ekam to Gradle, bootstrap EkamPlatform, and run local tests.
8. [Tutorial 1: Build Your First Feature](tutorials/01-first-feature.md).
9. [Tutorial 2: Flows, Concurrency & Child Stores](tutorials/02-concurrency-and-flows.md).
10. [Tutorial 3: Process Death & Time-Travel](tutorials/03-process-death-and-debugging.md).
11. [Tutorial 4: Testing Pyramid](tutorials/04-testing-pyramid.md).

### Stage 3 — Production integration and tooling

12. [Tutorial 5: Customizing Platform Ports](tutorials/05-customizing-platform-ports.md).
13. [Tutorial 6: Gradle Plugins, BOM & Catalog](tutorials/06-gradle-bom-and-publishing.md).
14. [Tutorial 7: Dependency Injection](tutorials/07-dependency-injection.md).
15. [Tutorial 8: Static Analysis & Architecture Rules](tutorials/08-static-analysis-and-architecture.md).
16. [AI Coding Tools Guide](ai-tools/AI_CODING_TOOLS_GUIDE.md).

## Integrations and Quality Gates

- [Hilt integration](integrations/hilt.md) — singleton platform and individual port bindings, configurer contributions, and `StoreObserver` / `EkamNetworkInterceptor` set multibindings.
- [Detekt and Android Lint integration](integrations/static-analysis.md) — immutable-state checks and vendor-import boundaries.

## Ekam Studio and Runtime Tooling

The repository includes an opt-in runtime-to-desktop tooling path. The standalone Compose Desktop client inspects structured event details, intent/transition/command correlation, transition and command summaries, and bounded allowlisted state snapshots with read-only field diffs.

- [Ekam Studio overview](tooling/EKAM_STUDIO.md)
- [Desktop application: run, connect, build, and download](tooling/EKAM_STUDIO_DESKTOP_MVP.md)
- [Runtime tooling architecture](tooling/DEVELOPER_TOOLING_ARCHITECTURE.md)
- [Inspector runtime and event buffering](tooling/INSPECTOR_RUNTIME.md)
- [Loopback transport and security boundary](tooling/LOOPBACK_TRANSPORT.md)
- [Structured state snapshot bridge](tooling/STATE_SNAPSHOT_BRIDGE.md)
- [Read-only snapshot time travel](tooling/READ_ONLY_TIME_TRAVEL.md)

Start the desktop client with `./gradlew :studio:desktop:run`. The host must explicitly start the loopback server and attach an observer; Studio does not automatically instrument applications. The standard core/platform/testing modules are guarded in CI against accidental dependencies on inspector runtime or desktop UI.

## GitHub Pages

The static documentation site is deployed by `.github/workflows/pages.yml`. Configure **Settings → Pages → Build and deployment → GitHub Actions**. After documentation changes are merged to `main`, the workflow validates required tutorials and integration guides, uploads the `docs/` directory, and deploys it to GitHub Pages. A pull request updates the site only after it is merged; opening a PR does not publish it.

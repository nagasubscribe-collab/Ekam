# Ekam MVI Documentation

> **Start here:** [Ekam 1.0 Getting Started](ekam-1.0.md) for the canonical API, then follow the learning path below. The redesigned implementation is on `main`; stable 1.0.0 has not been published. Historical prototype package instructions are superseded.

## Recommended learning path

1. [Core Concepts](core-concepts.md) — Store, State, Action, Event, and the 6-verb MVI mental model.
2. [Ekam 1.0 Getting Started](ekam-1.0.md) — build a canonical store with the Unified 6-Verb `@EkamDsl`.
3. [Build Your First Feature](tutorials/01-first-feature.md) — implement a complete feature.
4. [Production Android Application Structure](guides/production-android-structure.md) — business-logic ownership, domain/use cases, repositories, stores, DI, persistence, and navigation.
5. [Lifecycle and Concurrency](architecture/lifecycle-and-concurrency.md) — dispatch, tasks, debounce, cancellation, shutdown, and child composition.
6. [Testing Cookbook](testing/cookbook.md) — handlers, tasks, debounce, retries, cancellation, persistence, events, and child stores.
7. [Troubleshooting](troubleshooting.md) — symptom-led diagnosis and fixes.
8. [Architecture Overview](architecture/overview.md) — actual module boundaries and runtime flow.
9. [Public API Reference](api-reference.md) — lookup index for public contracts and ABI snapshots.
10. [Unreleased 1.0 Release Notes](releases/1.0.0.md) — API boundary and release status.

## Tutorials

- [1. Build Your First Feature](tutorials/01-first-feature.md)
- [2. Flows, Concurrency & Child Stores](tutorials/02-concurrency-and-flows.md)
- [3. Process Death & Time-Travel](tutorials/03-process-death-and-debugging.md)
- [4. Testing Pyramid](tutorials/04-testing-pyramid.md)
- [5. Platform Ports & Host Adapters](tutorials/05-customizing-platform-ports.md)
- [6. Gradle Plugins, BOM & Catalog](tutorials/06-gradle-bom-and-publishing.md)
- [7. Dependency Injection](tutorials/07-dependency-injection.md)

## Ekam Studio and Runtime Tooling

The repository includes an opt-in runtime-to-desktop tooling path. The standalone Compose Desktop client inspects structured event details, intent/transition/command correlation, transition and command summaries, and bounded allowlisted state snapshots with read-only field diffs.

- [Ekam Studio overview](tooling/EKAM_STUDIO.md)
- [Desktop application: run, connect, build, and download](tooling/EKAM_STUDIO_DESKTOP_MVP.md)
- [Runtime tooling architecture](tooling/DEVELOPER_TOOLING_ARCHITECTURE.md)
- [Inspector runtime and event buffering](tooling/INSPECTOR_RUNTIME.md)
- [Loopback transport and security boundary](tooling/LOOPBACK_TRANSPORT.md)
- [Structured state snapshot bridge](tooling/STATE_SNAPSHOT_BRIDGE.md)
- [Read-only snapshot time travel](tooling/READ_ONLY_TIME_TRAVEL.md)

Start the desktop client with `./gradlew :studio:desktop:run`. The host must explicitly start the loopback server and attach an observer; Studio does not automatically instrument applications. Standard core/platform/testing modules are guarded in CI against accidental dependencies on inspector runtime or desktop UI.

## Architectural decision guide

When deciding where code belongs, ask what question it answers:

- **What is the business rule?** Domain model, use case, or domain service.
- **Where does the data come from or go?** Repository and data implementation.
- **What happens when this feature receives an action?** Ekam store and its typed intents.
- **How is the result shown or interacted with?** UI/presentation layer.
- **How are implementations connected?** App composition root and dependency injection.

See [Production Android Structure](guides/production-android-structure.md) for examples and edge cases.

## AI coding tools and LLM context

- [AI Coding Tools Guide](ai-tools/AI_CODING_TOOLS_GUIDE.md)
- [LLM Feature Playbook](llm/FEATURE_PLAYBOOK.md)
- [MVI Anti-patterns](llm/ANTI_PATTERNS.md)
- [AI Engineering Skills](ai/EKAM_1_0_AI_SKILLS.md)
- [LLM context index](llms.txt)
- [Complete LLM context pack](llms-full.txt)

## Historical prototype documentation

The [legacy Getting Started](getting-started.md) page is retained as a landing page that directs readers to the canonical 1.0 guide. The [FAQ](faq.md) covers the current 1.0 architecture and release status. Historical prototype package instructions are explicitly marked as superseded.

## GitHub Pages

The Docsify site is built from the contents of `docs/`. Changes to documentation on `main` trigger the Pages workflow automatically; a manual `workflow_dispatch` remains available for a deliberate redeploy. The workflow verifies the required pages, theme assets, and LLM indexes before deployment.

If the site does not update after a successful workflow, check **Settings → Pages → Build and deployment → GitHub Actions** and the deployment job's environment URL.

# Ekam MVI Documentation

> **Current documentation:** Start with the [Ekam 1.0 guide](ekam-1.0.md), [1.0 tutorials](tutorials/01-first-feature.md), and [production acceptance matrix](architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md). The older Getting Started URL is retained as a landing page that points readers to the canonical 1.0 guide; the FAQ covers the current 1.0 architecture and release status.

This documentation site contains both the historical prototype documentation and the redesigned **Ekam MVI 1.0** implementation, now available on `main`. The stable 1.0.0 release has not yet been published; old package instructions are historical and refer to superseded prototype artifacts.

## Recommended Learning Path

1. [Core Concepts](core-concepts.md) — understand Store, State, Intent, Task, Effect, and the MVI mental model.
2. [Ekam 1.0 Getting Started](ekam-1.0.md) — build a canonical store with the progressive DSL.
3. [Tutorial 1: Build Your First Feature](tutorials/01-first-feature.md) — implement a complete feature.
4. [Ekam 1.0 release notes (unreleased)](releases/1.0.0.md) — Review the 1.0 API changes and clean-break policy.
5. [Public API Reference](api-reference.md) — use as a lookup index for public contracts and ABI snapshots.
6. [Tutorial 2: Flows, Concurrency & Child Stores](tutorials/02-concurrency-and-flows.md).
7. [Tutorial 3: Process Death & Time-Travel](tutorials/03-process-death-and-debugging.md).
8. [Tutorial 4: Testing Pyramid](tutorials/04-testing-pyramid.md).
9. [Tutorial 5: Customizing Platform Ports](tutorials/05-customizing-platform-ports.md).
10. [Tutorial 6: Gradle Plugins, BOM & Catalog](tutorials/06-gradle-bom-and-publishing.md).
11. [Tutorial 7: Dependency Injection](tutorials/07-dependency-injection.md).
12. [Troubleshooting](troubleshooting.md) — diagnose common lifecycle, concurrency, and collection mistakes.
13. [AI Coding Tools Guide](ai-tools/AI_CODING_TOOLS_GUIDE.md).

## Historical prototype documentation

The [Getting Started](getting-started.md) page is a compatibility landing page that directs readers to the canonical 1.0 guide. The [FAQ](faq.md) covers the current 1.0 API and release status. Historical prototype package instructions are explicitly marked as superseded.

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

## Architecture and troubleshooting

- [Architecture overview](architecture/overview.md) — module responsibilities and dependency direction.
- [Troubleshooting](troubleshooting.md) — practical diagnostics for common integration failures.

## GitHub Pages

The static documentation site is deployed by `.github/workflows/pages.yml`. Deployment is intentionally manual (`workflow_dispatch`) until the public documentation cutover is approved. Configure **Settings → Pages → Build and deployment → GitHub Actions**, then run the workflow to publish the current contents of `docs/`. Updating files on `main` does not automatically redeploy the site.

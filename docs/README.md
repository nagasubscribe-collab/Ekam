# Ekam MVI 1.0 Documentation

Welcome to the official documentation for **Ekam MVI 1.0** — a modular, Kotlin-Flows-powered, **LLM-first** Android MVI framework built for Jetpack Compose.

<div class="ekam-grid">
  <div class="ekam-card">
    <h3>New to MVI? Core Concepts</h3>
    <p>Learn what a <strong>Store</strong> is, when to use it vs <code>remember</code>, and how MVI compares to MVVM in 5 minutes.</p>
    <p><a href="#/core-concepts">Read beginner's guide &rarr;</a></p>
  </div>
  <div class="ekam-card">
    <h3>5-Minute Quick Start</h3>
    <p>Install Ekam via BOM or convention plugins, wire <code>EkamPlatform</code>, and run your first screen.</p>
    <p><a href="#/getting-started">Start here &rarr;</a></p>
  </div>
  <div class="ekam-card">
    <h3>Core MVI Tutorials</h3>
    <p>Learn the 3-file feature layout, <code>ConcurrencyPolicy</code>, Kotlin Flows, child stores, and time-travel debugging.</p>
    <p><a href="#/tutorials/01-first-feature">Build a feature &rarr;</a></p>
  </div>
  <div class="ekam-card">
    <h3>Customize Any Port</h3>
    <p>Drop-in adapters for Firebase, LaunchDarkly, Statsig, Retrofit/Ktor, Sentry, Play Core, and Gemini Nano.</p>
    <p><a href="#/tutorials/05-customizing-platform-ports">Open cookbook &rarr;</a></p>
  </div>
  <div class="ekam-card">
    <h3>AI Tools &amp; LLM Context Pack</h3>
    <p>Feed <a href="llms-full.txt" target="_blank"><code>llms-full.txt</code></a> or <a href="llms.txt" target="_blank"><code>llms.txt</code></a> straight into Claude Code, Cursor, Antigravity, OpenCode, or Copilot.</p>
    <p><a href="#/ai-tools/AI_CODING_TOOLS_GUIDE">Configure your AI tool &rarr;</a></p>
  </div>
  <div class="ekam-card">
    <h3>Frequently Asked Questions</h3>
    <p>Deep answers on Store vs ViewModel, FIFO concurrency, retries, 401 refresh, release perf, and KMP.</p>
    <p><a href="#/faq">Read the FAQ &rarr;</a></p>
  </div>
</div>

## How Ekam Works

Every screen in Ekam follows one predictable, Kotlin-Flows-backed unidirectional loop:

```mermaid
flowchart LR
    UI["Compose Screen<br/>collectState() / CollectEffects"]
    ES["EventSource&lt;Intent&gt;<br/>Flow (WhileSubscribed)"]
    RED["Pure Sync Reducer<br/>(State, Intent) &rarr; Transition"]
    STATE["StateFlow&lt;State&gt;<br/>+ StateSaver"]
    EFF["Buffered Channel&lt;Effect&gt;<br/>receiveAsFlow()"]
    CONC["Command Runner<br/>Latest | Sequential | Drop | Concurrent"]
    EH["EffectHandler<br/>(IO / EkamPlatform Ports)"]
    OBS["Read-Only StoreObservers<br/>Time-Travel · Analytics · Perf · Crash"]

    UI -- "dispatch(Intent)" --> RED
    ES -- "emit Intent" --> RED
    RED --> STATE
    RED --> EFF
    RED -- "EkamCommand" --> CONC
    STATE -. "recompose" .-> UI
    EFF -. "repeatOnLifecycle" .-> UI
    CONC --> EH
    EH -- "result / onError Intent" --> RED
    RED -. "audit" .-> OBS
```

## Recommended Learning Path

1. **[Core Concepts (Beginner's Guide)](core-concepts.md)** — Understand what a Store is, State vs Intent vs Command vs Effect, when to use a Store vs `remember`, and MVI vs MVVM.
2. **[Getting Started](getting-started.md)** — Add Ekam to Gradle, bootstrap `EkamPlatform`, and run the local test suite.
3. **[Tutorial 1: Build Your First Feature](tutorials/01-first-feature.md)** — Choose between Tier 1 (`ekamStore { }`) and Tier 2 (`Contract` + `Store` + `Screen`) with `Loadable<T>` and `PagedState<T>`.
4. **[Tutorial 2: Flows, Concurrency & Child Stores](tutorials/02-concurrency-and-flows.md)** — Master `Latest`, `Sequential`, `Drop`, `Concurrent`, `RetryPolicy`, `EventSource`, and `connectChild(...)`.
5. **[Tutorial 3: Process Death & Time-Travel](tutorials/03-process-death-and-debugging.md)** — Persist drafts safely with `StateSaver`, catch mutation bugs with `StrictModeValidator`, and export AI Trace JSON.
6. **[Tutorial 4: 3-Layer Testing Pyramid](tutorials/04-testing-pyramid.md)** — Combine millisecond `StoreTestHarness` tests, BDD `EkamComposeRobot` tests, and Android Studio `.journey.xml` flows.
7. **[Tutorial 5: Customizing All 15 Platform Ports](tutorials/05-customizing-platform-ports.md)** — Swap any default port with Firebase, LaunchDarkly, Statsig, Sentry, Retrofit/Ktor, Play Core, or custom on-device AI.
8. **[Tutorial 6: Gradle Plugins, BOM & Catalog](tutorials/06-gradle-bom-and-publishing.md)** — Publish and upgrade Ekam across multi-module or multi-repo apps in one version bump.
9. **[Tutorial 7: Dependency Injection (Hilt, Koin & Manual DI)](tutorials/07-dependency-injection.md)** — Wire `EkamPlatform` and `EkamViewModel` cleanly into Hilt, Koin, or zero-framework Manual DI.
10. **[AI Coding Tools Guide](ai-tools/AI_CODING_TOOLS_GUIDE.md)** — Supercharge Claude Code, Antigravity, OpenCode, VS Code, and Cursor with Ekam's built-in LLM pack.

## Ekam Studio and Runtime Tooling

The repository now includes an opt-in runtime-to-desktop tooling path. The standalone Compose Desktop application can inspect structured event details and intent/transition/command correlation, see transition changed-fields/reducer timing and command outcome summaries, and browse bounded allowlisted state snapshots with read-only field diffs. Reconnect behavior and slow-client queue bounds are covered by loopback integration tests.

- [Ekam Studio overview](tooling/EKAM_STUDIO.md)
- [Desktop application setup and usage](tooling/EKAM_STUDIO_DESKTOP_MVP.md)
- [Runtime tooling architecture](tooling/DEVELOPER_TOOLING_ARCHITECTURE.md)
- [Inspector runtime and event buffering](tooling/INSPECTOR_RUNTIME.md)
- [Loopback transport and security boundary](tooling/LOOPBACK_TRANSPORT.md)
- [Structured state snapshot bridge](tooling/STATE_SNAPSHOT_BRIDGE.md)
- [Read-only snapshot time travel](tooling/READ_ONLY_TIME_TRAVEL.md)

Start the desktop client with `./gradlew :studio:desktop:run`. The host app must explicitly enable and start its loopback tooling server and register the snapshot observer if state history is required. Studio never sends commands, replays execution, or restores historical state. The standard core/platform/testing modules are guarded in CI against accidental dependencies on the inspector runtime or desktop UI.

## Enabling GitHub Pages on Your Fork / Repo

This documentation site is pre-configured for **zero-build GitHub Pages**:

1. Push your repository to GitHub.
2. Open **Repository Settings → Pages**.
3. Under **Build and deployment**, choose **GitHub Actions** (uses `.github/workflows/pages.yml` automatically) **or** choose **Deploy from a branch** → Branch `main` → Folder `/docs`.
4. Your interactive docs site will be live at `https://<your-username>.github.io/<your-repo>/` within ~60 seconds.

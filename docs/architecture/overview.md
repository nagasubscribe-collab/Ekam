# Ekam 1.0 architecture overview

Ekam separates the deterministic state engine from platform integration and optional developer tooling. The intended dependency direction keeps the core usable without Android, a dependency-injection framework, vendor SDKs, or the desktop inspector.

## Module responsibilities

| Module / area | Responsibility | When an application needs it |
|---|---|---|
| `:ekam-core` | Store contract and DSL, serialized transitions, task policies, runtime configuration, persistence port, observers, child composition | Every Ekam store |
| `:ekam-platform` | Platform service ports, platform defaults, and conversion to core runtime configuration | Apps using the platform service abstractions |
| `:ekam-android` | Android lifecycle/Compose integration and Android persistence adapters | Android applications |
| `:ekam-hilt` | Optional Hilt bindings and multibindings | Hilt-based applications |
| `:ekam-testing` | Test fixtures, dispatchers, and deterministic store-test support | Tests |
| `:ekam-tooling` | Opt-in inspector observer, strict-mode validation, tooling protocol, and time-travel projection | Debug/developer inspection |
| `:ekam-flow-model` | Flow graph model and evidence types used by developer tooling | Tooling consumers |
| `:ekam-ai-api` | AI prompt catalog and structured coding-agent artifacts | AI-assisted development integrations |
| Studio | Desktop client for the opt-in tooling connection | Developers who want a desktop inspector |

The repository also contains showcase and sample applications. They demonstrate consumer composition; they are not required runtime dependencies.

## Conceptual dependency map

```mermaid
flowchart TB
  App[Application / feature stores]
  Core[ekam-core]
  Platform[ekam-platform]
  Android[ekam-android]
  Hilt[ekam-hilt]
  Testing[ekam-testing]
  Tooling[ekam-tooling]
  Flow[ekam-flow-model]
  Studio[Ekam Studio]
  AI[ekam-ai-api]

  App --> Core
  App --> Platform
  App --> Android
  App -. optional .-> Hilt
  App -. tests .-> Testing
  Platform --> Core
  Android --> Core
  Hilt --> Platform
  Hilt --> Core
  Tooling --> Core
  Tooling --> Flow
  Studio -. tooling protocol .-> Tooling
  AI -. optional developer integration .-> App
```

This is a conceptual view of responsibilities, not a substitute for Gradle's actual compile/runtime dependency graph. Use the module build files and CI architecture-boundary checks as the authority for exact edges. In particular, `:ekam-core` must not depend on Android, Hilt, Studio, or `:ekam-tooling`; tooling is attached through core observer extension points.

## Runtime path

1. A UI or feature dispatches a typed intent to its store.
2. The core actor accepts the intent and runs one synchronous handler.
3. The handler commits an immutable state transition and may enqueue an effect or declare asynchronous work.
4. Tasks execute outside the transition path and return through typed intents.
5. Observers receive diagnostics through the bounded asynchronous observer channel.
6. Optional tooling observes transitions and projects bounded inspection data without rewinding or mutating live store state.

## Design boundaries

- **Core owns correctness:** serialization, state transitions, task lifecycle, queue semantics, and child ownership.
- **The host owns integrations:** vendor SDK adapters are implemented and configured by the application; a port interface does not imply Ekam ships a vendor adapter.
- **Android stays optional:** Android lifecycle and SavedState types belong in Android adapters, not core.
- **Tooling stays opt-in:** ordinary stores do not require a desktop client or inspector runtime.
- **Tests exercise contracts:** use deterministic dispatchers and test fixtures; do not rely on wall-clock sleeps for concurrency assertions.

Continue with [Core Concepts](../core-concepts.md), [Getting Started](../ekam-1.0.md), and [the testing tutorial](../tutorials/04-testing-pyramid.md).

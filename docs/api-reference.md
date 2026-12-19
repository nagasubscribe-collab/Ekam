# Ekam 1.0 public API reference

This page is the navigation index for the first-production-release API. The canonical authoring guide is [Ekam 1.0](ekam-1.0.md); this page identifies the public contracts, module boundaries, and machine-checked binary API snapshots.

## Core store API

The primary API is `EkamStore<S, I, E>`, created with the progressive `ekamStore` DSL.

- `EkamState`, `EkamIntent`, and `EkamEffect` define immutable state, typed inputs/results, and one-shot UI effects.
- `ekamStore<S, I>` creates an effect-free store without a public no-effect marker type.
- `ekamStore<S, I, E>` creates an effect-enabled store.
- `EkamStoreBuilder.on<Intent>` registers synchronous typed handlers; each handler composes one `reduce` transition.
- `runAsync` schedules suspendable work with `Concurrent`, `Latest`, `Drop`, or `Sequential` policies. Task results re-enter the actor through typed `send`.
- `StatePersistence<S>` is the platform-neutral restore/persist boundary.
- `EkamStoreConfig` and `EkamRuntime` provide immutable per-store and execution configuration.
- `EkamStore.child` declares child composition with explicit state/effect mapping and `OWNED` or `BORROWED` lifecycle ownership.
- `StoreObserver` receives bounded asynchronous diagnostics; `state`, `effects`, and `events` retain their documented flow semantics.

See [the full API and lifecycle guide](ekam-1.0.md) for exact usage and behavioral contracts.

## Ekam 1.0 modules

These are source modules in the repository, **not a statement that stable 1.0.0 artifacts are currently published**. See [release status](releases/1.0.0.md) before using dependency coordinates.

| Artifact | Public responsibility |
|---|---|
| `ekam-core` | Store contract, DSL, actor, task policies, runtime configuration, persistence and observability |
| `ekam-platform` | Platform ports and platform-to-runtime configuration |
| `ekam-android` | Compose collection and Android SavedState persistence adapters |
| `ekam-hilt` | Hilt runtime, observer, and network-interceptor multibindings |
| `ekam-testing` | Test dispatchers, fixtures, and deterministic store testing helpers |
| `ekam-ai-api` | AI prompt catalog and structured coding-agent artifacts |
| `ekam-flow-model` | Flow graph model and evidence types |
| `ekam-tooling` | Opt-in inspector, strict-mode validation, time-travel projection, and tooling protocol |

The core module does not depend on Android, Hilt, Studio, or `ekam-tooling`. Optional tooling is installed through the runtime observer extension point.

## Binary API compatibility snapshots

The Kotlin ABI plugin snapshots the public JVM surface for the ABI-governed modules. CI runs `checkKotlinAbi` against these checked-in files:

- [Core ABI snapshot](../ekam-core/api/ekam-core.api)
- [Tooling ABI snapshot](../ekam-tooling/api/ekam-tooling.api)
- [AI API snapshot](../ekam-ai-api/api/ekam-ai-api.api)
- [Flow Model ABI snapshot](../ekam-flow-model/api/ekam-flow-model.api)

A public API change must update the relevant snapshot intentionally and include API/behavioral review. ABI snapshots are machine-readable compatibility evidence; they do not replace semantic API documentation or consumer compilation.

## Consumer compile examples

The source examples in `verification/docs-snippets` compile the effect-free quick start, effect/task DSL, persistence port, child ownership mapping, and optional tooling installation. CI compiles this module as part of the core/JVM gate.

For learning, start with [Core Concepts](core-concepts.md), continue to [Getting Started](ekam-1.0.md), and build a feature with [Tutorial 1](tutorials/01-first-feature.md). Use this page as a lookup index after learning the basic store model.

# Ekam 2.0 production acceptance matrix

This matrix is the release gate for the 2.0 redesign. A check is complete only when the implementation exists on the release candidate and deterministic tests and consumer builds pass on that exact commit.

## Core runtime

| Capability | Acceptance evidence | Status |
|---|---|---|
| Canonical EkamStore<S, I, E> with no command generic | Public API compile test and consumer modules | Implemented; compile gate pending after latest changes |
| Progressive typed on<Intent> DSL | Core DSL tests and sample stores | Implemented |
| Serialized synchronous transitions | Actor and state-transition tests | Implemented |
| Async tasks and typed result dispatch | Task lifecycle and result-routing tests | Implemented |
| Concurrent, Latest, Drop and Sequential policies | Deterministic policy tests | Implemented; hardening review remains |
| Retry and cancellation isolation | Retry, result-dispatch and close tests | Implemented |
| Native child-store composition and ownership | Parent/child lifecycle tests | Implemented; race review remains |
| Persistence and close hooks | Persistence and shutdown tests | Implemented |
| Bounded effects and runtime event delivery semantics | Queue tests and public contract documentation | Partial: effects bounded; runtime events currently single-consumer |
| Observer callbacks and Hilt runtime wiring | Observer tests and Hilt component tests | Implemented in current branch changes; CI pending |
| Inspector, time travel and strict mode | Registry, historical/live-head and warning tests | Implemented in current branch changes; CI pending |
| Runtime/platform injection | JVM runtime tests and Hilt integration | Implemented in current branch changes; CI pending |

## Migration

| Area | Acceptance evidence | Status |
|---|---|---|
| Android ViewModel and SavedState integration | Android module tests | Migrated; CI previously passed |
| Showcase stores and child composition | Showcase module tests | Migrated; CI previously passed |
| Todo sample and repository boundary | Standalone sample unit tests and APK build | Effect-message assertion fixed; rerun pending |
| Lab and RoastOps | Direct 2.0 DSL; no feature-local legacy reducer/handler adapters | Remaining migration work |
| Public 1.0 authoring types | No unintended public Reducer, EffectHandler, command generic, or old factory API | Remaining API audit |
| Source layout | New implementation in EkamStore.kt; legacy implementation isolated | Done |

## Documentation and release

| Area | Acceptance evidence | Status |
|---|---|---|
| README and quick start | All snippets compile against 2.0 | Remaining |
| Tutorials and API reference | Complete end-to-end 2.0 learning path | Remaining |
| AI skill pack | Provider-neutral instructions reference only canonical API | Review required |
| Architecture and migration guide | ADRs and 1.0-to-2.0 migration notes | Remaining |
| CI acceptance | All required workflows green on exact release candidate SHA | Pending |
| Release readiness | API compatibility, lifecycle, concurrency, security and dependency review | Pending |

## Release rule

Do not publish stable 2.0 or merge the redesign until every required row is complete, the complete CI matrix is green on the exact candidate SHA, and the project owner approves release.
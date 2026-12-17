# Ekam 2.0 production acceptance matrix

This matrix is the release gate for the 2.0 redesign. A check is complete only when the implementation exists on the release candidate and deterministic tests and consumer builds pass on that exact commit.

## Core runtime

| Capability | Acceptance evidence | Status |
|---|---|---|
| Canonical EkamStore<S, I, E> with no command generic | Public API compile test and consumer modules | Verified on CI run 49985420305 / 3102f7c |
| Progressive typed on<Intent> DSL | Core DSL tests and sample stores | Verified on CI run 49985420305 / 3102f7c |
| Serialized synchronous transitions | Actor and state-transition tests | Verified on CI run 49985420305 / 3102f7c |
| Async tasks and typed result dispatch | Task lifecycle and result-routing tests | Verified on CI run 49985420305 / 3102f7c |
| Concurrent, Latest, Drop and Sequential policies | Deterministic policy tests | Verified on CI run 49985420305 / 3102f7c; race/performance review remains |
| Retry and cancellation isolation | Retry, result-dispatch and close tests | Verified on CI run 49985420305 / 3102f7c |
| Native child-store composition and ownership | Parent/child lifecycle tests | Verified on CI run 49985420305 / 3102f7c; stress/race review remains |
| Persistence and close hooks | Persistence and shutdown tests | Verified on CI run 49985420305 / 3102f7c |
| Bounded effects and runtime event delivery semantics | Queue tests and public contract documentation | Implemented: effects and events are bounded single-consumer queues; event overflow is observable via droppedEventCount |
| Observer callbacks and Hilt runtime wiring | Observer tests and Hilt component tests | Verified on CI run 49985420305 / 3102f7c |
| Inspector, time travel and strict mode | Registry, historical/live-head and warning tests | Verified on CI run 49985420305 / 3102f7c |
| Runtime/platform injection | JVM runtime tests and Hilt integration | Verified on CI run 49985420305 / 3102f7c |

## Migration

| Area | Acceptance evidence | Status |
|---|---|---|
| Android ViewModel and SavedState integration | Android module tests | Migrated; CI previously passed |
| Showcase stores and child composition | Showcase module tests | Migrated; CI previously passed |
| Todo sample and repository boundary | Standalone sample unit tests and APK build | Verified on CI run 49985420305 / 3102f7c |
| Lab and RoastOps | Direct 2.0 DSL; no feature-local legacy reducer/handler adapters | Migrated; verified by showcase CI on 3102f7c |
| Public 1.0 authoring types | No unintended public Reducer, EffectHandler, command generic, or old factory API | Legacy authoring types internalized in core; full binary/API dump review still required |
| Source layout | New implementation in EkamStore.kt; legacy implementation isolated | Done |

## Documentation and release

| Area | Acceptance evidence | Status |
|---|---|---|
| README and quick start | All snippets compile against 2.0 | Remaining |
| Tutorials and API reference | Complete end-to-end 2.0 learning path | Remaining |
| AI skill pack | Provider-neutral instructions reference only canonical API | Review required |
| Architecture and migration guide | ADRs and 1.0-to-2.0 migration notes | Remaining |
| CI acceptance | All required workflows green on exact release candidate SHA | Latest PR CI fully green on 3102f7c; rerun required after subsequent changes |
| Release readiness | API compatibility, lifecycle, concurrency, security and dependency review | Pending |

## Current validation snapshot

- Last fully green CI: [run 49985420305](https://github.com/nagasubscribe-collab/Ekam/actions/runs/49985420305), head `3102f7cda96c64b350ced4baab16ca4920ef69a8`.
- All five required jobs and the CI summary passed: core/JVM, Android/Hilt, Showcase, Todo sample/APK, and architecture boundaries.
- This is a branch validation snapshot, not a stable release approval. API compatibility review, full documentation/tutorial migration, and stress testing remain release gates.

## Release rule

Do not publish stable 2.0 or merge the redesign until every required row is complete, the complete CI matrix is green on the exact candidate SHA, and the project owner approves release.
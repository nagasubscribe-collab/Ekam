# Ekam 2.0 production acceptance matrix

This matrix is the release gate for the 2.0 redesign. A check is complete only when the implementation exists on the candidate revision and deterministic tests plus consumer builds pass on that exact commit.

**Candidate branch:** `feat/ekam-2.0`  
**Current candidate:** `df0fabf81281713265b9f23aca28e270ef9e7ff7`  
**PR:** [#58](https://github.com/nagasubscribe-collab/Ekam/pull/58) (draft; not approved for merge or release)

## Core runtime

| Capability | Acceptance evidence | Current assessment |
|---|---|---|
| Canonical `EkamStore<S, I, E>`, no command generic | Public API compile test and external consumer compile | Implemented; binary/API dump audit pending |
| Progressive typed `on<Intent>` DSL | Core DSL tests and consumer stores | Implemented; core/JVM job passed on prior candidate `c81c332` |
| Serialized synchronous transitions | Actor ordering and state atomicity tests | Implemented; core/JVM job passed on prior candidate |
| Typed asynchronous tasks and result dispatch | Result routing, retry, cancellation and task lifecycle tests | Implemented; stress coverage still required |
| Concurrent, Latest, Drop and Sequential | Deterministic ordering and cancellation tests | Implemented; stress/performance review pending |
| Retry and cancellation isolation | Retry predicate, backoff, cancellation and result-dispatch tests | Implemented; stress review pending |
| Child-store composition and ownership | Attach/detach, parent close, child close and failure isolation tests | Hardened: parent close retains detached connections until `closeAndJoin` awaits forwarding collectors and owned child jobs; regression tests cover concurrent joins and close-then-join cleanup. CI verification pending on latest candidate |
| Persistence and close hooks | Restore ordering, persistence failure and deterministic shutdown tests | Implemented; lifecycle stress review pending |
| Bounded effects and runtime events | Overflow tests, observable counters and documented single-consumer semantics | Implemented; overflow counters and contract documented |
| Observer callbacks | Observer isolation and callback contract tests | Implemented; platform adapter migration was fixed in `2bf6382`; latest CI pending |
| Hilt runtime/observer wiring | Hilt component test proving injected `EkamRuntime` receives platform dispatchers, clock and observer set | Implemented; duplicate runtime provider removed; Hilt component test passed on last fully green candidate `ee386ad`, rerun required on current candidate |
| Inspector, time travel and strict mode | Registration, historical/live-head separation and warning tests | Implemented in core; latest candidate verification pending |
| Platform-neutral core | Dependency graph and architecture boundary checks | Architecture-boundary and core jobs passed on prior candidate |

## Consumer migration

| Area | Acceptance evidence | Current assessment |
|---|---|---|
| Android ViewModel and SavedState integration | Android module tests against canonical store | Migrated; verify on current candidate |
| Showcase stores and child composition | Showcase builds/tests against canonical store | Migrated; Showcase feature/app job passed on last fully green candidate `ee386ad`, rerun required on current candidate |
| Todo sample and repository boundary | Standalone sample unit tests and APK build | Migrated; standalone sample tests and APK build passed on last fully green candidate `ee386ad`, rerun required on current candidate |
| Lab and RoastOps | Direct 2.0 DSL with no feature-local legacy reducer/handler adapters | Directly migrated to the canonical 2.0 DSL; source audit found no feature-local legacy reducer/handler adapters |
| Legacy authoring implementation | No old command/reducer/handler authoring surface in consumer API | Core legacy types internalized; search all modules and inspect public API dump |
| Source layout | Canonical implementation in `EkamStore.kt`; legacy implementation isolated | Done |

## Documentation and AI readiness

| Area | Acceptance evidence | Current assessment |
|---|---|---|
| README and quick start | All snippets compile against the 2.0 source branch | README rewritten for 2.0; compile-check every snippet |
| Beginner concepts and tutorials | End-to-end learning path with no stale 1.0 API examples | Core concepts and tutorials 03/04/06/07 updated; remaining tutorials and all snippets still require a complete consistency/compile audit |
| API reference | Generated or verified against compiled public declarations | Pending |
| AI skill pack | Skills use canonical names and exact implemented contracts | Core skills, 2.0 prompt catalog, LLM context packs, feature playbook, and anti-pattern guide updated; generated API context, snippet compile audit, and external agent evaluation remain open |
| Architecture decisions | ADRs accurately describe implementation and accepted trade-offs | Review pending |
| Release notes and versioning | 2.0 version metadata, publication coordinates and release notes reviewed | Pending; current published artifacts are 1.0.0 |

## CI and release engineering

| Gate | Evidence | Current assessment |
|---|---|---|
| Publication coverage | Every documented public module is included in the BOM/catalog and release publication workflow | Hilt is included in the version catalog, BOM constraints, and tagged-release publication task; generated POM/module metadata and staged consumer resolution still need verification. Tooling modules remain source-only pending an explicit public-artifact decision |
|---|---|---|
| Full required CI matrix | All required jobs green on exact candidate SHA | Last fully green source candidate was `559f10e`: [#49991307714](https://github.com/nagasubscribe-collab/Ekam/actions/runs/49991307714), all six jobs successful; latest AI/docs candidate requires a fresh run |
| API/binary compatibility | Kotlin API dump plus JVM/Android ABI review | Public source-level compile contract exists; no checked-in ABI baseline or automated binary compatibility gate yet |
| Concurrency and lifecycle stress | Repeated deterministic stress tests, no leaks/deadlocks | Pending |
| Security/privacy | Redaction, diagnostics payload and dependency review | Pending |
| Dependency boundaries | Core/platform/Android/Studio dependency graph reviewed | Partial; architecture boundary job passed on prior candidate |
| Publication | Staging publish, POM/metadata, sources/Javadoc, signing and consumer smoke test | Pending |
| External consumer | Separate minimal Android consumer builds against candidate artifacts | Pending |

## Current validation snapshot

- Current candidate: `14b60683cb40885a38fb8b46505ad42cd9840c60`.
- CI for this candidate is required; the last fully green source candidate is `559f10e`.
- Full required CI passed on the exact candidate: [run #49989727834](https://github.com/nagasubscribe-collab/Ekam/actions/runs/49989727834). All six jobs succeeded: core/JVM, Android platform/integrations, Showcase, standalone Todo, architecture boundaries, and required CI summary.
- The successful run verifies the recent Todo and Showcase removal of obsolete `EkamRuntimeConfig.configure()` calls and the removal of a duplicate Hilt `EkamRuntime` provider.
- The previous run for `33a79f8` was cancelled after the newer candidate run started; it is not a failure of the current candidate.
- CI green is necessary but not sufficient for release. The remaining release gates below are still open and must be evidenced on a release candidate.

## Release rule

Do not merge the redesign or publish stable 2.0 until every required row is complete, the full CI matrix is green on the exact release candidate SHA, the public API and binary surface have been reviewed, and the project owner explicitly approves the release.

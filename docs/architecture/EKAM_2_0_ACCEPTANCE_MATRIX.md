# Ekam 2.0 production acceptance matrix

This matrix is the release gate for the 2.0 redesign. A capability is complete only when the implementation exists on the candidate revision and deterministic tests plus consumer builds pass on that exact commit.

**Candidate branch:** `feat/ekam-2.0`  
**Last fully verified candidate:** `64d51d0826ac1ce250f17d679b5c232eb4f63985` (historical checkpoint; later commits require a fresh full matrix)  
**PR:** [#58](https://github.com/nagasubscribe-collab/Ekam/pull/58) (draft; not approved for merge or release)

## Core runtime

| Capability | Acceptance evidence | Current assessment |
|---|---|---|
| Canonical `EkamStore<S, I, E>`; no public command generic | Public API compile test and independent published-artifact consumer | Implemented; external consumer compiles against the published 2.0 core/BOM and applies the Gradle plugin. Automated ABI baseline remains open |
| Progressive typed `on<Intent>` DSL | Core DSL tests and external consumer store | Implemented; core/JVM job passed on the last verified candidate |
| Serialized synchronous transitions | Actor ordering and state atomicity tests | Implemented; core/JVM job passed |
| Typed asynchronous tasks and result dispatch | Result routing, retry, cancellation and task lifecycle tests | Implemented; core/JVM job passed |
| Concurrent, Latest, Drop and Sequential | Deterministic ordering and cancellation tests | Implemented; broader performance/soak review remains open |
| Retry and cancellation isolation | Retry predicate, backoff, cancellation and result-dispatch tests | Implemented; broader fault-injection review remains open |
| Child-store composition and ownership | Attach/detach, competing parents, parent-close race, borrowed reattach and close/join tests | Hardened; deterministic parent-close/attach race repeated 12 times, competing attachment and reattachment-after-forwarder-stop tests pass |
| Persistence and close hooks | Restore ordering, persistence failure and deterministic shutdown tests | Implemented; lifecycle soak review remains open |
| Bounded effects and runtime events | Overflow tests, observable counters and documented single-consumer semantics | Implemented; overflow counters and contract documented |
| Observer callbacks | Observer isolation and callback contract tests | Implemented; callback cancellation isolation test passes |
| Hilt runtime/observer wiring | Hilt component test proving injected runtime receives platform dispatchers, clock and observer set | Implemented; duplicate runtime provider removed; Hilt tests pass with Robolectric 4.18.1 |
| Inspector, time travel and strict mode | Registration, historical/live-head separation and warning tests | Implemented; core/JVM job passed |
| Platform-neutral core | Dependency graph and architecture boundary checks | Implemented; architecture-boundary job passed |

## Consumer migration

| Area | Acceptance evidence | Current assessment |
|---|---|---|
| Android ViewModel and SavedState integration | Android module tests against canonical store | Migrated; Android platform/integration job passed |
| Showcase stores and child composition | Showcase builds/tests against canonical store | Migrated; Showcase feature/app job passed |
| Todo sample and repository boundary | Standalone sample unit tests and APK build | Migrated; standalone sample tests and APK build passed |
| Lab and RoastOps | Direct 2.0 DSL with no feature-local legacy reducer/handler adapters | Directly migrated; source audit found no feature-local legacy adapters |
| Legacy authoring implementation | No old command/reducer/handler authoring surface in consumer API | Legacy implementation types are internal; public store API has three type parameters. ABI dump review remains open |
| Source layout | Canonical implementation in `EkamStore.kt`; legacy implementation isolated | Complete |

## Documentation and AI readiness

| Area | Acceptance evidence | Current assessment |
|---|---|---|
| README and quick start | 2.0-first snippets and canonical DSL | README and getting-started guide rewritten for 2.0; compile-check every documented snippet remains open |
| Beginner concepts and tutorials | End-to-end learning path without stale 1.0 API examples | Core concepts and tutorials 01–07 describe the 2.0 path; complete snippet compile audit remains open |
| API reference | Generated or verified against compiled public declarations | Pending; source-level public API reviewed, no generated API reference/baseline checked in |
| AI skill pack | Skills use canonical names and exact implemented contracts | 2.0 prompt catalog, LLM context packs, feature playbook, anti-patterns and repository agent guidance updated; external agent evaluation remains open |
| Architecture decisions | ADRs accurately describe implementation and accepted trade-offs | Reviewed against ADR-013 and ADR-014; implementation/API consistency review remains open |
| Release notes and versioning | 2.0 version metadata, publication coordinates and reviewed release notes | Draft release notes added; final product/release review remains open |

## CI and release engineering

| Gate | Evidence | Current assessment |
|---|---|---|
| Publication coverage | Every documented public artifact is represented in the BOM/catalog and release workflow | Runtime libraries, BOM/catalog and Gradle convention-plugin markers are configured for tagged publication; tooling modules remain source-only pending an explicit public-artifact decision |
| Full required CI matrix | All required jobs green on exact candidate SHA | Historical pass on `64d51d0`: [run #49996328596](https://github.com/nagasubscribe-collab/Ekam/actions/runs/49996328596). Later candidate commits require a fresh successful run |
| API/binary compatibility | Kotlin API dump plus JVM/Android ABI review | Pending; no checked-in ABI baseline or automated binary compatibility gate |
| Concurrency and lifecycle stress | Repeated deterministic stress tests, no leaks/deadlocks | Deterministic lifecycle race and close/join tests pass; broader soak/performance testing remains open |
| Security/privacy | Redaction, diagnostics payload and dependency review | Loopback transport is opt-in, loopback-only and outbound-only; bounded in-memory queues and a built-in assignment redactor are present. Redaction is defense in depth, not comprehensive. Dependency/security review remains open |
| Dependency boundaries | Core/platform/Android/Studio dependency graph reviewed | Passed on the exact candidate; Studio optional-dependency boundary check green |
| Publication metadata | Generated POM/module metadata and version catalog match 2.0.0 | Passed; Hilt POM, BOM POM and catalog checks green |
| Local publication and consumer smoke | Publish core/BOM/plugin markers to Maven Local, then compile a separate consumer | Passed; independent Gradle project resolves the 2.0 BOM/core, applies `ekam.kotlin.library`, and compiles the canonical DSL |
| Remote publication and signing | Tagged GitHub Packages publication, sources/Javadoc and signing verification | Configured but intentionally not executed; no release tag or publication approval |
| Android consumer validation | Standalone Android sample builds against candidate source | Todo tests and APK build pass; independent Maven consumer is currently JVM-based |

## Current validation snapshot

- Last fully verified candidate remains `64d51d0826ac1ce250f17d679b5c232eb4f63985`; it predates subsequent changes.
- Full required CI: [run #49996328596](https://github.com/nagasubscribe-collab/Ekam/actions/runs/49996328596), completed successfully on that exact SHA.
- Run #49996328596 passed core/JVM, Android platform and integrations, Showcase, standalone Todo, architecture boundaries, and required CI summary on that older SHA.
- The Android job also passed publication metadata generation, local Maven publication of core/BOM/convention plugins, and the independent consumer compile.
- The later Robolectric 4.18.1 resolution attempt failed before tests could start. The dependency is now pinned to 4.17; Java 21 test JVMs receive narrowly scoped `--add-exports`/`--add-opens` flags for Robolectric's `jdk.internal.access` usage. Run #50104374583 exposed that runtime access issue; a new full run is required on the latest head.
- Run #50106134725 was superseded/cancelled by a newer PR commit after Android tests had advanced successfully; it is not a complete validation result. Run #50106580926 is the active candidate validation for the then-current head. Verify the latest run and SHA again after this matrix update.
- The release notes explicitly state the clean-break policy: no 1.0 compatibility shims, adapters, aliases, or migration guide.
- This is a validation checkpoint, not release approval. Later commits must receive their own full CI run before becoming the release candidate.

## Release rule

Do not merge the redesign, create a stable tag, or publish stable 2.0 until every required gate is complete, the full CI matrix is green on the exact release candidate SHA, the public API and binary surface have been reviewed, security/privacy review is complete, and the project owner explicitly approves the release.

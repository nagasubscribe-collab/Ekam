# Ekam 1.0 production acceptance matrix

This matrix separates implementation-readiness gates from owner-controlled release gates for the 1.0 redesign. A capability is complete only when the implementation exists on the candidate revision and deterministic tests plus consumer builds pass on that exact commit.

**Implementation status:** Merged into `main`.  
**Merge commit:** [`4e974ca61722dd9f82c5480f61c4e31a6c6313a4`](https://github.com/nagasubscribe-collab/Ekam/commit/4e974ca61722dd9f82c5480f61c4e31a6c6313a4).  
**Validated pre-merge candidate:** `8d234ada8a61c7e73dbc9b44ee8936da15502455`; all required CI and associated security, dependency, consumer, platform, and performance checks were successful on that exact head before merge. The merge commit is the current `main` HEAD.  
**Release status:** Unreleased. No stable tag or remote package publication has been created. This matrix now tracks remaining release/owner gates rather than PR merge readiness.

## Core runtime

| Capability | Acceptance evidence | Current assessment |
|---|---|---|
| Canonical `EkamStore<S, I, E>`; no public command generic; no-effect store needs no public marker | Compile tests for effect-enabled three-generic and effect-free two-generic factories; independent consumer | Implemented; two-generic `ekamStore<S, I>` returns `EkamStore<S, I, Nothing>` and is compile-tested. Checked-in ABI snapshot is enforced by `checkKotlinAbi`; latest CI passed. Independent JVM and Android consumers compile against local publications |
| Progressive typed `on<Intent>` DSL | Core DSL tests and external consumer store | Implemented; core/JVM job passed on the last verified candidate |
| Serialized synchronous transitions and one-reduce atomicity | Actor ordering, state atomicity, and second-reduce rejection tests | Implemented; a second `reduce` now fails before state/effect/task commit; regression test verifies actor continues |
| Typed asynchronous tasks and result dispatch | Result routing, retry, cancellation and task lifecycle tests | Implemented; core/JVM job passed |
| Concurrent, Latest, Drop and Sequential | Deterministic ordering and cancellation tests | Implemented; deterministic concurrency tests and the 2,000-intent, eight-producer soak passed in the latest CI run. Five-round sequential/concurrent and observer throughput distributions plus p50/p95/p99 batch latency are recorded in `docs/engineering/PERFORMANCE_BASELINE.md`. |
| Retry and cancellation isolation | Retry predicate, backoff, cancellation and result-dispatch tests | Implemented; broader fault-injection review remains open |
| Child-store composition and ownership | Attach/detach, competing parents, parent-close race, borrowed reattach and close/join tests | Hardened; deterministic parent-close/attach race repeated 12 times, competing attachment and reattachment-after-forwarder-stop tests pass |
| Persistence and close hooks | Restore ordering, persistence failure and deterministic shutdown tests | Implemented; lifecycle soak review remains open |
| Bounded effects and runtime events | Overflow tests, observable counters and documented single-consumer semantics | Implemented; overflow counters and contract documented |
| Observer callbacks | Bounded asynchronous delivery, exception isolation and overflow accounting | Implemented with a bounded ordered background queue; slow callbacks cannot block transitions, dropped notifications are counted and surfaced as `ObserverNotificationDroppedEvent`. Lifecycle registration callbacks remain synchronous and must be fast. CI verification passed on the latest complete validation run |
| Hilt runtime/observer/network wiring | Hilt component test proves singleton ports, observer multibindings, and network-interceptor contributions reach the platform HTTP chain | Implemented; Hilt injects the `EkamNetworkInterceptor` set into `EkamPlatform.Builder`; the component test verifies a contributed header reaches the local client. Android platform/integration job passed on the exact candidate SHA. |
| Inspector, time travel and strict mode | Optional tooling module, lifecycle registration, bounded history, live-state isolation and warning tests | Implemented in `:ekam-tooling`; Core has lifecycle observer hooks only. Full `TraceEntry`, state-summary and structural-diff allocation is skipped unless an observer opts in with `requiresTransitionTrace`; the default Hilt performance observer consumes lightweight committed-transition metrics. `TimeTravelController` tracks unique store instances and scrubbing changes only the tooling projection; live `EkamStore.state` is never rewound. Core/tooling tests and architecture boundaries passed on the exact candidate SHA. |
| Platform-neutral core | Dependency graph, `Ekam.configure` builder, `EkamPlatform.toEkamRuntime`, and architecture boundary checks | Implemented; platform conversion includes default platform observers and optional tooling observers without a core-to-tooling dependency. Architecture-boundary job passed |
| Handler matching and overload semantics | Exact/supertype matching, ambiguity, duplicate registration and unhandled intent tests | Exact matches take precedence; assignable fallback is deterministic and ambiguous matches fail with a diagnostic instead of silently choosing an arbitrary handler. Regression tests added and Core/JVM CI passed on the exact candidate SHA. |
| `send()` acknowledgement semantics | API docs and tests agree with ratified contract | Ratified in ADR-014: `send()` waits for the synchronous transition commit and never waits for effects/tasks; `dispatch()` reports queue acceptance only |

## Consumer migration

| Area | Acceptance evidence | Current assessment |
|---|---|---|
| Android ViewModel and SavedState integration | Android module tests against canonical store | Migrated; Android platform/integration job passed |
| Showcase stores and child composition | Showcase builds/tests against canonical store | Migrated; Showcase feature/app job passed |
| Todo sample and repository boundary | Standalone sample unit tests and APK build | Migrated; standalone sample tests and APK build passed |
| Lab and RoastOps | Direct 1.0 DSL with no feature-local legacy reducer/handler adapters | Directly migrated; source audit found no feature-local legacy adapters |
| Legacy authoring implementation | No old command/reducer/handler authoring surface in consumer API | Legacy implementation types are internal; public store API has three type parameters. ABI dump review remains open |
| Source layout | Canonical implementation in `EkamStore.kt`; superseded command/reducer/store implementation absent from production core and retained only as test fixtures | Implemented; `verification/verify-core-boundary.sh` enforces no legacy declarations or tooling imports in `:ekam-core` production sources |

## Documentation and AI readiness

| Area | Acceptance evidence | Current assessment |
|---|---|---|
| README and quick start | 1.0-first snippets and canonical DSL | README and canonical 1.0 guide describe the merged API and unreleased status; the legacy Getting Started URL redirects to the canonical guide. Quick-start, task/effect, persistence, child composition, and tooling examples compile in `verification/docs-snippets` |
| Beginner concepts and tutorials | End-to-end learning path without stale 1.0 API examples | Core concepts and tutorials 01–07 describe the 1.0 path; representative executable API examples are compiled in CI. The learning path now starts with concepts, then the canonical guide and first feature. Platform-port claims were clarified as host-owned adapters; architecture and troubleshooting guides were added. A full external tutorial prose review remains a follow-up before release acceptance. |
| API reference | Generated or verified against compiled public declarations | `docs/api-reference.md` documents the source module surface (without implying publication) and links to checked-in Kotlin ABI snapshots |
| AI skill pack | Skills use canonical names and exact implemented contracts | 1.0 prompt catalog, LLM context packs, feature playbook, anti-patterns, repository agent guidance, and manual regression fixtures are present. Independent external-agent evaluation is a post-release quality follow-up, not a 1.0.0 PR gate |
| Architecture decisions | ADRs accurately describe implementation and accepted trade-offs | Reviewed against ADR-013 and ADR-014; implementation/API consistency review remains open |
| Release notes and versioning | 1.0 version metadata, publication coordinates and reviewed release notes | Unreleased 1.0.0 release notes added and aligned with the merged implementation; final product/release review remains open |

## CI and release engineering

| Gate | Evidence | Current assessment |
|---|---|---|
| Publication coverage | Every documented public artifact is represented in the BOM/catalog and release workflow | Core/platform/Android/Hilt/testing plus AI API, Flow Model and `:ekam-tooling` are included in the BOM/catalog and tagged publication workflow; desktop Studio is distributed as native packages |
| Full required CI matrix | All required jobs green on exact candidate SHA | All required CI and associated security, dependency, consumer, platform, architecture, and performance checks passed on the final pre-merge candidate `8d234ada8a61c7e73dbc9b44ee8936da15502455`. This is pre-release evidence; run the full release-candidate validation again on the exact tag target before publication. |
| API/binary compatibility | Kotlin API dump plus JVM/Android ABI review | Checked-in ABI snapshots exist for Core, Tooling, AI API, and Flow Model; CI `checkKotlinAbi` passed on the exact candidate SHA. |
| Concurrency and lifecycle stress | Repeated deterministic stress tests, no leaks/deadlocks and measured performance baselines | Deterministic lifecycle race and close/join tests plus the 2,000-transition, eight-producer concurrent actor soak passed. The five-round throughput harness reports median/min/max and p50/p95/p99 batch latency. The exact candidate's five-round distributions are recorded in `docs/engineering/PERFORMANCE_BASELINE.md`; no hardware-independent SLA threshold is claimed. |
| Security/privacy | Redaction, diagnostics payload and dependency review | Opt-in loopback-only, outbound-only transport with bounded queues and best-effort redaction; documentation states loopback is not authentication and prohibits remote exposure. No client authentication/TLS is provided. CodeQL, Dependabot, dependency review, Gradle dependency graph submission, dependency locks, and SHA-256 Gradle verification metadata are configured and passed/generated in the latest validation. Tooling transport is appropriate for trusted local development only. |
| Dependency boundaries | Core/platform/Android/Studio dependency graph reviewed | Passed on the exact candidate; Studio optional-dependency boundary check green. |
| Publication metadata | Generated POM/module metadata and version catalog match 1.0.0 | Passed on the exact candidate; Hilt, AI API, Flow Model and `:ekam-tooling` POM, BOM/catalog checks all green. |
| Local publication and consumer smoke | Publish core/BOM/plugin markers to Maven Local, then compile a separate consumer | JVM consumer resolves the 1.0 BOM, core, AI API, Flow Model and `:ekam-tooling` artifacts and compiles canonical contracts. Independent Android consumer resolves core/platform/Android AARs and compiles SavedStateHandle/Compose APIs; both passed in the latest complete validation run |
| Remote publication and signing | Tagged GitHub Packages publication, sources/Javadoc and signing verification | Configured but intentionally not executed; no release tag or publication approval |
| Static analysis | Detekt, immutable-state rule, Android Lint checks in CI | Detekt, built-in Android Lint, and custom Compose store-construction rule are enabled. The custom rule is embedded in the published `:ekam-android` AAR; Lint unit test, single-artifact AAR packaging, and independent Android consumer detection passed on the exact candidate SHA. |
| External release-candidate validation | Clean consumer resolves a non-stable candidate from the remote registry | Open; current independent Gradle consumer uses Maven Local, not a remotely published candidate. Its source now compile-checks the canonical DSL, async task routing, effect-free factory, `StatePersistence`, explicit child ownership, and optional `Ekam.configure { installTooling() }` extension |
| Old package cleanup | Inventory all old package versions, download counts and dependency references; remove only superseded artifacts | Open; package-version inventory/download counts and deletion have not been completed |
| Distribution target | First-release distribution target is explicit | GitHub Packages is the 1.0.0 distribution target. Maven Central support is explicitly out of scope for the 1.0.0 release |
| Android consumer validation | Standalone Android sample builds against candidate source | Independent Android consumer smoke project compiles against Maven Local core/platform/Android publications and exercises `SavedStateHandle.persist` plus Compose `collectState`; passed on the exact candidate SHA. |

## Post-merge status and remaining release gates

- The implementation is merged into `main` at [`4e974ca61722dd9f82c5480f61c4e31a6c6313a4`](https://github.com/nagasubscribe-collab/Ekam/commit/4e974ca61722dd9f82c5480f61c4e31a6c6313a4).
- The final pre-merge candidate was `8d234ada8a61c7e73dbc9b44ee8936da15502455`. All required checks were completed successfully on that exact SHA before merge, including CI summary, CodeQL, dependency locks/verification metadata, standalone Todo, Gradle dependency graph submission, Android/platform integrations, performance baseline, architecture boundaries, Showcase, Core/JVM, static analysis, and dependency vulnerability review.
- The merge did not create a release tag, publish Maven packages, or create a GitHub Release. GitHub Packages publication and release asset generation are tag-triggered and remain unexecuted.
- GitHub Packages is the intended 1.0.0 distribution target. Maven Central is out of scope for 1.0.0.
- Remaining owner/release gates include confirming GitHub Packages environment access and signing configuration, reviewing the final release notes, performing a clean external consumer validation against the intended release artifacts, and inventorying superseded prototype package versions/downloads before deciding whether any cleanup is appropriate. Do not delete old package versions automatically.
- Vendor-isolated Firebase, LaunchDarkly, and Sentry adapters remain post-release optional integrations, not part of the 1.0.0 release scope.
- This is post-merge engineering evidence, not release approval. Remote publication/signing and stable release remain intentionally unexecuted pending explicit project-owner approval.

## Release rule

The redesign is already merged. Do not create a stable tag or publish stable 1.0.0 until every remaining release gate is complete, the release candidate has passed the required checks, the public API and binary surface have been reviewed, security/privacy review is complete, and the project owner explicitly approves the release.

# Ekam 1.0 production acceptance matrix

This matrix separates PR engineering-readiness gates from owner-controlled release gates for the 1.0 redesign. A capability is complete only when the implementation exists on the candidate revision and deterministic tests plus consumer builds pass on that exact commit.

**Candidate branch:** `feat/ekam-2.0`  
**Latest review candidate:** `a708ff29d89f7c2de51ef743c84cdb39e261fd65`. Required CI run [#50340453502](https://github.com/nagasubscribe-collab/Ekam/actions/runs/50340453502), CodeQL [#50340453526](https://github.com/nagasubscribe-collab/Ekam/actions/runs/50340453526), dependency review [#50340453396](https://github.com/nagasubscribe-collab/Ekam/actions/runs/50340453396), and dependency graph submission [#50340453586](https://github.com/nagasubscribe-collab/Ekam/actions/runs/50340453586) were queued/pending at the time of this update. The last fully validated candidate remains `5f4bab7c15505126d749a78a0040094e4235f19e`; do not treat that earlier pass as validation of the current review fixes.  
**PR:** [#58](https://github.com/nagasubscribe-collab/Ekam/pull/58) (open and ready for review; not approved for merge or release)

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
| README and quick start | 1.0-first snippets and canonical DSL | README and getting-started guide rewritten for 1.0; quick-start, task/effect, persistence, child composition, and tooling examples compile in `verification/docs-snippets` |
| Beginner concepts and tutorials | End-to-end learning path without stale 1.0 API examples | Core concepts and tutorials 01–07 describe the 1.0 path; representative executable API examples are compiled in CI. Full external tutorial prose review is a documentation-maintenance follow-up |
| API reference | Generated or verified against compiled public declarations | `docs/api-reference.md` documents the public module surface and links to checked-in Kotlin ABI snapshots |
| AI skill pack | Skills use canonical names and exact implemented contracts | 1.0 prompt catalog, LLM context packs, feature playbook, anti-patterns, repository agent guidance, and manual regression fixtures are present. Independent external-agent evaluation is a post-release quality follow-up, not a 1.0.0 PR gate |
| Architecture decisions | ADRs accurately describe implementation and accepted trade-offs | Reviewed against ADR-013 and ADR-014; implementation/API consistency review remains open |
| Release notes and versioning | 1.0 version metadata, publication coordinates and reviewed release notes | Draft release notes added; final product/release review remains open |

## CI and release engineering

| Gate | Evidence | Current assessment |
|---|---|---|
| Publication coverage | Every documented public artifact is represented in the BOM/catalog and release workflow | Core/platform/Android/Hilt/testing plus AI API, Flow Model and `:ekam-tooling` are included in the BOM/catalog and tagged publication workflow; desktop Studio is distributed as native packages |
| Full required CI matrix | All required jobs green on exact candidate SHA | Full required CI passed on exact candidate `5f4bab7c15505126d749a78a0040094e4235f19e`: [run #50265766003](https://github.com/nagasubscribe-collab/Ekam/actions/runs/50265766003). All eight jobs succeeded, including dependency locks/verification metadata, Android Lint packaging and independent consumer validation, documentation snippet compilation, ABI checks, and the performance/soak tests. |
| API/binary compatibility | Kotlin API dump plus JVM/Android ABI review | Checked-in ABI snapshots exist for Core, Tooling, AI API, and Flow Model; CI `checkKotlinAbi` passed on the exact candidate SHA. |
| Concurrency and lifecycle stress | Repeated deterministic stress tests, no leaks/deadlocks and measured performance baselines | Deterministic lifecycle race and close/join tests plus the 2,000-transition, eight-producer concurrent actor soak passed. The five-round throughput harness reports median/min/max and p50/p95/p99 batch latency. The exact candidate's five-round distributions are recorded in `docs/engineering/PERFORMANCE_BASELINE.md`; no hardware-independent SLA threshold is claimed. |
| Security/privacy | Redaction, diagnostics payload and dependency review | Opt-in loopback-only, outbound-only transport with bounded queues and best-effort redaction; documentation states loopback is not authentication and prohibits remote exposure. No client authentication/TLS is provided. CodeQL, Dependabot, PR dependency review, Gradle dependency graph submission, dependency locks, and SHA-256 Gradle verification metadata are configured and passed/generated in the latest validation. Tooling transport is appropriate for trusted local development only. |
| Dependency boundaries | Core/platform/Android/Studio dependency graph reviewed | Passed on the exact candidate; Studio optional-dependency boundary check green. |
| Publication metadata | Generated POM/module metadata and version catalog match 1.0.0 | Passed on the exact candidate; Hilt, AI API, Flow Model and `:ekam-tooling` POM, BOM/catalog checks all green. |
| Local publication and consumer smoke | Publish core/BOM/plugin markers to Maven Local, then compile a separate consumer | JVM consumer resolves the 1.0 BOM, core, AI API, Flow Model and `:ekam-tooling` artifacts and compiles canonical contracts. Independent Android consumer resolves core/platform/Android AARs and compiles SavedStateHandle/Compose APIs; both passed in the latest complete validation run |
| Remote publication and signing | Tagged GitHub Packages publication, sources/Javadoc and signing verification | Configured but intentionally not executed; no release tag or publication approval |
| Static analysis | Detekt, immutable-state rule, Android Lint checks in CI | Detekt, built-in Android Lint, and custom Compose store-construction rule are enabled. The custom rule is embedded in the published `:ekam-android` AAR; Lint unit test, single-artifact AAR packaging, and independent Android consumer detection passed on the exact candidate SHA. |
| External release-candidate validation | Clean consumer resolves a non-stable candidate from the remote registry | Open; current independent Gradle consumer uses Maven Local, not a remotely published candidate. Its source now compile-checks the canonical DSL, async task routing, effect-free factory, `StatePersistence`, explicit child ownership, and optional `Ekam.configure { installTooling() }` extension |
| Old package cleanup | Inventory all old package versions, download counts and dependency references; remove only superseded artifacts | Open; package-version inventory/download counts and deletion have not been completed |
| Distribution target | First-release distribution target is explicit | GitHub Packages is the 1.0.0 distribution target. Maven Central support is explicitly out of scope for the 1.0.0 release |
| Android consumer validation | Standalone Android sample builds against candidate source | Independent Android consumer smoke project compiles against Maven Local core/platform/Android publications and exercises `SavedStateHandle.persist` plus Compose `collectState`; passed on the exact candidate SHA. |

## Current validation snapshot

- Latest full implementation validation: [run #50265766003](https://github.com/nagasubscribe-collab/Ekam/actions/runs/50265766003) passed on exact candidate `5f4bab7c15505126d749a78a0040094e4235f19e`.
- All eight CI jobs passed: core/JVM (including AI API, Flow Model, `:ekam-tooling`, `:ekam-lint`, Studio and docs snippets), Android platform/Hilt, Showcase, standalone Todo, architecture boundaries, runtime performance/soak, dependency locks/verification metadata, and required CI summary.
- The Android job passed publication POM generation for Hilt and all three optional libraries, local Maven publication, and an independent JVM consumer compile against the 1.0 BOM/core/AI/Flow/Tooling artifacts.
- Robolectric is pinned to 4.17. Test JVMs receive narrowly scoped Java 21 module-access flags. The GCS-hosted Maven Central mirror is tried before Maven Central, which remains the Gradle fallback; Robolectric's runtime artifact fetch uses the mirror to avoid observed Central HTTP 429 throttling.
- The acceptance/security documentation and generated dependency metadata were validated by the exact-head full CI run #50265766003.
- The release notes explicitly state the clean-break policy: no compatibility shims, adapters, aliases, or migration guide from the superseded prototype.
- Recent API hardening adds the effect-free two-generic factory, single-reduce enforcement, persistence callback cancellation isolation, asynchronous bounded observer delivery, the `StatePersistence<S>` port, drain-before-close ordering, and the `Ekam.configure { installTooling() }` extension boundary. All are covered by the exact-head Core/JVM, Android, consumer, and architecture checks.
- The first-release package version is 1.0.0. GitHub Packages is the only planned distribution target for this release; Maven Central is out of scope. Existing GitHub Packages 1.0.0 artifacts are superseded prototypes; deletion remains blocked on package-version/download-count inventory. The optional tooling implementation is published as `:ekam-tooling`, not a separate Inspector Runtime module.
- The pre-review engineering CI gates are complete on the exact candidate SHA. Remaining items are intentionally release/owner gates, not PR-readiness blockers: remote GitHub Packages publication/signing, final release-note/product approval, external registry consumer validation, old prototype package inventory before any cleanup (no deletion is proposed), and external LLM evaluation. Firebase/LaunchDarkly/Sentry adapters are post-release optional integrations. Maven Central is out of scope for 1.0.0.
- Vendor-isolated Firebase, LaunchDarkly and Sentry adapters are explicitly post-release optional integrations; they are not part of the Ekam 1.0.0 core release scope.
- This is validation evidence, not release approval. Remote publication/signing and stable release remain intentionally unexecuted pending explicit project-owner approval.

## Release rule

Do not merge the redesign, create a stable tag, or publish stable 1.0.0 until every required gate is complete, the full CI matrix is green on the exact release candidate SHA, the public API and binary surface have been reviewed, security/privacy review is complete, and the project owner explicitly approves the release.

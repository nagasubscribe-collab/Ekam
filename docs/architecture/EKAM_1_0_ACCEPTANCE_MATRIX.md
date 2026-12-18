# Ekam 1.0 production acceptance matrix

This matrix is the release gate for the 1.0 redesign. A capability is complete only when the implementation exists on the candidate revision and deterministic tests plus consumer builds pass on that exact commit.

**Candidate branch:** `feat/ekam-2.0`  
**Current candidate:** validation is pending on the latest PR head; the last full green run is historical evidence only.  
**PR:** [#58](https://github.com/nagasubscribe-collab/Ekam/pull/58) (draft; not approved for merge or release)

## Core runtime

| Capability | Acceptance evidence | Current assessment |
|---|---|---|
| Canonical `EkamStore<S, I, E>`; no public command generic; no-effect store needs no public marker | Compile tests for effect-enabled three-generic and effect-free two-generic factories; independent consumer | Implemented; two-generic `ekamStore<S, I>` returns `EkamStore<S, I, Nothing>` and is compile-tested. Local Maven consumer passes on prior verified head. Automated ABI baseline remains open |
| Progressive typed `on<Intent>` DSL | Core DSL tests and external consumer store | Implemented; core/JVM job passed on the last verified candidate |
| Serialized synchronous transitions and one-reduce atomicity | Actor ordering, state atomicity, and second-reduce rejection tests | Implemented; a second `reduce` now fails before state/effect/task commit; regression test verifies actor continues |
| Typed asynchronous tasks and result dispatch | Result routing, retry, cancellation and task lifecycle tests | Implemented; core/JVM job passed |
| Concurrent, Latest, Drop and Sequential | Deterministic ordering and cancellation tests | Implemented; deterministic concurrency tests exist and a 2,000-intent, eight-producer soak test is added but not yet run. The sequential/concurrent harness now compares no observers, lightweight committed-transition observers, and opt-in full-trace observers; measured distributions remain open |
| Retry and cancellation isolation | Retry predicate, backoff, cancellation and result-dispatch tests | Implemented; broader fault-injection review remains open |
| Child-store composition and ownership | Attach/detach, competing parents, parent-close race, borrowed reattach and close/join tests | Hardened; deterministic parent-close/attach race repeated 12 times, competing attachment and reattachment-after-forwarder-stop tests pass |
| Persistence and close hooks | Restore ordering, persistence failure and deterministic shutdown tests | Implemented; lifecycle soak review remains open |
| Bounded effects and runtime events | Overflow tests, observable counters and documented single-consumer semantics | Implemented; overflow counters and contract documented |
| Observer callbacks | Bounded asynchronous delivery, exception isolation and overflow accounting | Implemented with a bounded ordered background queue; slow callbacks cannot block transitions, dropped notifications are counted and surfaced as `ObserverNotificationDroppedEvent`. Lifecycle registration callbacks remain synchronous and must be fast. CI verification pending |
| Hilt runtime/observer/network wiring | Hilt component test proves singleton ports, observer multibindings, and network-interceptor contributions reach the platform HTTP chain | Implemented; Hilt now injects the `EkamNetworkInterceptor` set into `EkamPlatform.Builder`, chaining contributions after the built-in session interceptor. A component test asserts a contributed header reaches the local client; current-head test execution remains pending |
| Inspector, time travel and strict mode | Optional tooling module, lifecycle registration, bounded history, live-state isolation and warning tests | Implemented in `:ekam-tooling`; Core has lifecycle observer hooks only. Full `TraceEntry`, state-summary and structural-diff allocation is skipped unless an observer opts in with `requiresTransitionTrace`; the default Hilt performance observer consumes lightweight committed-transition metrics. `TimeTravelController` tracks unique store instances and scrubbing changes only the tooling projection; live `EkamStore.state` is never rewound. CI verification pending |
| Platform-neutral core | Dependency graph, `Ekam.configure` builder, `EkamPlatform.toEkamRuntime`, and architecture boundary checks | Implemented; platform conversion includes default platform observers and optional tooling observers without a core-to-tooling dependency. Architecture-boundary job passed |
| Handler matching and overload semantics | Exact/supertype matching, ambiguity, duplicate registration and unhandled intent tests | Exact matches take precedence; assignable fallback is deterministic and ambiguous matches fail with a diagnostic instead of silently choosing an arbitrary handler. Regression tests added; CI verification pending |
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
| README and quick start | 1.0-first snippets and canonical DSL | README and getting-started guide rewritten for 1.0; compile-check every documented snippet remains open |
| Beginner concepts and tutorials | End-to-end learning path without stale 1.0 API examples | Core concepts and tutorials 01–07 describe the 1.0 path; complete snippet compile audit remains open |
| API reference | Generated or verified against compiled public declarations | Pending; source-level public API reviewed, no generated API reference/baseline checked in |
| AI skill pack | Skills use canonical names and exact implemented contracts | 1.0 prompt catalog, LLM context packs, feature playbook, anti-patterns, repository agent guidance, and manual regression fixtures are present. Independent external-agent evaluation is a post-release quality follow-up, not a 1.0.0 PR gate |
| Architecture decisions | ADRs accurately describe implementation and accepted trade-offs | Reviewed against ADR-013 and ADR-014; implementation/API consistency review remains open |
| Release notes and versioning | 1.0 version metadata, publication coordinates and reviewed release notes | Draft release notes added; final product/release review remains open |

## CI and release engineering

| Gate | Evidence | Current assessment |
|---|---|---|
| Publication coverage | Every documented public artifact is represented in the BOM/catalog and release workflow | Core/platform/Android/Hilt/testing plus AI API, Flow Model and `:ekam-tooling` are included in the BOM/catalog and tagged publication workflow; desktop Studio is distributed as native packages |
| Full required CI matrix | All required jobs green on exact candidate SHA | Full required CI passed on `fb01efe`: [run #50108544340](https://github.com/nagasubscribe-collab/Ekam/actions/runs/50108544340). All six required jobs succeeded; documentation-only security/acceptance updates after that run require a final full run on the updated PR head |
| API/binary compatibility | Kotlin API dump plus JVM/Android ABI review | Generated ABI dump is available as a CI artifact and public API compile tests pass; checked-in baseline and automated compatibility enforcement remain open |
| Concurrency and lifecycle stress | Repeated deterministic stress tests, no leaks/deadlocks and measured performance baselines | Deterministic lifecycle race and close/join tests exist; a concurrent actor soak test and repeatable sequential/concurrent throughput harness comparing lightweight versus full-trace observer overhead are added but not yet run on the candidate. Measured reference distributions and thresholds remain open |
| Security/privacy | Redaction, diagnostics payload and dependency review | Opt-in loopback-only, outbound-only transport with bounded queues and best-effort redaction; documentation states loopback is not authentication and prohibits remote exposure. No client authentication/TLS is provided. CodeQL analysis, Dependabot, PR dependency review, and Gradle dependency-graph submission for trusted PRs and main are configured; current-head validation, repository Dependency Graph/Dependabot settings, and a full transitive dependency review remain open. Tooling transport is appropriate for trusted local development only |
| Dependency boundaries | Core/platform/Android/Studio dependency graph reviewed | Passed on the exact candidate; Studio optional-dependency boundary check green |
| Publication metadata | Generated POM/module metadata and version catalog match 1.0.0 | Passed on the last full CI run; Hilt, AI API, Flow Model and `:ekam-tooling` POM, BOM/catalog checks all green |
| Local publication and consumer smoke | Publish core/BOM/plugin markers to Maven Local, then compile a separate consumer | JVM consumer project resolves the 1.0 BOM, core, AI API, Flow Model and `:ekam-tooling` artifacts, applies `ekam.kotlin.library`, and compiles canonical DSL/task/persistence/child/tooling contracts. An independent Android consumer project is also added to resolve core/platform/Android AARs and compile SavedStateHandle/Compose APIs; neither latest consumer build has yet been validated on the current head |
| Remote publication and signing | Tagged GitHub Packages publication, sources/Javadoc and signing verification | Configured but intentionally not executed; no release tag or publication approval |
| Static analysis | Detekt, immutable-state rule, Android Lint checks in CI | Detekt and built-in Android Lint enforcement are configured for the Android platform, runtime, integration, feature, and app modules. A custom rule now rejects Ekam store construction inside `@Composable` functions, is wired through Android convention plugins, and is embedded in the published `:ekam-android` AAR; its Lint unit test and independent consumer Lint run are added but current-head CI verification is pending |
| External release-candidate validation | Clean consumer resolves a non-stable candidate from the remote registry | Open; current independent Gradle consumer uses Maven Local, not a remotely published candidate. Its source now compile-checks the canonical DSL, async task routing, effect-free factory, `StatePersistence`, explicit child ownership, and optional `Ekam.configure { installTooling() }` extension |
| Old package cleanup | Inventory all old package versions, download counts and dependency references; remove only superseded artifacts | Open; package-version inventory/download counts and deletion have not been completed |
| Distribution target | First-release distribution target is explicit | GitHub Packages is the 1.0.0 distribution target. Maven Central support is explicitly out of scope for the 1.0.0 release |
| Android consumer validation | Standalone Android sample builds against candidate source | Independent Android consumer smoke project now compiles against Maven Local publications of core/platform/Android and exercises `SavedStateHandle.persist` plus Compose `collectState`; CI and release workflow wiring are added, but this check has not yet run on the current candidate |

## Current validation snapshot

- Last full implementation validation: [run #50108544340](https://github.com/nagasubscribe-collab/Ekam/actions/runs/50108544340) passed on `fb01efe8a7bbd4aa2dd3ed3dbee8ef3acd870c75`.
- All six required jobs passed: core/JVM (including AI API, Flow Model, `:ekam-tooling`, `:ekam-lint`, and Studio tests), Android platform/Hilt, Showcase, standalone Todo, architecture boundaries, and required CI summary.
- The Android job passed publication POM generation for Hilt and all three optional libraries, local Maven publication, and an independent JVM consumer compile against the 1.0 BOM/core/AI/Flow/Tooling artifacts.
- Robolectric is pinned to 4.17. Test JVMs receive narrowly scoped Java 21 module-access flags. The GCS-hosted Maven Central mirror is tried before Maven Central, which remains the Gradle fallback; Robolectric's runtime artifact fetch uses the mirror to avoid observed Central HTTP 429 throttling.
- The acceptance/security documentation has since been clarified; a final full CI run on the updated PR head is required before review.
- The release notes explicitly state the clean-break policy: no compatibility shims, adapters, aliases, or migration guide from the superseded prototype.
- Recent API hardening adds the effect-free two-generic factory, single-reduce enforcement, persistence callback cancellation isolation, asynchronous bounded observer delivery, the `StatePersistence<S>` port, drain-before-close ordering, and the `Ekam.configure { installTooling() }` extension boundary. These changes require the current CI run to finish on the exact head.
- The first-release package version is 1.0.0. GitHub Packages is the only planned distribution target for this release; Maven Central is out of scope. Existing GitHub Packages 1.0.0 artifacts are superseded prototypes; deletion remains blocked on package-version/download-count inventory. The optional tooling implementation is published as `:ekam-tooling`, not a separate Inspector Runtime module.
- Checked-in ABI baselines, documentation snippet compilation, resolved dependency/security audit, measured performance distributions, and current-head execution of the new soak/Lint/consumer checks remain pre-release blockers. External LLM evaluation is a post-release quality follow-up. Detekt, built-in Android Lint, and the custom Compose store-construction rule are implemented but need current-head CI validation.
- Vendor-isolated Firebase, LaunchDarkly and Sentry adapters are explicitly post-release optional integrations; they are not part of the Ekam 1.0.0 core release scope.
- This is validation evidence, not release approval. Remote publication/signing and stable release remain intentionally unexecuted pending explicit project-owner approval.

## Release rule

Do not merge the redesign, create a stable tag, or publish stable 1.0.0 until every required gate is complete, the full CI matrix is green on the exact release candidate SHA, the public API and binary surface have been reviewed, security/privacy review is complete, and the project owner explicitly approves the release.

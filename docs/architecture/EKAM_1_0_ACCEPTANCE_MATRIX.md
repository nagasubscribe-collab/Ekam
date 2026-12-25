# Ekam 1.0 production acceptance matrix

This matrix separates implementation-readiness gates from owner-controlled release gates for Ekam 1.0 (Unified 6-Verb MVI DSL). A capability is complete only when the implementation exists on the candidate revision and deterministic tests plus consumer builds pass on that exact commit.

**Architecture status:** Unified 6-Verb MVI DSL (`@EkamDsl`, `createStore` / `createStateStore`, `on`, `onStart`, `observe`, `update`, `task`, `emitEvent`, Standalone Store + Thin ViewModel) implemented in-place for Ekam 1.0 (ADR-013, ADR-014).
**Release status:** Unreleased. No stable tag or remote package publication has been created. Stable publication remains a separate owner-approved release decision.

## Core runtime

| Capability | Acceptance evidence | Current assessment |
|---|---|---|
| Canonical `EkamStore<S, A, E>` and event-free `StateStore<S, A>` (`createStore` / `createStateStore`); no public command generic, no marker interfaces | Compile & unit tests for 3-generic `createStore` and 2-generic `createStateStore` (`EkamStore<S, A, Nothing>`), ABI snapshot check, independent consumers | Implemented; `checkKotlinAbi` enforced on `:ekam-core`, `:ekam-tooling`, `:ekam-ai-api`, `:ekam-flow-model`. |
| Unified 6-verb `@EkamDsl` (`on`, `onStart`, `observe`, `update`, `task`, `emitEvent`) | Core DSL, compile-fence, and conformance tests | Implemented; `@EkamDsl` prevents calling `task`/`emitEvent` implicitly inside `update { ... }`. |
| Exact concrete-class handler matching & build-time validation | Abstract/interface rejection, duplicate `on<T>` rejection (with store name), and `failOnUnhandledAction` tests | Implemented; abstract/interface and duplicate registrations fail fast at build time naming the store. |
| Single-writer FIFO actor & actor-routed `TaskScope` | Synchronous transition serialization, `TaskScope.update`/`emitEvent` actor routing, and ghost-write cancellation tests | Implemented; `TaskScope.update`, `TaskScope.emitEvent`, and `onError` verify `taskJob.isActive` under `stateLock` before commit. |
| `TaskMode` (`Latest`, `Drop`, `Sequential`, `Concurrent`) + `debounce` | Deterministic ordering, cancellation, `Drop` admission-lock recovery, `Sequential` lane teardown synchronization, virtual-time debounce, and concurrent soak tests | Implemented; `Latest`/`Drop` release admission inside `stateLock` after liveness check; `Sequential` synchronizes lane creation/teardown/send under `sequentialLock`. |
| `TaskRetryPolicy`, `ObserveRetryPolicy`, and `CancellationException` propagation | Retry predicate, backoff, cancellation isolation, and `observe` backpressure `onError` delivery tests | Implemented; `CancellationException` always propagates and is never retried or routed to `onError`; `observe` `onError` uses suspending `queue.send`. |
| Continuous streams (`observe`) & native child-store composition (`observe` + `onClose`) | `AlwaysActive`, `WhileSubscribed`, owned (`onClose = { child.close() }`) vs borrowed child tests | Implemented per ADR-013 without a separate connection API. |
| Platform-neutral `StatePersistence<S>` / `StateSaver<S>` and deterministic shutdown | Restore barrier, conflated IO writes, persistence failure isolation, and `close()`/`closeAndJoin()` drain tests | Implemented; restore runs synchronously before `onStart`; persistence and observer queues drain before `onStoreClosed`/`onClose`. |
| Stream separation (`events` vs `diagnostics`) & bounded `StoreObserver` | Overflow counters (`droppedEventCount`, `droppedDiagnosticCount`, `droppedObserverNotificationCount`), exception isolation, and synchronous lifecycle callback tests | Implemented; `events` (UI cues) and `diagnostics` (`StoreEvent`) are distinct bounded single-consumer streams. |
| Hilt runtime/observer/network wiring (`:ekam-hilt`) | Hilt component tests for singleton `EkamPlatform`, `EkamRuntime`, `Set<StoreObserver>`, and `Set<EkamNetworkInterceptor>` | Implemented; documented around Standalone Store (`@Inject`) + Thin `@HiltViewModel`. |
| Opt-in Inspector, time travel, and strict mode (`:ekam-tooling`) | Optional tooling module, lifecycle observer hooks, bounded history, live-state isolation, and strict-mode warning tests | Implemented in `:ekam-tooling`; `:ekam-core` has zero tooling dependency. |
| Platform-neutral `:ekam-core` boundary | `verification/verify-core-boundary.sh` and Gradle dependency graph | Enforced in CI. |
| Action acknowledgement (`dispatch` vs `send`) | Unit tests and ADR-014 specification | Ratified: `dispatch()` returns `Boolean` for queue acceptance; `send()` suspends until synchronous handler commit. |

## Consumer migration

| Area | Acceptance evidence | Current assessment |
|---|---|---|
| Android helpers (`:ekam-android`) | `CollectEvents`, `collectState()`, `SavedStateHandle.persist(...)`, unit tests | Migrated; `EkamViewModel` removed in favor of Standalone Store + Thin ViewModel. |
| Showcase features (`:app`, `:feature:roastops`, `:feature:lab`, `:feature:inspector`, `:feature:adrs`) | Full Showcase build and tests | Migrated directly to the 6-verb DSL. |
| Standalone Todo sample (`samples/todo-app`) | Standalone unit tests + `assembleDebug` | Migrated to `TodoStore` + thin `TodoViewModel` + `CollectEvents`. |
| Standalone Weather sample (`samples/weather-app`) | Standalone store/policy/parser tests + `assembleDebug` | Migrated to `WeatherStore` + thin `WeatherViewModel` + `CollectEvents`. |
| Verification suites (`verification/docs-snippets`, `consumer-smoke`, `android-consumer-smoke`, `performance`) | Compilation and benchmark checks in CI | Migrated to the canonical 6-verb DSL. |

## Documentation and AI readiness

| Area | Acceptance evidence | Current assessment |
|---|---|---|
| README, Quick Start, Core Concepts, API Reference | 6-verb DSL snippets, compiled in `verification/docs-snippets` | Updated to the Unified 6-Verb MVI DSL and Standalone Store + Thin ViewModel. |
| Tutorials 01–07, Hilt guide, Production Structure, Architecture, Troubleshooting, FAQ | Consistent 6-verb terminology, no stale `ekamStore`/`EkamState`/`SimpleEkamStore`/`EkamViewModel` examples | Updated across `docs/`. |
| ADRs (`ADR-013`, `ADR-014`, `EkamAdrCatalog`) | Authoritative architecture records aligned with checked-out source | Updated to reflect native child composition and the Unified 6-Verb DSL. |
| AI skill pack (`AGENTS.md`, `CLAUDE.md`, `.agents/skills/*`, `:ekam-ai-api`, `docs/llms*.txt`) | Version-matched prompt catalog (rev 3) and repository agent guidance | Updated and unit-tested. |

## CI and release engineering

| Gate | Evidence | Current assessment |
|---|---|---|
| Full required CI matrix | All required jobs green on exact PR/branch head SHA | Verified on every PR head SHA before merge. |
| API/binary compatibility | Checked-in `.api` snapshots verified via `checkKotlinAbi` | Enforced in CI for Core, Tooling, AI API, and Flow Model. |
| Static analysis | Detekt + Android Lint + `EkamStoreCreatedInComposable` (`createStore`/`createStateStore`) | Enforced in CI and embedded in `:ekam-android` via `lintPublish`. |
| Publication & signing | Tagged GitHub Packages workflow (`:ekam-bom`, `:ekam-catalog`, artifacts) | Configured; intentionally unexecuted until explicit owner release approval. |
| Distribution target | GitHub Packages for 1.0.0 (Maven Central out of scope for 1.0.0) | Confirmed. |

## Release rule

Do not create a stable tag or publish stable 1.0.0 packages until every remaining release gate is complete, the release candidate passes the full CI matrix on the exact tag target, and the project owner explicitly approves the release.

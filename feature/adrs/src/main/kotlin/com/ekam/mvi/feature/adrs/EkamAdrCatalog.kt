package com.ekam.mvi.feature.adrs

/**
 * Structured representation of an Ekam Architecture Decision Record (ADR).
 *
 * @property id Sequential ADR identifier (e.g., `"ADR-001"`).
 * @property title Concise title summarizing the architectural decision.
 * @property status Decision lifecycle state (e.g., `"Accepted"`).
 * @property chosen Summary of the adopted design.
 * @property context Problem statement and architectural forces driving the decision.
 * @property pros Key advantages of the chosen approach.
 * @property cons Known trade-offs and constraints.
 * @property alternativesRejected Summary of evaluated alternatives and why they were not chosen.
 * @property contractSnippet Illustrative Kotlin code snippet showing the public API contract.
 */
data class AdrDocument(
  val id: String,
  val title: String,
  val status: String,
  val chosen: String,
  val context: String,
  val pros: List<String>,
  val cons: List<String>,
  val alternativesRejected: String,
  val contractSnippet: String,
)

/**
 * Single comparison row in the Top-5 Kotlin MVI Framework benchmark matrix rendered by [AdrHubFeatureRoot].
 *
 * @property capability Architectural capability being compared.
 * @property orbit Support summary for Orbit MVI.
 * @property mavericks Support summary for Mavericks (MvRx).
 * @property mviKotlin Support summary for MVIKotlin.
 * @property mobius Support summary for Spotify Mobius.
 * @property flowMvi Support summary for FlowMVI.
 * @property ekam Historical support summary for the Ekam MVI 1.0 baseline.
 */
data class FrameworkBenchmarkRow(
  val capability: String,
  val orbit: String,
  val mavericks: String,
  val mviKotlin: String,
  val mobius: String,
  val flowMvi: String,
  val ekam: String,
)

/**
 * Static in-app catalog containing Ekam's 14 Architecture Decision Records (`ADR-001` through
 * `ADR-014`), the historical MVI benchmark matrix, and the copyable `AGENTS.md` playbook summary.
 */
object EkamAdrCatalog {
  /** Ordered list of all accepted Ekam Architecture Decision Records. */
  val adrs: List<AdrDocument> = listOf(
    AdrDocument(
      id = "ADR-001",
      title = "Pure Reducer + Effect Handler (Elm/Mobius)",
      status = "Superseded by ADR-014",
      chosen = "Pure synchronous Reducer<S, I, C, E> + isolated EffectHandler<C, I> + read-only StoreObserver hooks",
      context = "Side-effect models differ sharply between Orbit's suspending ViewModel DSL, Redux middleware pipelines, Molecule Compose runtime flows, and Elm/Mobius pure reducers.",
      pros = listOf(
        "100% pure unit testing of state transitions with zero coroutines or mocks",
        "Deterministic state transitions guarantee safe Time-Travel scrubbing without re-firing side effects",
        "Read-only StoreObservers cleanly attach Analytics, Crash Breadcrumbs, and Perf Tracing",
      ),
      cons = listOf(
        "Extra sealed Command types on complex screens (mitigated by SimpleEkamStore DSL in ADR-008)",
        "Multi-step sagas chain via result intents",
      ),
      alternativesRejected = "Orbit DSL (mixes IO & state mutation, harder time-travel); Heavy Middleware (action ping-pong); Molecule (ties domain layer to Compose compiler).",
      contractSnippet = """fun interface Reducer<S, I, C, E> {
  fun reduce(state: S, intent: I): Transition<S, C, E>
}""",
    ),
    AdrDocument(
      id = "ADR-002",
      title = "One-Shot UI Events via Buffered Channel",
      status = "Accepted",
      chosen = "Channel(Channel.BUFFERED) collected via repeatOnLifecycle(STARTED) on Dispatchers.Main.immediate; dialogs/banners remain in State",
      context = "Navigation, snackbars, and haptics must fire at-most-once without replaying on rotation or leaking while backgrounded.",
      pros = listOf(
        "Zero event loss across brief rotation/background transitions",
        "No boilerplate Ack intents for ephemeral navigation or toasts",
        "Clear rule: persistent visible prompts (dialogs, offline/update banners) live in State",
      ),
      cons = listOf(
        "Single active collector semantics",
        "In-memory uncollected events do not survive abrupt OS process death",
      ),
      alternativesRejected = "Replayable SharedFlow (sticky duplicate-navigation bugs); Pure State-only events for every toast (heavy Ack ceremony).",
      contractSnippet = """store.CollectEffects { effect ->
  when (effect) {
    is Effect.ShowSnackbar -> snackbar.showSnackbar(effect.msg)
  }
}""",
    ),
    AdrDocument(
      id = "ADR-003",
      title = "Declarative Per-Key Concurrency Policies",
      status = "Superseded by ADR-014",
      chosen = "First-class ConcurrencyPolicy (Latest, Sequential, Drop, Concurrent) + concurrencyKey on EkamCommand",
      context = "Search typing, double-tapping checkout, and rapid +/- cart clicks cause subtle race conditions when left to manual Job? variables.",
      pros = listOf(
        "Eliminates duplicate payments via Drop and stale search results via Latest declaratively",
        "Sequential FIFO queue guarantees ordered mutations without dropping user taps",
        "Every Cancelled/Dropped decision is visible in the live Inspector",
      ),
      cons = listOf(
        "Latest commands must support cooperative coroutine cancellation",
        "Drop silently discards taps unless UI displays a busy state",
      ),
      alternativesRejected = "Manual Job? fields & AtomicBoolean locks scattered across ViewModels.",
      contractSnippet = """data class SubmitOrder(...) : EkamCommand {
  override val concurrencyPolicy = ConcurrencyPolicy.Drop
  override val concurrencyKey = "checkout_submit"
}""",
    ),
    AdrDocument(
      id = "ADR-004",
      title = "Process-Death Persistence via StateSaver",
      status = "Superseded by ADR-014",
      chosen = "Explicit R8-safe StateSaver<S> mapping compact drafts to Android SavedStateHandle",
      context = "Android OS kills background processes aggressively; losing search drafts or checkout state breaks trust, yet storing large lists causes TransactionTooLargeException.",
      pros = listOf(
        "Forces intentional selection of durable vs transient UI flags (isLoading resets to false)",
        "Zero reflection or KSP codegen; safe under full R8 minification",
      ),
      cons = listOf(
        "Small mapping object per screen; must stay well under Android's 1MB Binder limit",
      ),
      alternativesRejected = "Full-state Parcelable (risks TransactionTooLargeException); KSP @PersistState reflection.",
      contractSnippet = """object DraftSaver : StateSaver<DraftState> {
  override fun save(state: DraftState) = mapOf("title" to state.title)
  override fun restore(saved: Map<String, Any?>, fallback: DraftState) = ...
}""",
    ),
    AdrDocument(
      id = "ADR-005",
      title = "Time-Travel Debugger & AI-Ready Trace JSON",
      status = "Superseded by ADR-014 and tooling architecture",
      chosen = "Bounded ring-buffer TimeTravelObserver (100 entries) with side-effect-paused scrubbing and JSON export",
      context = "Developers and QA need instant visibility into why a screen reached a broken state without configuring a custom IDE plugin.",
      pros = listOf(
        "Scrubbing pauses side effects safely while previewing historical states live on device",
        "One-tap JSON export packages diffs, command outcomes, and breadcrumbs for pasting into an LLM",
      ),
      cons = listOf(
        "Bounded RAM footprint in debug builds (capped by ring buffer & immutable structural sharing)",
      ),
      alternativesRejected = "External IntelliJ-only plugin (setup friction); unstructured Logcat dumps.",
      contractSnippet = """val json = store.timeTravelObserver?.exportTraceJson(limit = 25)
store.timeTravelTo(traceIndex = 4)
store.resumeLive()""",
    ),
    AdrDocument(
      id = "ADR-006",
      title = "Composable Child Stores & StoreTestHarness",
      status = "Superseded by ADR-013",
      chosen = "Explicit connectChild(child, mapState, mapEffect) bindings + virtual-time store.test { } DSL",
      context = "Complex screens devolve into God ViewModels without modular child state machines (e.g., FilterChildStore, AppUpdateChildStore, OnDeviceAiChildStore).",
      pros = listOf(
        "Child stores remain independently testable and drop-in reusable across screens",
        "Virtual-time StoreTestHarness proves Latest/Drop/RetryPolicy deterministically in milliseconds",
      ),
      cons = listOf(
        "Requires explicit state projection mapping at parent boundary",
      ),
      alternativesRejected = "Single monolithic screen ViewModel; global shared mutable singletons.",
      contractSnippet = """parent.connectChild(
  child = appUpdateChildStore,
  mapStateToParentIntent = { Intent.UpdateBannerChanged(it) },
)""",
    ),
    AdrDocument(
      id = "ADR-007",
      title = "15 Pluggable Platform Service Ports (EkamPlatform)",
      status = "Accepted",
      chosen = "Vendor-neutral interfaces + working defaults for Analytics, HttpClient, Crash, Perf, Logger, Updates, Review, On-Device AI (ML Kit Gemini Nano + Local NLP Hybrid), Flags, A/B Experiments, Connectivity, DataStore KV, Navigator, Auth Session, and WorkManager Sync",
      context = "Real Android apps need essential infrastructure without locking every feature screen into Firebase, LaunchDarkly, Sentry, Retrofit, or Play Core.",
      pros = listOf(
        "Swap any vendor in one line inside EkamPlatform.build { } without editing features",
        "First-class A/B Experiments auto-fire deduplicated exposure events into EkamAnalytics",
        "Hybrid On-Device AI runs real Gemini Nano (AICore API 26+) with transparent local NLP fallback on emulators",
      ),
      cons = listOf(
        "Thin ports intentionally omit niche vendor-only APIs (adopters can extend adapters)",
        "Coil image loading and runtime permissions remain unwrapped to prevent leaky Compose abstractions",
      ),
      alternativesRejected = "Hard SDK lock-in; mandatory Hilt plugin ceremony; bare state machine with no platform kit.",
      contractSnippet = """val platform = EkamPlatform.build(context) {
  featureFlags = LaunchDarklyFlagsAdapter(ldClient)
  experiments = StatsigExperimentsAdapter(statsig)
  onDeviceAi = HybridOnDeviceAi()
}""",
    ),
    AdrDocument(
      id = "ADR-008",
      title = "Top-5 MVI Benchmark & Production Gap Closures",
      status = "Superseded by ADR-014",
      chosen = "Close 6 major gaps vs Orbit, Mavericks, MVIKotlin, Mobius, and FlowMVI: EventSource(WhileSubscribed), Loadable<T>, PagedState<T>, SimpleEkamStore DSL, RetryPolicy+onError, StrictModeValidator, EkamClock/Dispatchers",
      context = "Pressure-testing Ekam against the top 5 Kotlin MVI frameworks exposed boilerplate and reactive stream gaps that we resolved directly in 1.0.",
      pros = listOf(
        "Progressive complexity: SimpleEkamStore DSL for simple screens, Full EkamStore for complex workflows",
        "Loadable<T> & PagedState<T> eliminate impossible loading/error states",
        "WhileSubscribed EventSources prevent background battery drain",
      ),
      cons = listOf(
        "Defers iOS/Web KMP Gradle targets (while keeping :ekam-core pure Kotlin JVM and KMP-ready)",
      ),
      alternativesRejected = "Forcing full Command ceremony on trivial screens; ignoring reactive push streams.",
      contractSnippet = """val filterStore = ekamStore("Filters", FilterState(), scope) {
  on<FilterIntent.Select> { reduce { copy(selected = it.roast) } }
}""",
    ),
    AdrDocument(
      id = "ADR-009",
      title = "Modular Build-Logic Plugins, BOM & Version Catalog Publishing",
      status = "Accepted",
      chosen = "Now-in-Android build-logic composite build (6 AGP 9 plugins) + publishable :ekam-bom + publishable :ekam-catalog",
      context = "Multi-module and multi-repo teams suffer Gradle drift; consumers want single-version upgrades for both libraries and Gradle plugins.",
      pros = listOf(
        "1-line ekam.android.feature plugin shrinks feature Gradle files to ~10 lines",
        "Published :ekam-catalog updates libraries + plugins in one bump; :ekam-bom aligns transitive AAR versions",
        "Pure-Kotlin :ekam-core enforces zero Android coupling at compile time",
      ),
      cons = listOf(
        "Modest cold-build config overhead (offset by Gradle parallel & configuration cache)",
      ),
      alternativesRejected = "Copy-pasted Gradle scripts across modules; buildSrc (invalidates full build cache).",
      contractSnippet = """plugins {
  alias(libs.plugins.ekam.android.feature)
}
android { namespace = "com.acme.feature.checkout" }""",
    ),
    AdrDocument(
      id = "ADR-010",
      title = "LLM-First Framework Design & AI Agent Context Pack",
      status = "Accepted",
      chosen = "3-file feature convention, compiler exhaustiveness, zero-codegen core, StrictMode fix hints, AI Trace JSON Export, and bundled AGENTS.md + Golden Playbook",
      context = "Modern teams build features alongside AI coding agents; frameworks with scattered files, reflection magic, and weak typing trigger constant LLM hallucinations.",
      pros = listOf(
        "Single Contract file gives an LLM complete type context in one read",
        "kotlinc catches any forgotten Intent/Command/Loadable branch immediately",
        "AGENTS.md & Golden Playbook eliminate outdated SharedFlow/MutableList patterns",
      ),
      cons = listOf(
        "Requires keeping AGENTS.md in sync when major APIs evolve",
      ),
      alternativesRejected = "Fragmented 8-file-per-screen architecture; KSP/reflection magic.",
      contractSnippet = """// 3 predictable files per feature:
// 1. <Feature>Contract.kt (State, Intent, Command, Effect)
// 2. <Feature>Store.kt    (Reducer, EffectHandler, Holder)
// 3. <Feature>Screen.kt   (Compose UI + testTags)""",
    ),
    AdrDocument(
      id = "ADR-011",
      title = "3-Layer Android Testing Pyramid (Store + BDD Robot + Journeys)",
      status = "Accepted",
      chosen = "70% JVM StoreTestHarness + 20% BDD EkamComposeRobot on Robolectric + 10% Android Studio .journey.xml E2E specs",
      context = "Relying solely on slow E2E tests slows PRs, while relying solely on unit tests misses Compose layout/semantics regressions.",
      pros = listOf(
        "StoreTestHarness proves concurrency races in milliseconds with TestClock",
        "BDD EkamComposeRobot separates readable behavior from testTag lookup on fast JVM Robolectric",
        "Android Studio .journey.xml adds resilient natural-language E2E smoke coverage",
      ),
      cons = listOf(
        "Journeys require an emulator/device + AI agent and aren't suited for exact counting assertions",
      ),
      alternativesRejected = "Brittle Espresso-only suites; Journeys-only without deterministic JVM tests.",
      contractSnippet = """RoastOpsRobot(composeRule)
  .given("Catalog loaded") { assertCatalogVisible() }
  .whenUser("Searches Ethiopia") { searchFor("Ethiopia") }
  .thenVerify("Shows Yirgacheffe") { assertBeanVisible("Yirgacheffe") }""",
    ),
    AdrDocument(
      id = "ADR-012",
      title = "Versioned Developer-Tooling Protocol",
      status = "Accepted",
      chosen = "Session-scoped, versioned wire envelopes with stable event IDs and monotonic sequence numbers; adapters serialize runtime observations.",
      context = "Studio, Flow, Inspector, and AI tooling need a shared evidence contract without coupling core to desktop UI, transports, serializers, or LLM providers.",
      pros = listOf(
        "One versioned wire contract can serve multiple tooling clients.",
        "Stable IDs and sequence numbers support ordering and future causal correlation.",
        "Core remains platform-neutral and does not serialize arbitrary application objects.",
      ),
      cons = listOf(
        "The protocol is distinct from runtime events and requires an explicit adapter.",
        "The initial protocol does not imply a complete live transport.",
      ),
      alternativesRejected = "Independent product-specific event models; direct serialization of arbitrary state; tooling dependencies in core.",
      contractSnippet = """// Runtime StoreEvent -> adapter -> versioned wire envelope
data class ToolingEnvelope(
  val protocolVersion: Int,
  val eventId: String,
  val sequence: Long,
)""",
    ),
    AdrDocument(
      id = "ADR-013",
      title = "1.0-Native Child-Store Composition",
      status = "Accepted for 1.0",
      chosen = "Explicit closeable child connection with state projection, effect mapping, ownership (OWNED/BORROWED), cancellation, and close-and-join semantics.",
      context = "Child composition must define lifecycle and routing rather than rely on implicit collectors or ownership.",
      pros = listOf(
        "State reaches the parent only through its serialized intent path.",
        "One-shot child effects have an explicit mapping or are intentionally consumed.",
        "Ownership and deterministic shutdown are visible at the connection boundary.",
      ),
      cons = listOf(
        "Callers must provide explicit state and effect mappings.",
        "A child has one active parent connection at a time.",
      ),
      alternativesRejected = "Implicit effect forwarding; implicit child ownership; merging child persistence or time-travel history into the parent.",
      contractSnippet = """parent.connectChildStore(
  child = child,
  ownership = ChildStoreOwnership.OWNED,
  mapStateToParentIntent = { Intent.ChildChanged(it) },
  mapEffectToParentIntent = { null },
)""",
    ),
    AdrDocument(
      id = "ADR-014",
      title = "Ekam 1.0 Public Architecture Ratification",
      status = "Accepted for 1.0",
      chosen = "One progressive DSL; no public command generic; pure synchronous reducers; extensible runtime events; runtime/wire separation; immutable injectable runtime; separate retry policies; platform-neutral persistence.",
      context = "The 1.0 architecture required explicit project-owner decisions for its public authoring model and runtime boundaries.",
      pros = listOf(
        "A single authoring model scales from simple stores to advanced workflows.",
        "Internal typed task descriptors preserve scheduler diagnostics without exposing a command generic.",
        "Runtime configuration and persistence remain injectable and platform-neutral.",
      ),
      cons = listOf(
        "The approved direction still requires compile-tested signatures and a complete runtime acceptance matrix.",
        "Samples and documentation must migrate to the implemented 1.0 API, not illustrative placeholders.",
      ),
      alternativesRejected = "Separate simple/advanced APIs; public command generic; suspending reducers; sealed public event root; mutable global runtime configuration; Android types in core.",
      contractSnippet = """// Approved architecture direction (illustrative, not a finalized API)
EkamRuntime(config = EkamStoreConfig(...))
  .store<State, Intent, Effect> { /* progressive DSL */ }""",
    ),
  )

  val benchmarkRows: List<FrameworkBenchmarkRow> = listOf(
    FrameworkBenchmarkRow("Pure Sync Reducer", "No", "Partial", "Yes", "Yes", "Plugin", "Yes + Simple DSL"),
    FrameworkBenchmarkRow("Per-Key Concurrency (4 modes)", "Manual", "Partial", "Manual", "Manual", "Manual", "First-Class"),
    FrameworkBenchmarkRow("EventSource + WhileSubscribed", "Yes", "Yes", "Yes", "Yes", "Yes", "First-Class"),
    FrameworkBenchmarkRow("Loadable<T> & PagedState<T>", "No", "Async<T>", "No", "No", "No", "Both Built-In"),
    FrameworkBenchmarkRow("SavedStateHandle Saver", "Partial", "@Persist", "Manual", "Manual", "Plugin", "R8-Safe Saver"),
    FrameworkBenchmarkRow("Time-Travel + AI Trace JSON", "No", "No", "IDE Only", "No", "Plugin", "In-App + JSON"),
    FrameworkBenchmarkRow("Debug Immutability Guard", "No", "Yes", "No", "No", "Partial", "StrictMode"),
    FrameworkBenchmarkRow("15 Pluggable Platform Ports", "No", "No", "No", "No", "No", "Built-In Kit"),
    FrameworkBenchmarkRow("On-Device AI + A/B Testing", "No", "No", "No", "No", "No", "Built-In Ports"),
    FrameworkBenchmarkRow("LLM Playbook + 3-Layer Tests", "No", "No", "No", "No", "No", "Built-In"),
  )

  val llmPlaybookSummary: String = """
# AGENTS.md — Ekam MVI 2.0 Architecture Rules
1. Treat ADR-014 as the authority for the approved 1.0 public architecture; do not copy 1.0 APIs into new examples.
2. Use one progressive store-authoring DSL for both simple and advanced features; its production signatures must be taken from the implemented API, not invented from this summary.
3. Keep state immutable and reducers synchronous and pure. A matched intent handler produces one logical state transition; keep I/O, suspension, dispatchers, clocks, and coroutine launches outside reducers.
4. Do not expose a public command generic. Keep typed task descriptors and scheduling details internal to the runtime.
5. Keep public runtime events extensible. Adapt runtime events to the separately versioned ADR-012 tooling wire protocol; change the wire version only when its serialized contract changes.
6. Inject immutable EkamRuntime / EkamStoreConfig. Do not require mutable process-global configuration.
7. Keep task retry and event-source retry policies distinct. Keep core persistence platform-neutral and Android SavedStateHandle integration in :ekam-android.
8. Child stores use the explicit ADR-013 connection contract: state projection, effect mapping, ownership, cancellation, and shutdown.
9. Do not claim APIs are stable until compile-tested. Verify behavior with focused deterministic tests and the complete CI matrix.
  """.trimIndent()
}

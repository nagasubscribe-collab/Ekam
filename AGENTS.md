# AGENTS.md — Ekam repository engineering rules

Current `main` implements Ekam MVI **1.0** using the **Unified 6-Verb MVI DSL**. Stable package publication is a separate owner-approved release decision. Previously published GitHub Packages 1.0.0 artifacts are superseded prototypes, not authoritative API. Use the checked-out source revision for development and validation.

## Required skills
- Feature/API implementation: `.agents/skills/ekam-feature-engineering/SKILL.md`
- Runtime/concurrency/lifecycle diagnosis: `.agents/skills/ekam-runtime-debugging/SKILL.md`
- API, module, AI integration, and production-readiness review: `.agents/skills/ekam-architecture-review/SKILL.md`

See [`docs/ai/KNOWLEDGE_BASE.md`](docs/ai/KNOWLEDGE_BASE.md) for the AI source index and reviewed baseline. Skills are repository guidance, not runtime dependencies. Refresh them when source declarations, ADRs, module boundaries, or runtime semantics change.

## Source-of-truth order
1. Accepted ADRs and explicit owner decisions (including ADR-012, ADR-013, ADR-014).
2. Public source declarations at the checked-out commit.
3. Executable tests and consumer samples built against that commit.
4. Version-matched tutorials, API reference, and architecture docs.
5. README summaries, prompt templates, generated context packs, and comments.

Report conflicts. Do not invent APIs or reuse superseded prototype examples.

## The 6-Verb Unified DSL Quick Reference (`@EkamDsl`)

Create stores with `createStore<State, Action, Event>(...)` or event-free `createStateStore<State, Action>(...)` (returning `StateStore<State, Action>`). No marker interfaces (`EkamState`/`EkamIntent`/`EkamEffect`), no public command generic, no `SimpleEkamStore`, and no `EffectHandler`.

| Verb | Scope | Purpose | Rules |
|---|---|---|---|
| `on<ActionSubtype> { action -> ... }` | `StoreBuilder` | Handle an exact concrete action type | Synchronous & pure; duplicate registration fails fast at build time |
| `onStart { ... }` | `StoreBuilder` | Run once on store start (after restore) | Synchronous handler; kick off initial `task(...)` work here |
| `observe(flow, name, mode) { value -> ... }` | `StoreBuilder` | Collect continuous `Flow` tied to store scope | Supports `AlwaysActive` & `WhileSubscribed`; updates route through actor |
| `update { copy(...) }` | `HandlerScope` / `TaskScope` | Pure, synchronous state mutation | `@EkamDsl` prevents nested `suspend`/`task`/`emitEvent` inside `update` |
| `task(key, mode, debounce, retry, onError) { ... }` | `HandlerScope` | Keyed async work (`Latest`, `Sequential`, `Drop`, `Concurrent`) | `TaskScope.update`/`emitEvent` route through actor; `CancellationException` always rethrows |
| `emitEvent(event)` | `HandlerScope` / `TaskScope` | Bounded single-consumer ephemeral UI cue | Snackbars, navigation, haptics only; dialogs/banners/errors belong in state |

## Canonical Feature Pattern (Standalone Store + Thin ViewModel + Compose Route)

```kotlin
// 1. Contract — plain Kotlin data class + sealed Action/Event (no marker interfaces)
data class SearchState(
  val query: String = "",
  val results: List<String> = emptyList(),
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
)

sealed interface SearchAction {
  data class QueryChanged(val query: String) : SearchAction
  data object Clear : SearchAction
}

sealed interface SearchEvent {
  data class ShowSnackbar(val message: String) : SearchEvent
}

// 2. Standalone Store (pure JVM, directly unit-testable, Hilt-injectable)
class SearchStore @Inject constructor(
  private val repository: SearchRepository,
  private val runtime: EkamRuntime = EkamRuntime(),
) {
  fun create(scope: CoroutineScope): EkamStore<SearchState, SearchAction, SearchEvent> =
    createStore(
      name = "SearchStore",
      initialState = SearchState(),
      scope = scope,
      runtime = runtime,
    ) {
      on<SearchAction.QueryChanged> { action ->
        val trimmed = action.query.trim()
        if (trimmed.isEmpty()) {
          update { copy(query = action.query, results = emptyList(), isLoading = false, errorMessage = null) }
        } else {
          update { copy(query = action.query, isLoading = true, errorMessage = null) }
          task(
            key = "search",
            mode = TaskMode.Latest,
            debounce = 300.milliseconds,
            onError = { failure ->
              val msg = failure.message ?: "Search failed"
              update { copy(isLoading = false, errorMessage = msg) }
              emitEvent(SearchEvent.ShowSnackbar(msg))
            },
          ) {
            val items = repository.search(trimmed)
            update { copy(results = items, isLoading = false) }
          }
        }
      }

      on<SearchAction.Clear> {
        update { SearchState() }
      }
    }
}

// 3. Thin ViewModel (~15 lines: owns viewModelScope & closes store in onCleared)
@HiltViewModel
class SearchViewModel @Inject constructor(
  searchStore: SearchStore,
) : ViewModel() {
  private val store = searchStore.create(viewModelScope)
  val state: StateFlow<SearchState> = store.state
  val events: Flow<SearchEvent> = store.events
  fun onAction(action: SearchAction) { store.dispatch(action) }
  override fun onCleared() { store.close(); super.onCleared() }
}

// 4. Compose Route (CollectEvents uses repeatOnLifecycle(STARTED))
@Composable
fun SearchRoute(viewModel: SearchViewModel) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  CollectEvents(viewModel.events) { event ->
    when (event) {
      is SearchEvent.ShowSnackbar -> snackbarHostState.showSnackbar(event.message)
    }
  }
  SearchScreen(state = state, onAction = viewModel::onAction, snackbarHostState = snackbarHostState)
}
```

## Ratified Ekam 1.0 invariants
- **One unified 6-verb DSL** (`on`, `onStart`, `observe`, `update`, `task`, `emitEvent`) guarded by `@EkamDsl`.
- **No public command generic, no marker interfaces, no `SimpleEkamStore`, no `EffectHandler`, no `EkamViewModel` base class.**
- **Single-writer FIFO actor:** `update { ... }` is synchronous and pure; `TaskScope.update` and `TaskScope.emitEvent` route back through the actor queue so callers never mutate state off-actor.
- **Stream separation:** `EkamStore.events: Flow<E>` is the bounded single-consumer UI event stream; `EkamStore.diagnostics: Flow<StoreEvent>` is the bounded single-consumer runtime diagnostic stream, distinct from the serialized tooling protocol.
- **Runtime configuration is immutable/injectable:** no mandatory mutable global configuration.
- **Task retry (`TaskRetryPolicy`) and stream retry (`ObserveRetryPolicy`) are separate policies.**
- **Core persistence is platform-neutral (`StatePersistence<S>`); `SavedStateHandle.persist(...)` belongs strictly in `:ekam-android`.**
- **Native child composition:** compose child stores using `observe(child.state)`, `observe(child.events)`, and `onClose = { child.close() }`.
- **Domain/use cases own business meaning:** authoritative policies, calculations, eligibility, and workflows that must remain correct across screens or entry points.
- **Repositories/data own data access:** network, database, persistence, caching, SDK integration, and external-model mapping.
- **Ekam feature stores own orchestration:** handle actions, coordinate tracked tasks/observations, and map outcomes into feature state/events; do not make stores the default home for reusable business policy.
- **UI owns presentation:** rendering, formatting, focus, animation, and screen-local interaction.
- A simple screen-local guard (for example, rejecting a blank search field) may stay in a store. Extract meaningful business rules when they are reusable, independently testable, or correctness-critical; do not create a use case for every trivial operation.

## Module and engineering rules
- Keep `:ekam-core` platform-neutral and independent of Android, Compose, Hilt, tooling, Studio, vendor SDKs, and LLM providers.
- Keep `:ekam-ai-api` standalone/provider-neutral; no provider SDK, implicit project crawling, network client, or filesystem mutation.
- Prefer immutable state and typed APIs; avoid reflection, global mutable state, stringly routing, and speculative public extension points.
- Always propagate `CancellationException` from suspending tasks and observed flows (never swallow, retry, or pass it to `onError`).
- `StoreObserver` transition/task/persistence notifications use a bounded asynchronous queue; lifecycle callbacks are synchronous. Isolate callback exceptions; do not catch fatal JVM `Error` in ordinary recovery paths.
- Bound queues/buffers and document overflow, delivery, and acknowledgement (`dispatch` returns `Boolean`; `send` suspends until synchronous handler commit).
- Test success, failure, cancellation, concurrency, debounce, retry, overload, lifecycle, and cleanup deterministically with `StoreTestHarness` (`store.test(this)`).
- Consumer examples (Showcase, Todo, Weather) must compile against the canonical API.
- AI artifacts are proposals: review, compile, and test before application. Redact secrets/sensitive fields before external processing; consent does not replace redaction.

## AI privacy and implementation boundary
The current `:ekam-ai-api` defines task/context contracts, sensitivity labels, explicit external-provider consent for project source and runtime traces, bounded context, safe relative-path proposal artifacts, validation reports, orchestration, and a version-gated prompt catalog. It does not implement provider adapters, secret scanning/redaction, automatic context collection, IDE UI, compiler/test runner, or filesystem writes. The host owns these responsibilities. Raw and redacted traces both require explicit external trace consent.

## Verification
- Run focused module tests first, then the relevant JVM, Android, Studio, and sample build matrix.
- Verify CI for the exact branch head SHA. Queued/running workflows and older green runs are not proof.
- A DSL prototype in test sources is not a production API.
- Report exact commands, CI links, tested SHA, failures, and remaining limitations. Never claim unobserved test success.

## Release discipline
Do not create a stable release tag or publish packages until release gates are complete and the project owner explicitly approves. Implementation approval and release approval are separate.

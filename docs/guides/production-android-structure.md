# Structuring a production Android application with Ekam

This guide shows how to place Ekam in a real Android application without turning every layer into a store. It is a recommended application architecture, not a requirement that every app create every module.

## Recommended dependency direction

~~~mermaid
flowchart TB
  App[app: navigation, DI composition root]
  Feature[feature modules: contracts, standalone store, thin ViewModel, UI]
  Data[data: repositories and data sources]
  Domain[domain: models and use cases]
  EkamAndroid[ekam-android]
  EkamPlatform[ekam-platform]
  EkamCore[ekam-core]
  Hilt[ekam-hilt optional]
  Feature --> EkamAndroid
  Feature --> Domain
  Feature --> Data
  Data --> Domain
  EkamAndroid --> EkamPlatform
  EkamAndroid --> EkamCore
  EkamPlatform --> EkamCore
  App --> Feature
  App --> Hilt
  App --> EkamAndroid
~~~

Keep the app module as the composition root: navigation, dependency injection setup, root `EkamPlatform` / `EkamRuntime`, and feature entry points. Feature modules own their state contract, standalone store factory, thin `ViewModel`, and Compose UI. Repositories own data access and map remote/database models to domain models. `:ekam-core` is never a repository, network client, navigation framework, or DI container.

## Where business logic belongs

A useful rule is: **the store coordinates a feature; the domain decides what the business means; the repository obtains and persists data; the UI presents the result.** Do not put every decision in the store merely because it was triggered by an action.

| Responsibility | Put it here | Examples |
|---|---|---|
| Business policy and decisions | `domain/` (use case or domain policy) | Eligibility, pricing and discounts, order limits, business authorization, workflow rules, calculations that must stay consistent across entry points |
| Data access and persistence | `data/` / repository implementation | HTTP, database queries, cache policy, vendor SDK calls, DTO/entity mapping |
| Feature orchestration and presentation state | Standalone feature store (`createStore`) | Handle `on<Action>`, set loading/error state via `update`, call use cases/repositories inside `task(...)`, observe reactive streams via `observe(...)`, emit ephemeral cues via `emitEvent(...)` |
| Screen-specific interaction | UI / presentation | Text-field focus, animation, formatting, local visual selection, rendering |
| App-wide wiring and navigation | `app/` composition root | Construct dependencies, configure `EkamRuntime`, connect feature entry points and navigation |

### A practical decision rule

Put a rule in the domain layer when it answers a business question and must remain correct regardless of which screen, API, background job, or feature invokes it. Keep a small interaction guard in the store when it exists only to shape the current feature's UI—for example, ignoring a blank search query before starting a request. Keep formatting and purely visual decisions in the UI.

**Avoid both extremes:** do not turn the store into a god object containing business policy, networking, and persistence; do not create a use-case class for every trivial line of code. Extract domain behavior when it is meaningful, reusable, independently testable, or correctness-critical.

## Suggested source layout

~~~text
app/
  navigation/
  di/
  platform/
  MainActivity.kt

core/
  model/
  domain/
  data/
  designsystem/

feature/
  catalog/
    CatalogContract.kt
    CatalogStore.kt
    CatalogViewModel.kt
    CatalogScreen.kt
  checkout/
    CheckoutContract.kt
    CheckoutStore.kt
    CheckoutViewModel.kt
    CheckoutScreen.kt

data/
  catalog/
    CatalogRepository.kt
    CatalogRepositoryImpl.kt
~~~

### How the Weather sample maps to this layout

The [Weather sample](../../samples/weather-app/) demonstrates this architecture cleanly as a **single Gradle app module**:

| Responsibility | Weather sample package/files |
|---|---|
| App composition root, navigation, platform setup | `com.example.ekamweather` — `WeatherApp`, `MainActivity` |
| Domain models, policies, and repository contract | `domain/` — `WeatherModels.kt`, `WeatherBriefingPolicy.kt`, `WeatherRepository.kt` |
| Data implementation and API parsing | `data/` — `OpenMeteoWeatherRepository.kt`, `OpenMeteoParser.kt` |
| Feature contract, standalone store, decomposed handlers, thin ViewModel | `presentation/` — `WeatherContract.kt`, `WeatherStore.kt`, `WeatherForecastHandlers.kt`, `WeatherViewModel.kt`, `WeatherPlatformPorts.kt` |
| Feature UI | `ui/` — `WeatherScreen.kt`, `DayDetailScreen.kt`, `PlatformPortsDialog.kt` |

## 1. Define a plain feature contract (no marker interfaces)

Keep state immutable and UI-oriented. Actions describe user input. Events represent ephemeral UI cues only.

~~~kotlin
data class CatalogState(
  val query: String = "",
  val items: List<CatalogItem> = emptyList(),
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
)

sealed interface CatalogAction {
  data class QueryChanged(val value: String) : CatalogAction
  data object Refresh : CatalogAction
}

sealed interface CatalogEvent {
  data class ShowMessage(val message: String) : CatalogEvent
}
~~~

Never place Android `Context`, `NavHostController`, `Activity`, or mutable repository objects in state.

## 2. Keep repositories outside the store

~~~kotlin
interface CatalogRepository {
  suspend fun search(query: String): List<CatalogItem>
}
~~~

Inject a fake implementation in unit tests. The store orchestrates user actions and state; it never builds HTTP requests or SQL queries.

## 3. Build a Standalone Store (pure JVM, directly unit-testable)

~~~kotlin
class CatalogStore @Inject constructor(
  private val repository: CatalogRepository,
  private val runtime: EkamRuntime = EkamRuntime(),
) {
  fun create(
    scope: CoroutineScope,
    persistence: StatePersistence<CatalogState>? = null,
  ): EkamStore<CatalogState, CatalogAction, CatalogEvent> = createStore(
    name = "CatalogStore",
    initialState = CatalogState(),
    scope = scope,
    runtime = runtime,
    persistence = persistence,
  ) {
    on<CatalogAction.QueryChanged> { action ->
      update { copy(query = action.value, isLoading = true, errorMessage = null) }
      task(
        key = "catalog-search",
        mode = TaskMode.Latest,
        debounce = 300.milliseconds,
        onError = { failure ->
          val msg = failure.message ?: "Catalog search failed"
          update { copy(isLoading = false, errorMessage = msg) }
          emitEvent(CatalogEvent.ShowMessage(msg))
        },
      ) {
        val items = repository.search(action.value)
        update { copy(items = items, isLoading = false) }
      }
    }

    on<CatalogAction.Refresh> {
      val currentQuery = currentState.query
      update { copy(isLoading = true, errorMessage = null) }
      task(
        key = "catalog-search",
        mode = TaskMode.Latest,
        onError = { failure ->
          val msg = failure.message ?: "Catalog refresh failed"
          update { copy(isLoading = false, errorMessage = msg) }
          emitEvent(CatalogEvent.ShowMessage(msg))
        },
      ) {
        val items = repository.search(currentQuery)
        update { copy(items = items, isLoading = false) }
      }
    }
  }
}
~~~

Use `onError` on `task(...)` so exceptions always clear `isLoading` and never leave the UI stuck.

## 4. Host in a Thin ViewModel (no `EkamViewModel` inheritance)

Android hosting standardizes on the **Standalone Store + Thin ViewModel** pattern (~15 lines):

~~~kotlin
@HiltViewModel
class CatalogViewModel @Inject constructor(
  catalogStore: CatalogStore,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {
  private val store = catalogStore.create(
    scope = viewModelScope,
    persistence = savedStateHandle.persist(CatalogStateSaver, prefix = "catalog_draft_"),
  )
  val state: StateFlow<CatalogState> = store.state
  val events: Flow<CatalogEvent> = store.events
  fun onAction(action: CatalogAction) { store.dispatch(action) }
  override fun onCleared() { store.close(); super.onCleared() }
}
~~~

Never construct a store inside a `@Composable` function body (`:ekam-lint` enforces this with `EkamStoreCreatedInComposable`).

## 5. Collect state and events once

In your Compose route:
- Collect `state` via `viewModel.state.collectAsStateWithLifecycle()`.
- Collect `events` once via `CollectEvents(viewModel.events) { ... }` (uses `repeatOnLifecycle(Lifecycle.State.STARTED)`).
- Keep navigation and snackbar handling at the Compose route boundary; never inject `NavController` into a store.

## 6. Persistence and process recreation

Implement `StateSaver<S>` in pure Kotlin and bridge it in the thin `ViewModel` via `savedStateHandle.persist(saver, prefix = ...)` from `:ekam-android`. Persist compact, versioned draft/selection state only; durable business data belongs in repositories/databases.

## 7. Dependency injection and runtime

Create one immutable `EkamRuntime` in the application composition root and inject it into standalone stores. The optional `:ekam-hilt` module wires `EkamPlatform`, `EkamRuntime`, `Set<StoreObserver>`, and `Set<EkamNetworkInterceptor>` automatically. Manual DI and Koin remain equally valid.

## 8. Navigation and multi-feature composition

Keep navigation graph ownership in `app/` and emit typed events from feature stores when navigation is requested.

When a screen genuinely needs modular sub-state machines, compose child stores natively with `observe(child.state)`, `observe(child.events)`, and `onClose = { child.close() }` (owned) or without closing (borrowed), per [ADR-013](../../feature/adrs/ADR-013-child-store-composition.md). You can also decompose large stores cleanly by extracting domain policies and `StoreBuilder`/`HandlerScope` helper extension files (see `WeatherForecastHandlers.kt`).

## 9. Production checklist

- [ ] Store is a pure-JVM standalone factory hosted by a thin `ViewModel`, never created in a composable.
- [ ] Contracts use plain immutable data classes and sealed `Action`/`Event` hierarchies (no marker interfaces).
- [ ] Repositories and domain policies stay outside the store.
- [ ] All I/O runs inside `task(...)` or `observe(...)`; `update { ... }` stays pure and synchronous.
- [ ] Task keys, `TaskMode`, `debounce`, `TaskRetryPolicy`, and `onError` reflect product semantics.
- [ ] One `CollectEvents` collector exists per store.
- [ ] Saved-state payload is small, versioned, and excludes secrets.
- [ ] Runtime and observers are configured once at the composition root.
- [ ] Owned children close in `onClose`; borrowed children do not.
- [ ] Standalone store unit tests use `StoreTestHarness` (`store.test(this)`).

## Learn by example

Explore `samples/todo-app`, `samples/weather-app`, and `feature/roastops`. See [Tutorial 1](../tutorials/01-first-feature.md), [Dependency Injection](../tutorials/07-dependency-injection.md), and [Lifecycle and concurrency](../architecture/lifecycle-and-concurrency.md).

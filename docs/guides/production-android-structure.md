# Structuring a production Android application with Ekam

This guide shows how to place Ekam in a real Android application without turning every layer into a store. It is a recommended application architecture, not a requirement that every app create every module.

## Recommended dependency direction

~~~mermaid
flowchart TB
  App[app: navigation, DI composition root]
  Feature[feature modules: contracts, store, UI]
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

Keep the app module as the composition root: navigation, dependency injection setup, root platform instance, and feature entry points. Feature modules own their state contract, store factory/holder, and UI. Repositories own data access and map remote/database models to domain models. The Ekam core is not a repository, network client, navigation framework, or DI container.

## Where business logic belongs

A useful rule is: **the store coordinates a feature; the domain decides what the business means; the repository obtains and persists data; the UI presents the result.** Do not put every decision in the store merely because it was triggered by an intent.

| Responsibility | Put it here | Examples |
|---|---|---|
| Business policy and decisions | `domain/` (often a use case or domain service) | Eligibility, pricing and discounts, order limits, business authorization, workflow rules, calculations that must be consistent across entry points |
| Data access and persistence | `data/` / repository implementation | HTTP, database queries, cache policy, vendor SDK calls, DTO/entity mapping |
| Feature orchestration and presentation state | Feature store | Handle intents, set loading/error state, call a use case or repository through `runAsync`, map results to state, emit transient effects |
| Screen-specific interaction | UI / presentation | Text-field focus, animation, formatting, local visual selection, rendering |
| App-wide wiring and navigation | `app/` composition root | Construct dependencies, choose implementations, connect feature entry points and navigation |

### A practical decision rule

Put a rule in the domain layer when it answers a business question and must remain correct regardless of which screen, API, background job, or feature invokes it. Keep a small interaction rule in the store when it exists only to shape the current feature's UI—for example, rejecting a blank search query before starting a request. Keep formatting and purely visual decisions in the UI.

A use case should express a meaningful application action or business policy, not wrap every repository method in a class. Small applications can keep domain code in a package rather than creating a separate Gradle module. The boundary matters more than the folder or module name.

For example, a checkout store should not calculate the authoritative discount itself. It should call a domain operation such as `CalculateCheckoutTotal` (or `PlaceOrder`) and render the returned total/result. The use case can depend on domain contracts; repository implementations remain behind those contracts. The store remains responsible for loading/error state and translating the result into feature state.

**Avoid both extremes:** do not turn the store into a god object containing business policy, networking, and persistence; do not create a use-case class for every trivial line of code. Extract domain behavior when it is meaningful, reusable, independently testable, or correctness-critical.

## Suggested source layout

For a medium-to-large Android app:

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
  home/
    contract/
    HomeStore.kt
    HomeViewModel.kt
    HomeScreen.kt
  profile/
    contract/
    ProfileStore.kt
    ProfileViewModel.kt
    ProfileScreen.kt
  checkout/
    contract/
    CheckoutStore.kt
    CheckoutViewModel.kt
    CheckoutScreen.kt

data/
  account/
    AccountRepository.kt
    AccountRepositoryImpl.kt
    remote/
    local/
  checkout/
    CheckoutRepository.kt
    remote/
    local/
~~~

This is a logical layout; Gradle modules can be consolidated for a small app. Avoid creating a separate module for every file or every store.

### How the Weather sample maps to this layout

The [Weather sample](../../samples/weather-app/) intentionally demonstrates this architecture as a **single Gradle app module**. Its packages preserve the same dependency boundaries without introducing separate Gradle modules for a small, self-contained reference app:

| Suggested responsibility | Weather sample package/files |
|---|---|
| App composition root, navigation, platform setup | `com.example.ekamweather` — `WeatherApp`, `MainActivity` |
| Domain models and repository contract | `domain/` — `WeatherModels.kt`, `WeatherRepository.kt` |
| Data implementation and API parsing | `data/` — `OpenMeteoWeatherRepository.kt`, `OpenMeteoParser.kt` |
| Feature contract, store, owner, platform ports | `presentation/` — `WeatherContract.kt`, `WeatherStore.kt`, `WeatherViewModel.kt`, `WeatherPlatformPorts.kt` |
| Feature UI | `ui/` — `WeatherScreen.kt`, `DayDetailScreen.kt`, `PlatformPortsDialog.kt` |

In a larger application, these package boundaries can be promoted into independently buildable Gradle modules—for example, `feature:weather`, `core:domain`, and `data:weather`—when independent ownership, reuse, build isolation, or team boundaries justify the extra structure. The sample's single-module setup is a deliberate simplification, not a different architecture.


## 1. Define a feature contract

Keep state immutable and UI-oriented. Intents describe user actions and asynchronous results. Effects represent transient UI actions only.

~~~kotlin
data class CatalogState(
  val query: String = "",
  val items: List<CatalogItem> = emptyList(),
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
) : EkamState

sealed interface CatalogIntent : EkamIntent {
  data class QueryChanged(val value: String) : CatalogIntent
  data object Refresh : CatalogIntent
  data class Loaded(val items: List<CatalogItem>) : CatalogIntent
  data class Failed(val message: String) : CatalogIntent
}

sealed interface CatalogEffect : EkamEffect {
  data class ShowMessage(val message: String) : CatalogEffect
}
~~~

Do not place Android **Context**, **NavHostController**, **Activity**, or mutable repository objects in state. Store stable identifiers and serializable/domain values instead.

## 2. Keep repositories outside the store

The repository interface is owned by the domain/data boundary and injected into the feature. The implementation can combine Retrofit/OkHttp, Room, DataStore, or another persistence provider. Ekam does not require a particular repository library.

~~~kotlin
interface CatalogRepository {
  suspend fun search(query: String): List<CatalogItem>
}
~~~

Use a fake implementation in tests. The store orchestrates user intent and state; it should not know how HTTP requests are built or SQL queries are structured.

## 3. Build the feature store

~~~kotlin
fun createCatalogStore(
  scope: CoroutineScope,
  runtime: EkamRuntime,
  repository: CatalogRepository,
): EkamStore<CatalogState, CatalogIntent, CatalogEffect> =
  ekamStore(
    name = "CatalogStore",
    initialState = CatalogState(),
    scope = scope,
    runtime = runtime,
  ) {
    on<CatalogIntent.QueryChanged> { intent ->
      reduce { copy(query = intent.value, isLoading = true, errorMessage = null) }
      runAsync(
        key = "catalog-search",
        policy = ConcurrencyPolicy.Latest,
        onFailure = { failure ->
          CatalogIntent.Failed(failure.message ?: "Catalog search failed")
        },
      ) {
        send(CatalogIntent.Loaded(repository.search(intent.value)))
      }
    }

    on<CatalogIntent.Refresh> {
      val currentQuery = state.query
      reduce { copy(isLoading = true, errorMessage = null) }
      runAsync(
        key = "catalog-search",
        policy = ConcurrencyPolicy.Latest,
        onFailure = { failure ->
          CatalogIntent.Failed(failure.message ?: "Catalog refresh failed")
        },
      ) {
        send(CatalogIntent.Loaded(repository.search(currentQuery)))
      }
    }

    on<CatalogIntent.Loaded> { result ->
      reduce { copy(items = result.items, isLoading = false) }
    }

    on<CatalogIntent.Failed> { failure ->
      reduce { copy(isLoading = false, errorMessage = failure.message) }
      effect(CatalogEffect.ShowMessage(failure.message))
    }
  }
~~~

In production, map repository failures into a typed failure intent or use **runAsync(onFailure = { ... })**, and choose retry behavior intentionally. Do not let an exception leave the UI permanently loading.

## 4. Let the ViewModel own the store

For Android, **:ekam-android** includes **EkamViewModel**, **SavedStateHandle.persist(...)**, **collectState()**, and **CollectEffects** helpers. A ViewModel is a natural feature owner because it survives configuration changes and has a clear shutdown boundary.

A straightforward alternative is to create the store in a regular ViewModel using **viewModelScope** and close it from **onCleared()**. Do not create a store inside a composable function body.

The Android integration's **EkamViewModel** base class accepts the store name, default state, optional **SavedStateHandle** and **StateSaver**, runtime/config, event sources, and the DSL block. Use the helper when it fits; a regular ViewModel is equally valid.

## 5. Collect state and effects once

Use lifecycle-aware state collection (**collectAsStateWithLifecycle()** or the Ekam **collectState()** extension). Use one **CollectEffects** collector for a store. The effects flow is single-consumer, so multiple screens collecting the same store's effects will compete for events.

Keep navigation and snackbar handling at the UI/navigation boundary. The store emits a typed effect; the host translates it into a navigation command or UI message. Do not inject **NavController** into the core store.

## 6. Persistence and process recreation

Use **StateSaver&lt;S&gt;** to select durable fields and define a schema version. On Android, pass **savedStateHandle.persist(stateSaver)** to the store (or use the **EkamViewModel** helper). Keep the saved payload small and stable; Android SavedState is not a replacement for a database. Persist identifiers and user-entered draft state, not large result sets or credentials.

For durable business data, persist through the repository/database. Ekam state persistence restores a UI/feature snapshot; it does not replace source-of-truth storage.

## 7. Dependency injection and runtime

Create one immutable **EkamRuntime** in the application composition root and inject it into feature owners. It contains dispatchers, clock, default config, and observer registrations. The optional **:ekam-hilt** module assembles platform bindings and runtime/observer/network-interceptor multibindings for Hilt apps. Manual DI and Koin remain valid; core has no mandatory DI dependency.

Do not assume a port interface means Ekam ships a production vendor SDK adapter. The application owns Firebase, analytics, crash reporting, feature flag, network, and other vendor adapters and credentials.

## 8. Navigation and multi-feature composition

The app module owns the navigation graph and passes route arguments/feature inputs into feature owners. A feature should request navigation by emitting a typed effect or calling an app-owned navigation interface; it should not reach across to another feature's internal store.

Use child stores when a sub-feature has a meaningful independent state lifecycle and needs explicit parent coordination. Avoid composing every small UI component as a child store. Define ownership (**OWNED** or **BORROWED**) and state/effect mappings, and never attach one child to multiple parents concurrently.

## 9. Production checklist

- [ ] Store creation happens in a stable ViewModel/feature owner, not recomposition.
- [ ] Feature contracts contain immutable state, typed intents, and transient effects.
- [ ] Repository interfaces isolate data access from stores.
- [ ] All I/O runs through tracked Ekam tasks or a separately owned service.
- [ ] Task keys and concurrency policies reflect business semantics.
- [ ] Failures clear loading state and produce a recoverable UI model.
- [ ] One lifecycle-aware effect collector exists per store.
- [ ] Saved-state payload is small, versioned, and excludes secrets.
- [ ] Durable business data lives in repositories/databases.
- [ ] Runtime and observers are configured once at the composition root.
- [ ] Vendor SDK adapters and credentials remain application-owned.
- [ ] Child ownership and shutdown are explicit.
- [ ] Tests cover reducers, async tasks, retries, cancellation, persistence, and feature wiring.

## Learn by example

The repository's **samples/todo-app** is a standalone consumer build, while **feature:roastops** demonstrates a richer feature store with a repository-like data boundary, platform ports, event sources, and owned child stores. See [Tutorial 1](../tutorials/01-first-feature.md), [Dependency Injection](../tutorials/07-dependency-injection.md), and [Lifecycle and concurrency](../architecture/lifecycle-and-concurrency.md).

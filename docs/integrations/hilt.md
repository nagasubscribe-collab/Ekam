# Hilt integration

The optional `:ekam-hilt` artifact keeps Hilt out of `:ekam-core`, `:ekam-platform`, and the normal Android runtime graph. Add it only in an app that already uses Hilt.

```kotlin
dependencies {
  implementation("com.ekam.mvi:ekam-hilt:<ekam-version>")
}
```

## Canonical Standalone Store + Thin `@HiltViewModel`

`:ekam-hilt` provides an application-scoped singleton `EkamRuntime` assembled from the resolved `EkamPlatform` dispatchers, clock, and `Set<StoreObserver>` multibindings.

Inject `EkamRuntime` and repositories into a **standalone store factory** (pure JVM, directly unit-testable without Hilt or Android) and host it in a **thin `@HiltViewModel`** (~15 lines):

```kotlin
class SearchStore @Inject constructor(
  private val repository: SearchRepository,
  private val runtime: EkamRuntime,
) {
  fun create(
    scope: CoroutineScope,
    persistence: StatePersistence<SearchState>? = null,
  ): EkamStore<SearchState, SearchAction, SearchEvent> = createStore(
    name = "SearchStore",
    initialState = SearchState(),
    scope = scope,
    runtime = runtime,
    persistence = persistence,
  ) {
    on<SearchAction.QueryChanged> { action ->
      update { copy(query = action.query, isLoading = true) }
      task(
        key = "search",
        mode = TaskMode.Latest,
        debounce = 300.milliseconds,
        onError = { failure ->
          update { copy(isLoading = false, errorMessage = failure.message ?: "Search failed") }
          emitEvent(SearchEvent.ShowSnackbar(failure.message ?: "Search failed"))
        },
      ) {
        val results = repository.search(action.query)
        update { copy(results = results, isLoading = false, errorMessage = null) }
      }
    }
  }
}

@HiltViewModel
class SearchViewModel @Inject constructor(
  searchStore: SearchStore,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {
  private val store = searchStore.create(
    scope = viewModelScope,
    persistence = savedStateHandle.persist(SearchStateSaver, prefix = "search_draft_"),
  )
  val state: StateFlow<SearchState> = store.state
  val events: Flow<SearchEvent> = store.events
  fun onAction(action: SearchAction) { store.dispatch(action) }
  override fun onCleared() { store.close(); super.onCleared() }
}
```

Collect `viewModel.events` in your Compose route with `CollectEvents(viewModel.events) { ... }` from `:ekam-android`.

## Inject the platform or an individual port

The library provides one application-scoped `EkamPlatform`, one `EkamRuntime`, and singleton bindings for every resolved platform port (clock, dispatchers, analytics, crash reporting, logging, performance tracing, key-value storage, flags, sessions, experiments, connectivity, HTTP, updates, reviews, work scheduling, on-device AI, and navigation).

```kotlin
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
  @Inject lateinit var platform: EkamPlatform
  @Inject lateinit var analytics: EkamAnalytics
}
```

## Override ports

Contribute a configurer into Hilt's set. Unspecified ports keep their existing Ekam defaults.

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object AppEkamBindings {
  @Provides
  @IntoSet
  fun analyticsConfigurer(analytics: AppAnalytics): EkamPlatformConfigurer =
    EkamPlatformConfigurer { builder -> builder.analytics = analytics }
}
```

Configurers run synchronously while the singleton platform is created. Do not perform IO or retain an Activity context in them.

## Store observers and network interceptors

Applications can add any number of observers and interceptors with `@IntoSet`:

```kotlin
@Module
@InstallIn(SingletonComponent::class)
abstract class AppEkamContributions {
  @Binds @IntoSet
  abstract fun observer(observer: AppStoreObserver): StoreObserver

  @Binds @IntoSet
  abstract fun interceptor(interceptor: AppNetworkInterceptor): EkamNetworkInterceptor
}
```

`EkamPlatformHiltModule.provideEkamRuntime` automatically collects `Set<StoreObserver>` (Ekam's default observers plus your `@IntoSet` contributions) into the injected `EkamRuntime`. Inject `Set<EkamNetworkInterceptor>` or let `EkamPlatformHiltModule` compose your interceptors into the default platform HTTP client.

See the [Dependency Injection tutorial](../tutorials/07-dependency-injection.md) and the [Platform Ports guide](../tutorials/05-customizing-platform-ports.md) for full details.

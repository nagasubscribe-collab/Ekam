# Tutorial 7: Dependency Injection in Ekam 1.0

Ekam core does not require a dependency-injection framework. Construct `EkamRuntime` explicitly or provide it through Hilt, Koin, or your application's composition root.

## 1. What should be injected?

The main shared runtime is `EkamRuntime`. It captures an immutable snapshot of:

- `EkamDispatchers` for execution.
- `EkamClock` for deterministic timestamps.
- A list of `StoreObserver` implementations for analytics, diagnostics, and tracing.

Each store can additionally receive an immutable `EkamStoreConfig`.

## 2. Hilt integration (Standalone Store + Thin `@HiltViewModel`)

The `:ekam-hilt` module provides platform ports and assembles the canonical `EkamRuntime` from the resolved platform dispatchers, clock, and `Set<StoreObserver>` multibindings.

Inject `EkamRuntime` and repositories into a **standalone store factory** (pure JVM, directly unit-testable with `StoreTestHarness`), then host it inside a **thin `@HiltViewModel`**:

```kotlin
class TasksStore @Inject constructor(
  private val repository: TaskRepository,
  private val runtime: EkamRuntime = EkamRuntime(),
) {
  fun create(
    scope: CoroutineScope,
    persistence: StatePersistence<TasksState>? = null,
  ): EkamStore<TasksState, TasksAction, TasksEvent> = createStore(
    name = "TasksStore",
    initialState = TasksState(),
    scope = scope,
    runtime = runtime,
    persistence = persistence,
  ) {
    onStart {
      update { copy(isLoading = true) }
      task(
        key = "load-tasks",
        mode = TaskMode.Latest,
        onError = { failure ->
          val msg = failure.message ?: "Unable to load tasks"
          update { copy(isLoading = false, errorMessage = msg) }
          emitEvent(TasksEvent.ShowSnackbar(msg))
        },
      ) {
        val loaded = repository.load()
        update { copy(tasks = loaded, isLoading = false, errorMessage = null) }
      }
    }

    on<TasksAction.Refresh> {
      update { copy(isLoading = true) }
      task(key = "load-tasks", mode = TaskMode.Latest) {
        val loaded = repository.load()
        update { copy(tasks = loaded, isLoading = false) }
      }
    }
  }
}

@HiltViewModel
class TasksViewModel @Inject constructor(
  tasksStore: TasksStore,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {
  private val store = tasksStore.create(
    scope = viewModelScope,
    persistence = savedStateHandle.persist(TasksStateSaver, prefix = "tasks_draft_"),
  )
  val state: StateFlow<TasksState> = store.state
  val events: Flow<TasksEvent> = store.events
  fun onAction(action: TasksAction) { store.dispatch(action) }
  override fun onCleared() { store.close(); super.onCleared() }
}
```

This keeps all store logic pure JVM while confining Android's `SavedStateHandle` and `viewModelScope` strictly to the thin `ViewModel` shell.

## 3. Add application observers

Contribute observers with Hilt multibindings:

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object AppStoreObservers {
  @Provides
  @IntoSet
  fun analyticsObserver(analytics: EkamAnalytics): StoreObserver =
    AnalyticsStoreObserver(analytics)
}
```

Ekam's default observers and application-provided observers are combined into the injected `EkamRuntime`. Observer callbacks run off the actor on a bounded asynchronous queue (lifecycle callbacks are synchronous); failures are isolated and never affect state transitions or tasks.

## 4. Add network interceptors

The Hilt module also exposes an `EkamNetworkInterceptor` set. Contributions are passed into the default platform HTTP client after the built-in session authorization interceptor:

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object AppNetworkInterceptors {
  @Provides
  @IntoSet
  fun clientHeaderInterceptor(): EkamNetworkInterceptor =
    EkamNetworkInterceptor { request, proceed ->
      proceed(request.copy(headers = request.headers + ("X-Client" to "android")))
    }
}
```

The Hilt set is unordered; do not rely on relative ordering between application contributions. If an interceptor requires a custom chain or transport, provide a complete `EkamHttpClient` through an `EkamPlatformConfigurer`.

## 5. Manual DI

For applications without Hilt, create the runtime once in the composition root:

```kotlin
val runtime = EkamRuntime(
  dispatchers = appDispatchers,
  clock = appClock,
  observers = listOf(analyticsObserver, crashObserver),
)
```

Pass the same runtime to stores that should share those resources and observers. Construct a separate runtime when a subsystem needs isolated dispatchers, clock, or diagnostics.

## 6. Koin and other containers

Bind `EkamRuntime` as an application-scoped singleton using the same constructor arguments. The core runtime has no Koin or Hilt dependency. Keep platform-specific objects in `:ekam-platform` / `:ekam-android` rather than adding them to `:ekam-core`.

## 7. Verify your DI graph

The `:ekam-hilt` integration test verifies singleton port bindings, runtime clock/dispatcher/observer assembly, and that an application-contributed network interceptor reaches the default local HTTP client. Add a component-level test for any application-specific multibindings or runtime overrides.

See [Hilt Integration](../integrations/hilt.md), [Ekam 1.0 Getting Started](../ekam-1.0.md), and the [Acceptance Matrix](../architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md).
